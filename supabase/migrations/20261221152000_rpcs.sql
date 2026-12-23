-- Atomic RPCs for group, split, family, invite, import and account deletion.
-- SECURITY DEFINER is used only where a write must touch rows the caller cannot
-- mutate directly. Every function checks auth.uid() and locks search_path.

create or replace function private.fail(p_code text)
returns void
language plpgsql
immutable
set search_path = ''
as $$
begin
  raise exception '%', p_code using errcode = 'P0001';
end;
$$;

create or replace function private.require_uid()
returns uuid
language plpgsql
stable
security invoker
set search_path = ''
as $$
declare
  v uuid;
begin
  v := (select auth.uid());
  if v is null then
    perform private.fail('unauthorized');
  end if;
  return v;
end;
$$;

create or replace function private.epoch_ms(p timestamptz)
returns bigint
language sql
immutable
set search_path = ''
as $$
  select case when p is null then null else (extract(epoch from p) * 1000)::bigint end;
$$;

create or replace function private.sha256_hex(p text)
returns text
language sql
immutable
set search_path = ''
as $$
  select encode(extensions.digest(convert_to(p, 'utf8'), 'sha256'), 'hex');
$$;

create or replace function private.my_member(p_group_id uuid)
returns public.members
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v public.members;
  v_deleted timestamptz;
begin
  select deleted_at into v_deleted from public.groups where id = p_group_id;
  if not found then
    perform private.fail('not_member');
  end if;
  if v_deleted is not null then
    perform private.fail('group_deleted');
  end if;
  select * into v
  from public.members
  where group_id = p_group_id and user_id = v_uid and removed_at is null;
  if not found then
    perform private.fail('not_member');
  end if;
  return v;
end;
$$;

create or replace function private.bump(p_group_id uuid)
returns bigint
language plpgsql
security definer
set search_path = ''
as $$
declare
  v bigint;
begin
  update public.groups
     set version = version + 1, updated_at = now()
   where id = p_group_id and deleted_at is null
   returning version into v;
  if v is null then
    perform private.fail('group_deleted');
  end if;
  return v;
end;
$$;

create or replace function private.log_change(
  p_group_id uuid, p_version bigint, p_kind text, p_op text, p_entity uuid, p_actor uuid
) returns void
language sql
security definer
set search_path = ''
as $$
  insert into public.changes (group_id, version, kind, op, entity_id, actor_member_id)
  values (p_group_id, p_version, p_kind, p_op, p_entity, p_actor);
$$;

create or replace function private.profile_name(p_user uuid, p_fallback text)
returns text
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(nullif(p.name, ''), p_fallback, 'Former member')
  from public.profiles p
  where p.id = p_user
  union all
  select coalesce(p_fallback, 'Former member')
  where p_user is null
  limit 1;
$$;

create or replace function private.member_json(p public.members)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_name text;
  v_upi text;
  v_undo_until timestamptz;
begin
  if p.user_id is not null then
    select coalesce(nullif(name, ''), p.name), upi_id into v_name, v_upi
    from public.profiles where id = p.user_id;
  end if;
  v_name := coalesce(v_name, p.name);
  if p.join_link_id is not null and p.joined_at is not null then
    v_undo_until := p.joined_at + interval '7 days';
  end if;
  return jsonb_build_object(
    'id', p.id,
    'groupId', p.group_id,
    'userId', p.user_id,
    'name', v_name,
    'phone', case when p.user_id is null then p.phone else null end,
    'upiId', v_upi,
    'onApp', p.user_id is not null,
    'removed', p.removed_at is not null,
    'version', p.version,
    'joinedAt', private.epoch_ms(p.joined_at),
    'undoUntil', private.epoch_ms(v_undo_until),
    'canUndo', v_undo_until is not null and v_undo_until > now() and p.removed_at is null
  );
end;
$$;

create or replace function private.group_json(p public.groups)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_owner_member uuid;
begin
  if p.owner_user_id is not null then
    select id into v_owner_member
    from public.members
    where group_id = p.id and user_id = p.owner_user_id and removed_at is null;
  end if;
  return jsonb_build_object(
    'id', p.id,
    'kind', p.kind,
    'name', p.name,
    'ownerUserId', p.owner_user_id,
    'version', p.version,
    'createdAt', private.epoch_ms(p.created_at),
    'ownerMemberId', v_owner_member
  );
