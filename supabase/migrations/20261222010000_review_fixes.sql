-- Review fixes for PR #2. Apply this file after the four 20261221 migrations.
-- Do not rewrite those earlier files: they are already on the live project.

-- ---------------------------------------------------------------------------
-- Shared balance helpers (same greedy simplify as splits/Balances.kt)
-- ---------------------------------------------------------------------------

create or replace function private.group_nets(p_group_id uuid)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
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
  from ids
  left join paid on paid.member_id = ids.id
  left join owed on owed.member_id = ids.id
  left join sent on sent.member_id = ids.id
  left join recv on recv.member_id = ids.id;
$$;

create or replace function private.simplify_nets(p_nets jsonb)
returns jsonb
language plpgsql
immutable
set search_path = ''
as $$
declare
  v_left jsonb := '{}'::jsonb;
  v_row jsonb;
  v_id text;
  v_net bigint;
  v_cred text;
  v_cred_amt bigint;
  v_deb text;
  v_deb_amt bigint;
  v_amt bigint;
  v_out jsonb := '[]'::jsonb;
begin
  for v_row in select * from jsonb_array_elements(coalesce(p_nets, '[]'::jsonb))
  loop
    v_id := v_row ->> 'memberId';
    v_net := coalesce((v_row ->> 'netPaise')::bigint, 0);
    if v_net <> 0 then
      v_left := v_left || jsonb_build_object(v_id, v_net);
    end if;
  end loop;

  loop
    v_cred := null;
    v_cred_amt := 0;
    v_deb := null;
    v_deb_amt := 0;
    for v_id, v_net in
      select key, value::bigint from jsonb_each_text(v_left)
    loop
      if v_net > 0 and (v_cred is null or v_net > v_cred_amt or (v_net = v_cred_amt and v_id < v_cred)) then
        v_cred := v_id;
        v_cred_amt := v_net;
      elsif v_net < 0 and (
        v_deb is null or -v_net > v_deb_amt or (-v_net = v_deb_amt and v_id < v_deb)
      ) then
        v_deb := v_id;
        v_deb_amt := -v_net;
      end if;
    end loop;
    exit when v_cred is null or v_deb is null;
    v_amt := least(v_cred_amt, v_deb_amt);
    v_out := v_out || jsonb_build_array(jsonb_build_object(
      'fromMemberId', v_deb,
      'toMemberId', v_cred,
      'amountPaise', v_amt
    ));
    v_left := jsonb_set(v_left, array[v_cred], to_jsonb(v_cred_amt - v_amt));
    v_left := jsonb_set(v_left, array[v_deb], to_jsonb(-(v_deb_amt - v_amt)));
    if (v_left ->> v_cred)::bigint = 0 then
      v_left := v_left - v_cred;
    end if;
    if (v_left ->> v_deb)::bigint = 0 then
      v_left := v_left - v_deb;
    end if;
  end loop;
  return v_out;
end;
$$;

create or replace function private.member_display_name(p_member_id uuid)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(nullif(p.name, ''), m.name, 'A friend')
  from public.members m
  left join public.profiles p on p.id = m.user_id
  where m.id = p_member_id;
$$;

create or replace function private.member_upi(p_member_id uuid)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select p.upi_id
  from public.members m
  join public.profiles p on p.id = m.user_id
  where m.id = p_member_id
    and m.user_id is not null
    and m.removed_at is null
    and p.upi_id is not null;
$$;

-- ---------------------------------------------------------------------------
-- Profile: isNew is true until the person saves Your name
-- ---------------------------------------------------------------------------

create or replace function public.get_me()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v public.profiles;
begin
  select * into v from public.profiles where id = v_uid;
  if not found then
    insert into public.profiles (id, name) values (v_uid, '') returning * into v;
  end if;
  return jsonb_build_object(
    'id', v.id,
    'name', v.name,
    'phone', v.phone,
    'upiId', v.upi_id,
    'isNew', v.updated_at <= v.created_at
  );
end;
$$;

-- ---------------------------------------------------------------------------
-- Existing UUID must belong to this group
-- ---------------------------------------------------------------------------

