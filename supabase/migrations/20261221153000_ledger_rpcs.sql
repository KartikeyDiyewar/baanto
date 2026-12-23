-- Expenses, settlements, pull, balances, links, invites, import, reminders, devices.

create or replace function public.put_expense(p_group_id uuid, p_expense_id uuid, p_body jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_row public.expenses;
  v_version bigint;
  v_share jsonb;
  v_sum bigint := 0;
  v_paid uuid := (p_body ->> 'paidByMemberId')::uuid;
  v_amount bigint := (p_body ->> 'amountPaise')::bigint;
  v_created boolean := false;
  v_exists boolean := false;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_amount is null or v_amount <= 0 then
    perform private.fail('bad_request');
  end if;
  if not exists (select 1 from public.members where id = v_paid and group_id = p_group_id and removed_at is null) then
    perform private.fail('bad_request');
  end if;
  if v_group.kind = 'family' then
    if v_paid <> v_me.id then
      perform private.fail('not_allowed');
    end if;
    if coalesce(p_body ->> 'splitMethod', 'EQUAL') <> 'EQUAL' then
      perform private.fail('not_allowed');
    end if;
  end if;

  for v_share in select * from jsonb_array_elements(coalesce(p_body -> 'shares', '[]'::jsonb))
  loop
    v_sum := v_sum + coalesce((v_share ->> 'sharePaise')::bigint, 0);
    if not exists (
      select 1 from public.members
      where id = (v_share ->> 'memberId')::uuid and group_id = p_group_id and removed_at is null
    ) then
      perform private.fail('bad_request');
    end if;
  end loop;
  if v_sum <> v_amount then
    perform private.fail('shares_mismatch');
  end if;

  select * into v_row from public.expenses where id = p_expense_id;
  v_exists := found;
  if v_exists and v_row.deleted_at is not null then
    perform private.fail('expense_deleted');
  end if;
  if v_exists and v_row.group_id <> p_group_id then
    perform private.fail('exists_different');
  end if;

  v_version := private.bump(p_group_id);

  if not v_exists then
    insert into public.expenses (
      id, group_id, description, category, amount_paise, occurred_on, paid_by_member_id,
      split_method, auto, created_by_member_id, updated_by_member_id, version
    ) values (
      p_expense_id, p_group_id, p_body ->> 'description', coalesce(p_body ->> 'category', 'OTHER'),
      v_amount, (p_body ->> 'occurredOn')::date, v_paid,
      coalesce(p_body ->> 'splitMethod', 'EQUAL'), coalesce((p_body ->> 'auto')::boolean, false),
      v_me.id, v_me.id, v_version
    ) returning * into v_row;
    v_created := true;
  else
    update public.expenses set
      description = p_body ->> 'description',
      category = coalesce(p_body ->> 'category', category),
      amount_paise = v_amount,
      occurred_on = (p_body ->> 'occurredOn')::date,
      paid_by_member_id = v_paid,
      split_method = coalesce(p_body ->> 'splitMethod', split_method),
      auto = coalesce((p_body ->> 'auto')::boolean, auto),
      updated_by_member_id = v_me.id,
      version = v_version,
      updated_at = now()
    where id = p_expense_id
    returning * into v_row;
    delete from public.expense_shares where expense_id = p_expense_id;
  end if;

  insert into public.expense_shares (expense_id, member_id, share_paise, input)
  select p_expense_id, (s ->> 'memberId')::uuid, (s ->> 'sharePaise')::bigint, nullif(s ->> 'input', '')::bigint
  from jsonb_array_elements(p_body -> 'shares') s;

  perform private.log_change(p_group_id, v_version, 'expense', case when v_created then 'create' else 'update' end, p_expense_id, v_me.id);
  return private.expense_json(v_row);
end;
$$;

create or replace function public.delete_expense(p_group_id uuid, p_expense_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_row public.expenses;
  v_version bigint;
begin
  select * into v_row from public.expenses where id = p_expense_id and group_id = p_group_id;
  if not found then
    perform private.fail('not_found');
  end if;
  if v_row.deleted_at is not null then
    return jsonb_build_object('version', v_row.version);
  end if;
  v_version := private.bump(p_group_id);
  update public.expenses set deleted_at = now(), version = v_version, updated_at = now()
   where id = p_expense_id returning * into v_row;
  perform private.log_change(p_group_id, v_version, 'expense', 'delete', p_expense_id, v_me.id);
  return jsonb_build_object('version', v_version);
end;
$$;

create or replace function public.put_settlement(p_group_id uuid, p_settlement_id uuid, p_body jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_row public.settlements;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind = 'family' then
    perform private.fail('not_allowed');
  end if;
  select * into v_row from public.settlements where id = p_settlement_id;
  if found then
    return private.settlement_json(v_row);
  end if;
  v_version := private.bump(p_group_id);
  insert into public.settlements (
    id, group_id, from_member_id, to_member_id, amount_paise, method, matched_from_sms,
    occurred_on, recorded_by_member_id, version
  ) values (
    p_settlement_id, p_group_id,
    (p_body ->> 'fromMemberId')::uuid, (p_body ->> 'toMemberId')::uuid,
    (p_body ->> 'amountPaise')::bigint, coalesce(p_body ->> 'method', 'OTHER'),
    coalesce((p_body ->> 'matchedFromSms')::boolean, false),
    (p_body ->> 'occurredOn')::date, v_me.id, v_version
  ) returning * into v_row;
  perform private.log_change(p_group_id, v_version, 'settlement', 'create', p_settlement_id, v_me.id);
  return private.settlement_json(v_row);
end;
$$;

create or replace function public.confirm_settlement(p_group_id uuid, p_settlement_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_row public.settlements;
  v_version bigint;
begin
  select * into v_row from public.settlements where id = p_settlement_id and group_id = p_group_id;
  if not found or v_row.deleted_at is not null then
    perform private.fail('not_found');
  end if;
  if v_row.confirmed_at is not null then
    return private.settlement_json(v_row);
  end if;
  v_version := private.bump(p_group_id);
  update public.settlements set confirmed_at = now(), version = v_version
   where id = p_settlement_id returning * into v_row;
  perform private.log_change(p_group_id, v_version, 'settlement', 'confirm', p_settlement_id, v_me.id);
  return private.settlement_json(v_row);
end;
$$;

create or replace function public.delete_settlement(p_group_id uuid, p_settlement_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_row public.settlements;
  v_version bigint;
begin
  select * into v_row from public.settlements where id = p_settlement_id and group_id = p_group_id;
  if not found then
    perform private.fail('not_found');
  end if;
  if v_row.deleted_at is not null then
    return jsonb_build_object('version', v_row.version);
  end if;
  v_version := private.bump(p_group_id);
  update public.settlements set deleted_at = now(), version = v_version
   where id = p_settlement_id;
  perform private.log_change(p_group_id, v_version, 'settlement', 'delete', p_settlement_id, v_me.id);
  return jsonb_build_object('version', v_version);
end;
$$;

create or replace function public.pull_changes(p_group_id uuid, p_since bigint default 0)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_to bigint;
  v_latest bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  v_latest := v_group.version;
  if p_since >= v_latest then
    return jsonb_build_object(
      'groupId', p_group_id, 'fromVersion', p_since, 'toVersion', v_latest, 'latestVersion', v_latest,
      'hasMore', false, 'group', private.group_json(v_group),
      'members', '[]'::jsonb, 'expenses', '[]'::jsonb, 'settlements', '[]'::jsonb, 'changes', '[]'::jsonb
    );
  end if;
  v_to := least(v_latest, p_since + 100);
  return jsonb_build_object(
    'groupId', p_group_id,
    'fromVersion', p_since,
    'toVersion', v_to,
    'latestVersion', v_latest,
    'hasMore', v_to < v_latest,
    'group', private.group_json(v_group),
    'members', (
      select coalesce(jsonb_agg(private.member_json(m) order by m.version), '[]'::jsonb)
      from public.members m where m.group_id = p_group_id and m.version > p_since and m.version <= v_to
    ),
    'expenses', (
      select coalesce(jsonb_agg(private.expense_json(e) order by e.version), '[]'::jsonb)
      from public.expenses e where e.group_id = p_group_id and e.version > p_since and e.version <= v_to
    ),
    'settlements', (
      select coalesce(jsonb_agg(private.settlement_json(s) order by s.version), '[]'::jsonb)
      from public.settlements s where s.group_id = p_group_id and s.version > p_since and s.version <= v_to
    ),
    'changes', (
      select coalesce(jsonb_agg(jsonb_build_object(
        'version', c.version, 'kind', c.kind, 'op', c.op, 'entityId', c.entity_id,
        'actorMemberId', c.actor_member_id, 'at', private.epoch_ms(c.created_at)
      ) order by c.version), '[]'::jsonb)
      from public.changes c where c.group_id = p_group_id and c.version > p_since and c.version <= v_to
    )
  );
end;
$$;

create or replace function public.group_balances(p_group_id uuid)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_nets jsonb;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind = 'family' then
    perform private.fail('not_allowed');
  end if;
  with ids as (
    select id from public.members where group_id = p_group_id
  ),
  paid as (
    select paid_by_member_id as member_id, sum(amount_paise) as v
    from public.expenses where group_id = p_group_id and deleted_at is null
    group by paid_by_member_id
  ),
  owed as (
    select s.member_id, sum(s.share_paise) as v
    from public.expense_shares s
    join public.expenses e on e.id = s.expense_id
    where e.group_id = p_group_id and e.deleted_at is null
    group by s.member_id
  ),
  sent as (
    select from_member_id as member_id, sum(amount_paise) as v
    from public.settlements where group_id = p_group_id and deleted_at is null
    group by from_member_id
  ),
  recv as (
    select to_member_id as member_id, sum(amount_paise) as v
    from public.settlements where group_id = p_group_id and deleted_at is null
    group by to_member_id
  )
  select coalesce(jsonb_agg(jsonb_build_object(
    'memberId', ids.id,
    'netPaise', coalesce(paid.v, 0) - coalesce(owed.v, 0) + coalesce(sent.v, 0) - coalesce(recv.v, 0)
  ) order by ids.id), '[]'::jsonb)
    into v_nets
  from ids
  left join paid on paid.member_id = ids.id
  left join owed on owed.member_id = ids.id
  left join sent on sent.member_id = ids.id
  left join recv on recv.member_id = ids.id;

  return jsonb_build_object('version', v_group.version, 'nets', v_nets, 'transfers', '[]'::jsonb);
end;
$$;

create or replace function public.put_link(p_group_id uuid, p_member_id uuid, p_link_id uuid, p_token text, p_link_host text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_target public.members;
  v_row public.links;
  v_ttl interval;
  v_hash text := private.sha256_hex(p_token);
begin
  select * into v_group from public.groups where id = p_group_id;
  select * into v_target from public.members where id = p_member_id and group_id = p_group_id;
  if not found or v_target.removed_at is not null then
    perform private.fail('not_member');
  end if;
  if v_group.kind = 'family' and v_target.user_id is not null then
    perform private.fail('member_on_app');
  end if;
  v_ttl := case when v_group.kind = 'family' then interval '7 days' else interval '90 days' end;
  select * into v_row from public.links where id = p_link_id;
  if found then
    if v_row.token_hash = v_hash and v_row.revoked_at is null and v_row.expires_at > now() then
      return jsonb_build_object(
        'linkId', v_row.id,
        'url', 'https://' || p_link_host || '/pay/' || p_token,
        'createdAt', private.epoch_ms(v_row.created_at),
        'expiresAt', private.epoch_ms(v_row.expires_at)
      );
    end if;
    perform private.fail('link_not_found');
  end if;
  insert into public.links (id, token_hash, group_id, member_id, created_by_member_id, expires_at)
  values (p_link_id, v_hash, p_group_id, p_member_id, v_me.id, now() + v_ttl)
  returning * into v_row;
  return jsonb_build_object(
    'linkId', v_row.id,
    'url', 'https://' || p_link_host || '/pay/' || p_token,
    'createdAt', private.epoch_ms(v_row.created_at),
    'expiresAt', private.epoch_ms(v_row.expires_at)
  );
end;
$$;

create or replace function public.revoke_link(p_group_id uuid, p_link_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.my_member(p_group_id);
  update public.links set revoked_at = now()
   where id = p_link_id and group_id = p_group_id and revoked_at is null;
end;
$$;

create or replace function public.revoke_member_links(p_group_id uuid, p_member_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
begin
  perform private.my_member(p_group_id);
  perform private.revoke_member_links(p_member_id);
end;
$$;

create or replace function private.live_link(p_token text)
returns public.links
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v public.links;
begin
  select l.* into v
  from public.links l
  join public.groups g on g.id = l.group_id
  where l.token_hash = private.sha256_hex(p_token)
    and l.revoked_at is null
    and l.expires_at > now()
    and g.deleted_at is null;
  if not found then
    perform private.fail('link_not_found');
  end if;
  return v;
end;
$$;

create or replace function public.invite_preview(p_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_link public.links := private.live_link(p_token);
  v_group public.groups;
  v_member public.members;
  v_inviter text;
  v_already boolean;
begin
  select * into v_group from public.groups where id = v_link.group_id;
  select * into v_member from public.members where id = v_link.member_id;
  select coalesce(nullif(p.name, ''), m.name) into v_inviter
  from public.members m
  left join public.profiles p on p.id = m.user_id
  where m.id = v_link.created_by_member_id;
  select exists (
    select 1 from public.members
    where group_id = v_group.id and user_id = v_uid and removed_at is null
  ) into v_already;
  return jsonb_build_object(
    'groupId', v_group.id,
    'groupName', v_group.name,
    'inviterName', coalesce(v_inviter, 'A friend'),
    'memberNames', (
      select coalesce(jsonb_agg(coalesce(nullif(p.name, ''), m.name) order by m.created_at), '[]'::jsonb)
      from public.members m left join public.profiles p on p.id = m.user_id
      where m.group_id = v_group.id and m.removed_at is null
    ),
    'memberCount', (select count(*) from public.members where group_id = v_group.id and removed_at is null),
    'youOwePaise', 0,
    'owedToYouPaise', 0,
    'expensesThisMonth', (
      select count(*) from public.expenses
      where group_id = v_group.id and deleted_at is null
        and occurred_on >= date_trunc('month', now() at time zone 'Asia/Kolkata')::date
    ),
    'alreadyMember', v_already,
    'kind', v_group.kind,
    'alreadyInFamily', private.in_another_family(v_uid, v_group.id)
  );
end;
$$;

create or replace function public.accept_invite(p_token text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_link public.links := private.live_link(p_token);
  v_group public.groups;
  v_row public.members;
  v_me public.profiles;
  v_version bigint;
  v_existing public.members;
begin
  select * into v_group from public.groups where id = v_link.group_id;
  select * into v_existing from public.members
   where group_id = v_group.id and user_id = v_uid and removed_at is null;
  if found then
    return jsonb_build_object('groupId', v_group.id, 'memberId', v_existing.id, 'version', v_group.version);
  end if;
  if v_group.kind = 'family' and private.in_another_family(v_uid, v_group.id) then
    perform private.fail('already_in_family');
  end if;
  select * into v_row from public.members where id = v_link.member_id;
  if v_row.user_id is not null then
    perform private.fail('already_member');
  end if;
  select * into v_me from public.profiles where id = v_uid;
  v_version := private.bump(v_group.id);
  update public.members set
    user_id = v_uid,
    name = coalesce(nullif(v_me.name, ''), name),
    join_link_id = v_link.id,
    join_prev_name = name,
    join_prev_phone = phone,
    phone = null,
    joined_at = now(),
    version = v_version
  where id = v_row.id
  returning * into v_row;
  perform private.revoke_member_links(v_row.id);
  delete from public.access_ended where user_id = v_uid and group_id = v_group.id;
  perform private.log_change(v_group.id, v_version, 'member', 'join', v_row.id, v_row.id);
  return jsonb_build_object('groupId', v_group.id, 'memberId', v_row.id, 'version', v_version);
end;
$$;

create or replace function public.import_items(p_group_id uuid, p_items jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_item jsonb;
  v_first bigint;
  v_last bigint;
  v_applied boolean := false;
  v_id uuid;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind <> 'group' or v_group.owner_user_id is distinct from v_uid then
    perform private.fail('not_owner');
  end if;
  if private.others_on_app(p_group_id, v_uid) then
    perform private.fail('not_allowed');
  end if;
  for v_item in select * from jsonb_array_elements(coalesce(p_items, '[]'::jsonb))
  loop
    v_id := (v_item ->> 'id')::uuid;
    if v_item ->> 'kind' = 'expense' then
      if not exists (select 1 from public.expenses where id = v_id) then
        perform public.put_expense(p_group_id, v_id, v_item);
        v_applied := true;
      end if;
    elsif v_item ->> 'kind' = 'settlement' then
      if not exists (select 1 from public.settlements where id = v_id) then
        perform public.put_settlement(p_group_id, v_id, jsonb_build_object(
          'fromMemberId', v_item ->> 'fromMemberId',
          'toMemberId', v_item ->> 'toMemberId',
          'amountPaise', v_item -> 'amountPaise',
          'method', 'OTHER',
          'matchedFromSms', false,
          'occurredOn', v_item ->> 'occurredOn'
        ));
        update public.settlements set confirmed_at = now() where id = v_id;
        v_applied := true;
      end if;
    end if;
  end loop;
  select min(version), max(version) into v_first, v_last from public.changes where group_id = p_group_id;
  if not v_applied then
    return jsonb_build_object('applied', false, 'firstVersion', null, 'lastVersion', null);
  end if;
  return jsonb_build_object('applied', true, 'firstVersion', v_first, 'lastVersion', v_last);
end;
$$;

create or replace function public.remind_members(p_group_id uuid, p_member_ids uuid[])
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_id uuid;
  v_row public.members;
  v_sent jsonb := '[]'::jsonb;
  v_skipped jsonb := '[]'::jsonb;
begin
  foreach v_id in array coalesce(p_member_ids, '{}')
  loop
    select * into v_row from public.members where id = v_id and group_id = p_group_id and removed_at is null;
    if not found or v_row.user_id is null then
      v_skipped := v_skipped || jsonb_build_array(jsonb_build_object('memberId', v_id, 'reason', 'not_on_app'));
    elsif v_row.last_reminded_at is not null and v_row.last_reminded_at > now() - interval '1 day' then
      v_skipped := v_skipped || jsonb_build_array(jsonb_build_object('memberId', v_id, 'reason', 'too_soon'));
    else
      update public.members set last_reminded_at = now() where id = v_id;
      v_sent := v_sent || jsonb_build_array(to_jsonb(v_id));
    end if;
  end loop;
  return jsonb_build_object('sent', v_sent, 'skipped', v_skipped);
end;
$$;

create or replace function public.put_device(p_installation_id text, p_fcm_token text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
begin
  insert into public.devices (installation_id, user_id, fcm_token, updated_at)
  values (p_installation_id, v_uid, p_fcm_token, now())
  on conflict (installation_id) do update
    set user_id = excluded.user_id, fcm_token = excluded.fcm_token, updated_at = now();
end;
$$;

create or replace function public.delete_device(p_installation_id text)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
begin
  delete from public.devices where installation_id = p_installation_id and user_id = v_uid;
end;
$$;

create or replace function public.public_link(p_token text)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_link public.links;
  v_group public.groups;
  v_member public.members;
  v_sender text;
  v_payee_upi text;
begin
  begin
    v_link := private.live_link(p_token);
  exception when others then
    return null;
  end;
  select * into v_group from public.groups where id = v_link.group_id;
  select * into v_member from public.members where id = v_link.member_id;
  select coalesce(nullif(p.name, ''), m.name) into v_sender
  from public.members m left join public.profiles p on p.id = m.user_id
  where m.id = v_link.created_by_member_id;
  if v_group.kind = 'family' then
    return jsonb_build_object(
      'family', true,
      'familyName', v_group.name,
      'senderName', coalesce(v_sender, 'A friend')
    );
  end if;
  select p.upi_id into v_payee_upi
  from public.members m join public.profiles p on p.id = m.user_id
  where m.group_id = v_group.id and m.removed_at is null and p.upi_id is not null
  limit 1;
  return jsonb_build_object(
    'senderName', coalesce(v_sender, 'A friend'),
    'friendName', v_member.name,
    'groupName', v_group.name,
    'upiId', v_payee_upi
  );
end;
$$;

-- Grants: authenticated may call the signed-in RPCs; anon may only read a public pay link.
do $$
declare
  fn text;
begin
  foreach fn in array array[
    'public.get_me()',
    'public.update_me(text, text, text, boolean, boolean)',
    'public.me_groups()',
    'public.delete_own_account()',
    'public.create_group(jsonb)',
    'public.rename_group(uuid, text)',
    'public.delete_group(uuid)',
    'public.leave_group(uuid)',
    'public.add_member(uuid, jsonb)',
    'public.edit_member(uuid, uuid, jsonb)',
    'public.remove_member(uuid, uuid)',
    'public.undo_join(uuid, uuid)',
    'public.put_expense(uuid, uuid, jsonb)',
    'public.delete_expense(uuid, uuid)',
    'public.put_settlement(uuid, uuid, jsonb)',
    'public.confirm_settlement(uuid, uuid)',
    'public.delete_settlement(uuid, uuid)',
    'public.pull_changes(uuid, bigint)',
    'public.group_balances(uuid)',
    'public.put_link(uuid, uuid, uuid, text, text)',
    'public.revoke_link(uuid, uuid)',
    'public.revoke_member_links(uuid, uuid)',
    'public.invite_preview(text)',
    'public.accept_invite(text)',
    'public.import_items(uuid, jsonb)',
    'public.remind_members(uuid, uuid[])',
    'public.put_device(text, text)',
    'public.delete_device(text)'
  ]
  loop
    execute format('revoke all on function %s from public, anon', fn);
    execute format('grant execute on function %s to authenticated', fn);
  end loop;
end;
$$;

revoke all on function public.public_link(text) from public;
grant execute on function public.public_link(text) to anon, authenticated;

revoke all on function public.handle_new_user() from public, anon, authenticated;