end;
$$;

create or replace function private.expense_json(p public.expenses)
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_shares jsonb;
begin
  if p.deleted_at is not null then
    return jsonb_build_object(
      'id', p.id, 'groupId', p.group_id, 'deleted', true, 'version', p.version
    );
  end if;
  select coalesce(jsonb_agg(jsonb_build_object(
    'memberId', s.member_id, 'sharePaise', s.share_paise, 'input', s.input
  ) order by s.member_id), '[]'::jsonb)
    into v_shares
  from public.expense_shares s
  where s.expense_id = p.id;
  return jsonb_build_object(
    'id', p.id,
    'groupId', p.group_id,
    'deleted', false,
    'version', p.version,
    'description', p.description,
    'category', p.category,
    'amountPaise', p.amount_paise,
    'currency', p.currency,
    'occurredOn', to_char(p.occurred_on, 'YYYY-MM-DD'),
    'paidByMemberId', p.paid_by_member_id,
    'splitMethod', p.split_method,
    'auto', p.auto,
    'shares', v_shares,
    'createdByMemberId', p.created_by_member_id,
    'updatedByMemberId', p.updated_by_member_id,
    'createdAt', private.epoch_ms(p.created_at),
    'updatedAt', private.epoch_ms(p.updated_at),
    'overwrote', false
  );
end;
$$;

create or replace function private.settlement_json(p public.settlements)
returns jsonb
language sql
stable
security definer
set search_path = ''
as $$
  select case when p.deleted_at is not null then
    jsonb_build_object('id', p.id, 'groupId', p.group_id, 'deleted', true, 'version', p.version)
  else
    jsonb_build_object(
      'id', p.id,
      'groupId', p.group_id,
      'deleted', false,
      'version', p.version,
      'fromMemberId', p.from_member_id,
      'toMemberId', p.to_member_id,
      'amountPaise', p.amount_paise,
      'method', p.method,
      'matchedFromSms', p.matched_from_sms,
      'occurredOn', to_char(p.occurred_on, 'YYYY-MM-DD'),
      'recordedByMemberId', p.recorded_by_member_id,
      'confirmedAt', private.epoch_ms(p.confirmed_at),
      'createdAt', private.epoch_ms(p.created_at)
    )
  end;
$$;

create or replace function private.active_member_ids(p_group_id uuid)
returns uuid[]
language sql
stable
security definer
set search_path = ''
as $$
  select coalesce(array_agg(id), '{}') from public.members
  where group_id = p_group_id and removed_at is null;
$$;

create or replace function private.in_another_family(p_uid uuid, p_except uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.members m
    join public.groups g on g.id = m.group_id
    where m.user_id = p_uid
      and m.removed_at is null
      and g.deleted_at is null
      and g.kind = 'family'
      and g.id is distinct from p_except
  );
$$;

create or replace function private.others_on_app(p_group_id uuid, p_uid uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1 from public.members
    where group_id = p_group_id
      and removed_at is null
      and user_id is not null
      and user_id is distinct from p_uid
  );
$$;

create or replace function private.revoke_member_links(p_member_id uuid)
returns void
language sql
security definer
set search_path = ''
as $$
  update public.links set revoked_at = now()
  where member_id = p_member_id and revoked_at is null;
$$;

-- ---------------------------------------------------------------------------
-- Profile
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
  return jsonb_build_object('id', v.id, 'name', v.name, 'phone', v.phone, 'upiId', v.upi_id);
end;
$$;

create or replace function public.update_me(p_name text default null, p_phone text default null, p_upi_id text default null, p_set_phone boolean default false, p_set_upi boolean default false)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v public.profiles;
  v_group uuid;
  v_version bigint;
  v_member uuid;
begin
  if p_name is not null and (trim(p_name) = '' or char_length(trim(p_name)) > 80) then
    perform private.fail('bad_request');
  end if;
  update public.profiles set
    name = coalesce(nullif(trim(p_name), ''), name),
    phone = case when p_set_phone then nullif(trim(p_phone), '') else phone end,
    upi_id = case when p_set_upi then nullif(trim(p_upi_id), '') else upi_id end,
    updated_at = now()
  where id = v_uid
  returning * into v;

  for v_group, v_member in
    select m.group_id, m.id
    from public.members m
    join public.groups g on g.id = m.group_id
    where m.user_id = v_uid and m.removed_at is null and g.deleted_at is null
  loop
    v_version := private.bump(v_group);
    update public.members set version = v_version, name = v.name where id = v_member;
    perform private.log_change(v_group, v_version, 'member', 'update', v_member, v_member);
  end loop;

  return jsonb_build_object('id', v.id, 'name', v.name, 'phone', v.phone, 'upiId', v.upi_id);