create or replace function public.add_member(p_group_id uuid, p_body jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_id uuid := (p_body ->> 'id')::uuid;
  v_user uuid := nullif(p_body ->> 'userId', '')::uuid;
  v_row public.members;
  v_version bigint;
  v_count int;
begin
  select * into v_row from public.members where id = v_id;
  if found then
    if v_row.group_id is distinct from p_group_id then
      perform private.fail('exists_different');
    end if;
    return private.member_json(v_row);
  end if;
  select * into v_group from public.groups where id = p_group_id;
  select count(*) into v_count from public.members where group_id = p_group_id and removed_at is null;
  if v_group.kind = 'family' and v_count >= 2 then
    perform private.fail('limit_reached');
  end if;
  if v_count >= 50 then
    perform private.fail('limit_reached');
  end if;
  v_version := private.bump(p_group_id);
  if v_user is not null then
    insert into public.members (id, group_id, user_id, name, added_by_member_id, joined_at, version)
    values (
      v_id, p_group_id, v_user,
      coalesce((select name from public.profiles where id = v_user), 'Friend'),
      v_me.id, now(), v_version
    )
    returning * into v_row;
  else
    insert into public.members (id, group_id, name, phone, added_by_member_id, version)
    values (v_id, p_group_id, coalesce(p_body ->> 'name', 'Friend'), p_body ->> 'phone', v_me.id, v_version)
    returning * into v_row;
  end if;
  perform private.log_change(p_group_id, v_version, 'member', 'create', v_id, v_me.id);
  return private.member_json(v_row);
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
    if v_row.group_id is distinct from p_group_id then
      perform private.fail('exists_different');
    end if;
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

-- ---------------------------------------------------------------------------
-- Balances, invite preview, public pay link, import versions, live version
-- ---------------------------------------------------------------------------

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
  v_nets := private.group_nets(p_group_id);
  return jsonb_build_object(
    'version', v_group.version,
    'nets', v_nets,
    'transfers', private.simplify_nets(v_nets)
  );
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
  v_transfers jsonb;
  v_you_owe bigint := 0;
  v_owed bigint := 0;
  v_row jsonb;
begin
  select * into v_group from public.groups where id = v_link.group_id;
  select * into v_member from public.members where id = v_link.member_id;
  select private.member_display_name(v_link.created_by_member_id) into v_inviter;
  select exists (
    select 1 from public.members
    where group_id = v_group.id and user_id = v_uid and removed_at is null
  ) into v_already;
  if v_group.kind <> 'family' then
    v_transfers := private.simplify_nets(private.group_nets(v_group.id));
    for v_row in select * from jsonb_array_elements(v_transfers)
    loop
      if v_row ->> 'fromMemberId' = v_member.id::text then
        v_you_owe := v_you_owe + coalesce((v_row ->> 'amountPaise')::bigint, 0);
      end if;
      if v_row ->> 'toMemberId' = v_member.id::text then
        v_owed := v_owed + coalesce((v_row ->> 'amountPaise')::bigint, 0);
      end if;
    end loop;
  end if;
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
    'youOwePaise', v_you_owe,
    'owedToYouPaise', v_owed,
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
  v_before bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind <> 'group' or v_group.owner_user_id is distinct from v_uid then
    perform private.fail('not_owner');
  end if;
  v_before := v_group.version;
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
  if not v_applied then
    return jsonb_build_object('applied', false, 'firstVersion', null, 'lastVersion', null);
  end if;
  select min(version), max(version) into v_first, v_last
  from public.changes
  where group_id = p_group_id and version > v_before;
  return jsonb_build_object('applied', true, 'firstVersion', v_first, 'lastVersion', v_last);
end;
$$;

create or replace function public.group_version(p_group_id uuid)
returns bigint
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_version bigint;
begin
  select version into v_version from public.groups where id = p_group_id;
  return v_version;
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
  v_friend text;
  v_payee_upi text;
  v_transfers jsonb;
  v_owes jsonb := '[]'::jsonb;
  v_owed jsonb := '[]'::jsonb;
  v_row jsonb;
  v_expenses jsonb;
begin
  begin
    v_link := private.live_link(p_token);
  exception when others then
    return null;
  end;
  select * into v_group from public.groups where id = v_link.group_id;
  select * into v_member from public.members where id = v_link.member_id;
  v_sender := coalesce(private.member_display_name(v_link.created_by_member_id), 'A friend');
  v_friend := coalesce(private.member_display_name(v_link.member_id), v_member.name, 'Friend');
  if v_group.kind = 'family' then
    return jsonb_build_object(
      'family', true,
      'familyName', v_group.name,
      'senderName', v_sender
    );
  end if;

  -- Prefer the link creator's UPI ID, then any other member on the app.
  v_payee_upi := private.member_upi(v_link.created_by_member_id);
  if v_payee_upi is null then
    select p.upi_id into v_payee_upi
    from public.members m
    join public.profiles p on p.id = m.user_id
    where m.group_id = v_group.id
      and m.removed_at is null
      and p.upi_id is not null
    order by case when m.id = v_link.created_by_member_id then 0 else 1 end, m.created_at
    limit 1;
  end if;

  v_transfers := private.simplify_nets(private.group_nets(v_group.id));
  for v_row in select * from jsonb_array_elements(v_transfers)
  loop
    if v_row ->> 'fromMemberId' = v_link.member_id::text
       and coalesce((v_row ->> 'amountPaise')::bigint, 0) > 0 then
      v_owes := v_owes || jsonb_build_array(jsonb_build_object(
        'toName', private.member_display_name((v_row ->> 'toMemberId')::uuid),
        'amountPaise', (v_row ->> 'amountPaise')::bigint,
        'upiId', coalesce(
          private.member_upi((v_row ->> 'toMemberId')::uuid),
          case
            when (v_row ->> 'toMemberId')::uuid = v_link.created_by_member_id then v_payee_upi
            else null
          end
        )
      ));
    end if;
    if v_row ->> 'toMemberId' = v_link.member_id::text
       and coalesce((v_row ->> 'amountPaise')::bigint, 0) > 0 then
      v_owed := v_owed || jsonb_build_array(jsonb_build_object(
        'fromName', private.member_display_name((v_row ->> 'fromMemberId')::uuid),
        'amountPaise', (v_row ->> 'amountPaise')::bigint
      ));
    end if;
  end loop;

  select coalesce(jsonb_agg(item order by occurred_on desc, created_at desc), '[]'::jsonb)
    into v_expenses
  from (
    select jsonb_build_object(
      'description', e.description,
      'category', e.category,
      'occurredOn', e.occurred_on,
      'amountPaise', e.amount_paise,
      'yourSharePaise', coalesce(s.share_paise, 0),
      'splitMethod', e.split_method,
      'peopleCount', (select count(*) from public.expense_shares x where x.expense_id = e.id),
      'paidByName', private.member_display_name(e.paid_by_member_id)
    ) as item,
    e.occurred_on,
    e.created_at
    from public.expenses e
    left join public.expense_shares s
      on s.expense_id = e.id and s.member_id = v_link.member_id
    where e.group_id = v_group.id
      and e.deleted_at is null
      and (e.paid_by_member_id = v_link.member_id or coalesce(s.share_paise, 0) > 0)
    order by e.occurred_on desc, e.created_at desc
    limit 20
  ) listed;

  return jsonb_build_object(
    'senderName', v_sender,
    'friendName', v_friend,
    'groupName', v_group.name,
    'upiId', v_payee_upi,
    'owes', v_owes,
    'owed', v_owed,
    'expenses', coalesce(v_expenses, '[]'::jsonb),
    'expensesTruncated', (
      select count(*) > 20
      from public.expenses e
      left join public.expense_shares s
        on s.expense_id = e.id and s.member_id = v_link.member_id
      where e.group_id = v_group.id
        and e.deleted_at is null
        and (e.paid_by_member_id = v_link.member_id or coalesce(s.share_paise, 0) > 0)
    )
  );
end;
$$;

-- ---------------------------------------------------------------------------
-- Idempotency: one stored answer per (user, key)
-- ---------------------------------------------------------------------------

create or replace function private.dispatch_rpc(p_rpc text, p_args jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_body jsonb;
begin
  case p_rpc
    when 'update_me' then
      v_body := public.update_me(
        p_args ->> 'p_name',
        p_args ->> 'p_phone',
        p_args ->> 'p_upi_id',
        coalesce((p_args ->> 'p_set_phone')::boolean, false),
        coalesce((p_args ->> 'p_set_upi')::boolean, false)
      );
    when 'delete_own_account' then
      perform public.delete_own_account();
      v_body := 'null'::jsonb;
    when 'create_group' then
      v_body := public.create_group(p_args -> 'p_body');
    when 'rename_group' then
      v_body := public.rename_group((p_args ->> 'p_group_id')::uuid, p_args ->> 'p_name');
    when 'delete_group' then
      perform public.delete_group((p_args ->> 'p_group_id')::uuid);
      v_body := 'null'::jsonb;
    when 'leave_group' then
      perform public.leave_group((p_args ->> 'p_group_id')::uuid);
      v_body := 'null'::jsonb;
    when 'add_member' then
      v_body := public.add_member((p_args ->> 'p_group_id')::uuid, p_args -> 'p_body');
    when 'edit_member' then
      v_body := public.edit_member(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_member_id')::uuid,
        p_args -> 'p_body'
      );
    when 'remove_member' then
      perform public.remove_member((p_args ->> 'p_group_id')::uuid, (p_args ->> 'p_member_id')::uuid);
      v_body := 'null'::jsonb;
    when 'undo_join' then
      v_body := public.undo_join((p_args ->> 'p_group_id')::uuid, (p_args ->> 'p_member_id')::uuid);
    when 'put_expense' then
      v_body := public.put_expense(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_expense_id')::uuid,
        p_args -> 'p_body'
      );
    when 'delete_expense' then
      v_body := public.delete_expense((p_args ->> 'p_group_id')::uuid, (p_args ->> 'p_expense_id')::uuid);
    when 'put_settlement' then
      v_body := public.put_settlement(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_settlement_id')::uuid,
        p_args -> 'p_body'
      );
    when 'confirm_settlement' then
      v_body := public.confirm_settlement(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_settlement_id')::uuid
      );
    when 'delete_settlement' then
      v_body := public.delete_settlement(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_settlement_id')::uuid
      );
    when 'put_link' then
      v_body := public.put_link(
        (p_args ->> 'p_group_id')::uuid,
        (p_args ->> 'p_member_id')::uuid,
        (p_args ->> 'p_link_id')::uuid,
        p_args ->> 'p_token',
        p_args ->> 'p_link_host'
      );
    when 'revoke_link' then
      perform public.revoke_link((p_args ->> 'p_group_id')::uuid, (p_args ->> 'p_link_id')::uuid);
      v_body := 'null'::jsonb;
    when 'revoke_member_links' then
      perform public.revoke_member_links((p_args ->> 'p_group_id')::uuid, (p_args ->> 'p_member_id')::uuid);
      v_body := 'null'::jsonb;
    when 'accept_invite' then
      v_body := public.accept_invite(p_args ->> 'p_token');
    when 'import_items' then
      v_body := public.import_items((p_args ->> 'p_group_id')::uuid, p_args -> 'p_items');
    when 'remind_members' then
      v_body := public.remind_members(
        (p_args ->> 'p_group_id')::uuid,
        array(select jsonb_array_elements_text(coalesce(p_args -> 'p_member_ids', '[]'::jsonb)))::uuid[]
      );
    when 'put_device' then
      perform public.put_device(p_args ->> 'p_installation_id', p_args ->> 'p_fcm_token');
      v_body := 'null'::jsonb;
    when 'delete_device' then
      perform public.delete_device(p_args ->> 'p_installation_id');
      v_body := 'null'::jsonb;
    else
      perform private.fail('bad_request');
  end case;
  return v_body;
end;
$$;

create or replace function public.run_idempotent(p_key text, p_rpc text, p_args jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_hash text;
  v_row public.idempotency_keys;
  v_body jsonb;
begin
  if p_key is null or char_length(p_key) < 1 or char_length(p_key) > 200 then
    perform private.fail('bad_request');
  end if;
  v_hash := private.sha256_hex(p_rpc || ':' || coalesce(p_args, '{}'::jsonb)::text);
  delete from public.idempotency_keys
   where user_id = v_uid and created_at < now() - interval '24 hours';

  insert into public.idempotency_keys (user_id, key, request_hash, status, body)
  values (v_uid, p_key, v_hash, 0, null)
  on conflict (user_id, key) do nothing;

  select * into v_row
  from public.idempotency_keys
  where user_id = v_uid and key = p_key
  for update;

  if v_row.request_hash is distinct from v_hash then
    perform private.fail('idempotency_key_reused');
  end if;
  if v_row.status <> 0 then
    return v_row.body;
  end if;

  v_body := private.dispatch_rpc(p_rpc, coalesce(p_args, '{}'::jsonb));
  update public.idempotency_keys
     set status = 200, body = v_body
   where user_id = v_uid and key = p_key;
  return v_body;
end;
$$;

revoke all on function private.group_nets(uuid) from public, anon, authenticated;
revoke all on function private.simplify_nets(jsonb) from public, anon, authenticated;
revoke all on function private.member_display_name(uuid) from public, anon, authenticated;
revoke all on function private.member_upi(uuid) from public, anon, authenticated;
revoke all on function private.dispatch_rpc(text, jsonb) from public, anon, authenticated;

revoke all on function public.group_version(uuid) from public, anon;
grant execute on function public.group_version(uuid) to authenticated;

revoke all on function public.run_idempotent(text, text, jsonb) from public, anon;
grant execute on function public.run_idempotent(text, text, jsonb) to authenticated;

revoke all on function public.public_link(text) from public;
grant execute on function public.public_link(text) to anon, authenticated;