end;
$$;

create or replace function public.me_groups()
returns jsonb
language plpgsql
stable
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_groups jsonb;
  v_lost jsonb;
begin
  select coalesce(jsonb_agg(jsonb_build_object(
    'id', g.id,
    'kind', g.kind,
    'name', g.name,
    'version', g.version,
    'myMemberId', m.id,
    'ownerUserId', g.owner_user_id
  ) order by g.created_at), '[]'::jsonb)
    into v_groups
  from public.members m
  join public.groups g on g.id = m.group_id
  where m.user_id = v_uid and m.removed_at is null and g.deleted_at is null;

  select coalesce(jsonb_agg(jsonb_build_object(
    'id', a.group_id, 'reason', a.reason, 'at', private.epoch_ms(a.ended_at)
  )), '[]'::jsonb)
    into v_lost
  from public.access_ended a
  where a.user_id = v_uid and a.ended_at > now() - interval '90 days';

  return jsonb_build_object(
    'groups', v_groups,
    'lost', v_lost,
    'serverTime', private.epoch_ms(now())
  );
end;
$$;

create or replace function public.delete_own_account()
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  r record;
  v_version bigint;
  v_next uuid;
begin
  for r in
    select m.id as member_id, m.group_id, g.kind, g.owner_user_id, g.deleted_at
    from public.members m
    join public.groups g on g.id = m.group_id
    where m.user_id = v_uid
  loop
    if r.deleted_at is not null then
      continue;
    end if;
    v_version := private.bump(r.group_id);

    if r.kind = 'family' then
      update public.expenses
         set deleted_at = now(), version = v_version, updated_at = now()
       where group_id = r.group_id and paid_by_member_id = r.member_id and deleted_at is null;
    end if;

    if not private.others_on_app(r.group_id, v_uid) then
      update public.groups set deleted_at = now(), version = v_version where id = r.group_id;
      perform private.log_change(r.group_id, v_version, 'group', 'delete', r.group_id, r.member_id);
      update public.links set revoked_at = now() where group_id = r.group_id and revoked_at is null;
    else
      if r.owner_user_id = v_uid then
        select user_id into v_next
        from public.members
        where group_id = r.group_id and removed_at is null and user_id is not null and user_id <> v_uid
        order by joined_at nulls last, created_at
        limit 1;
        update public.groups set owner_user_id = v_next where id = r.group_id;
      end if;
      perform private.log_change(r.group_id, v_version, 'member', 'update', r.member_id, r.member_id);
    end if;

    perform private.revoke_member_links(r.member_id);
    update public.members
       set user_id = null, name = 'Former member', phone = null,
           join_link_id = null, join_prev_name = null, join_prev_phone = null,
           version = v_version
     where id = r.member_id;
  end loop;

  delete from public.devices where user_id = v_uid;
  delete from public.idempotency_keys where user_id = v_uid;
  delete from public.access_ended where user_id = v_uid;
  delete from public.profiles where id = v_uid;
  delete from auth.users where id = v_uid;
end;
$$;

-- ---------------------------------------------------------------------------
-- Groups and members
-- ---------------------------------------------------------------------------

create or replace function public.create_group(p_body jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_id uuid := (p_body ->> 'id')::uuid;
  v_kind text := p_body ->> 'kind';
  v_name text := p_body ->> 'name';
  v_my uuid := (p_body ->> 'myMemberId')::uuid;
  v_me public.profiles;
  v_group public.groups;
  v_member jsonb;
  v_item jsonb;
  v_mid uuid;
  v_user uuid;
  v_count int;
begin
  if v_kind not in ('group', 'direct', 'family') then
    perform private.fail('bad_request');
  end if;
  if v_kind in ('group', 'family') and (v_name is null or trim(v_name) = '') then
    perform private.fail('bad_request');
  end if;
  if v_kind = 'direct' then
    v_name := null;
  end if;

  select * into v_group from public.groups where id = v_id;
  if found then
    if v_group.owner_user_id = v_uid then
      return jsonb_build_object(
        'group', private.group_json(v_group),
        'members', (select coalesce(jsonb_agg(private.member_json(m) order by m.created_at), '[]'::jsonb)
                    from public.members m where m.group_id = v_id)
      );
    end if;
    perform private.fail('exists_different');
  end if;

  select count(*) into v_count from public.members m
    join public.groups g on g.id = m.group_id
    where m.user_id = v_uid and m.removed_at is null and g.deleted_at is null;
  if v_count >= 300 then
    perform private.fail('limit_reached');
  end if;

  if v_kind = 'family' and private.in_another_family(v_uid, null) then
    perform private.fail('already_in_family');
  end if;

  select * into v_me from public.profiles where id = v_uid;

  insert into public.groups (id, kind, name, owner_user_id, version)
  values (v_id, v_kind, v_name, v_uid, 1)
  returning * into v_group;

  insert into public.members (id, group_id, user_id, name, joined_at, version)
  values (v_my, v_id, v_uid, coalesce(nullif(v_me.name, ''), 'You'), now(), 1);

  for v_item in select * from jsonb_array_elements(coalesce(p_body -> 'members', '[]'::jsonb))
  loop
    v_mid := (v_item ->> 'id')::uuid;
    v_user := nullif(v_item ->> 'userId', '')::uuid;
    if v_user is not null then
      insert into public.members (id, group_id, user_id, name, added_by_member_id, joined_at, version)
      values (
        v_mid, v_id, v_user,
        coalesce((select name from public.profiles where id = v_user), 'Friend'),
        v_my, now(), 1
      );
    else
      insert into public.members (id, group_id, user_id, name, phone, added_by_member_id, version)
      values (v_mid, v_id, null, coalesce(v_item ->> 'name', 'Friend'), v_item ->> 'phone', v_my, 1);
    end if;
  end loop;

  if v_kind = 'family' then
    select count(*) into v_count from public.members where group_id = v_id and removed_at is null;
    if v_count > 2 then
      perform private.fail('limit_reached');
    end if;
  end if;

  perform private.log_change(v_id, 1, 'group', 'create', v_id, v_my);

  return jsonb_build_object(
    'group', private.group_json(v_group),
    'members', (select coalesce(jsonb_agg(private.member_json(m) order by m.created_at), '[]'::jsonb)
                from public.members m where m.group_id = v_id)
  );
end;
$$;

create or replace function public.rename_group(p_group_id uuid, p_name text)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_version bigint;
begin
  if p_name is null or trim(p_name) = '' then
    perform private.fail('bad_request');
  end if;
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind = 'direct' then
    perform private.fail('not_allowed');
  end if;
  v_version := private.bump(p_group_id);
  update public.groups set name = trim(p_name) where id = p_group_id returning * into v_group;
  perform private.log_change(p_group_id, v_version, 'group', 'update', p_group_id, v_me.id);
  return private.group_json(v_group);
end;
$$;

create or replace function public.delete_group(p_group_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind = 'family' then
    perform private.fail('not_allowed');
  end if;
  if v_group.owner_user_id is distinct from v_uid then
    perform private.fail('not_owner');
  end if;
  v_version := private.bump(p_group_id);
  update public.groups set deleted_at = now() where id = p_group_id;
  update public.links set revoked_at = now() where group_id = p_group_id and revoked_at is null;
  insert into public.access_ended (user_id, group_id, reason)
  select m.user_id, p_group_id, 'deleted'
  from public.members m
  where m.group_id = p_group_id and m.user_id is not null
  on conflict (user_id, group_id) do update set reason = 'deleted', ended_at = now();
  perform private.log_change(p_group_id, v_version, 'group', 'delete', p_group_id, v_me.id);
end;
$$;

create or replace function public.leave_group(p_group_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  v_version := private.bump(p_group_id);
  if v_group.kind = 'family' then
    update public.expenses
       set deleted_at = now(), version = v_version, updated_at = now()
     where group_id = p_group_id and paid_by_member_id = v_me.id and deleted_at is null;
  end if;
  update public.members set removed_at = now(), version = v_version where id = v_me.id;
  perform private.revoke_member_links(v_me.id);
  insert into public.access_ended (user_id, group_id, reason)
  values (v_uid, p_group_id, 'left')
  on conflict (user_id, group_id) do update set reason = 'left', ended_at = now();
  perform private.log_change(p_group_id, v_version, 'member', 'leave', v_me.id, v_me.id);
  if v_group.kind = 'family' and not exists (
    select 1 from public.members where group_id = p_group_id and removed_at is null and user_id is not null
  ) then
    update public.groups set deleted_at = now() where id = p_group_id;
  end if;
end;
$$;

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
    values (v_id, p_group_id, v_user, coalesce((select name from public.profiles where id = v_user), 'Friend'), v_me.id, now(), v_version)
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

create or replace function public.edit_member(p_group_id uuid, p_member_id uuid, p_body jsonb)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_row public.members;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.kind = 'family' then
    perform private.fail('not_allowed');
  end if;
  select * into v_row from public.members where id = p_member_id and group_id = p_group_id;
  if not found or v_row.removed_at is not null then
    perform private.fail('not_member');
  end if;
  if v_row.user_id is not null then
    perform private.fail('member_on_app');
  end if;
  v_version := private.bump(p_group_id);
  update public.members
     set name = coalesce(p_body ->> 'name', name),
         phone = case when p_body ? 'phone' then nullif(p_body ->> 'phone', '') else phone end,
         version = v_version
   where id = p_member_id
   returning * into v_row;
  perform private.log_change(p_group_id, v_version, 'member', 'update', p_member_id, v_me.id);
  return private.member_json(v_row);
end;
$$;

create or replace function public.remove_member(p_group_id uuid, p_member_id uuid)
returns void
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_row public.members;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  select * into v_row from public.members where id = p_member_id and group_id = p_group_id;
  if not found or v_row.removed_at is not null then
    return;
  end if;
  if v_group.kind = 'family' and v_group.owner_user_id is distinct from v_uid then
    perform private.fail('not_owner');
  end if;
  v_version := private.bump(p_group_id);
  if v_group.kind = 'family' then
    update public.expenses
       set deleted_at = now(), version = v_version, updated_at = now()
     where group_id = p_group_id and paid_by_member_id = p_member_id and deleted_at is null;
  end if;
  update public.members set removed_at = now(), version = v_version where id = p_member_id;
  perform private.revoke_member_links(p_member_id);
  if v_row.user_id is not null then
    insert into public.access_ended (user_id, group_id, reason)
    values (v_row.user_id, p_group_id, 'removed')
    on conflict (user_id, group_id) do update set reason = 'removed', ended_at = now();
  end if;
  perform private.log_change(p_group_id, v_version, 'member', 'remove', p_member_id, v_me.id);
end;
$$;

create or replace function public.undo_join(p_group_id uuid, p_member_id uuid)
returns jsonb
language plpgsql
security definer
set search_path = ''
as $$
declare
  v_uid uuid := private.require_uid();
  v_me public.members := private.my_member(p_group_id);
  v_group public.groups;
  v_row public.members;
  v_version bigint;
begin
  select * into v_group from public.groups where id = p_group_id;
  if v_group.owner_user_id is distinct from v_uid then
    perform private.fail('not_owner');
  end if;
  select * into v_row from public.members where id = p_member_id and group_id = p_group_id;
  if v_row.user_id = v_uid then
    perform private.fail('not_allowed');
  end if;
  if v_row.join_link_id is null then
    perform private.fail('not_joined_by_link');
  end if;
  if v_row.joined_at is null or v_row.joined_at < now() - interval '7 days' then
    perform private.fail('undo_expired');
  end if;
  v_version := private.bump(p_group_id);
  if v_row.user_id is not null then
    insert into public.access_ended (user_id, group_id, reason)
    values (v_row.user_id, p_group_id, 'join_undone')
    on conflict (user_id, group_id) do update set reason = 'join_undone', ended_at = now();
  end if;
  perform private.revoke_member_links(p_member_id);
  update public.members
     set user_id = null,
         name = coalesce(join_prev_name, name),
         phone = join_prev_phone,
         join_link_id = null, join_prev_name = null, join_prev_phone = null,
         joined_at = null, version = v_version
   where id = p_member_id
   returning * into v_row;
  perform private.log_change(p_group_id, v_version, 'member', 'update', p_member_id, v_me.id);
  return private.member_json(v_row);
end;
$$;
