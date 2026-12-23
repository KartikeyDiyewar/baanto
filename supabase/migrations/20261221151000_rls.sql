-- Row Level Security for every public table. Policies target authenticated and
-- always combine TO authenticated with an ownership or membership predicate.

-- Membership helpers live in private so they are not a public RPC surface.
create or replace function private.uid()
returns uuid
language sql
stable
security invoker
set search_path = ''
as $$
  select (select auth.uid());
$$;

create or replace function private.is_active_member(p_group_id uuid)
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
    where m.group_id = p_group_id
      and m.user_id = (select auth.uid())
      and m.removed_at is null
      and g.deleted_at is null
  );
$$;

create or replace function private.shares_group_with(p_user_id uuid)
returns boolean
language sql
stable
security definer
set search_path = ''
as $$
  select exists (
    select 1
    from public.members me
    join public.members them on them.group_id = me.group_id
    join public.groups g on g.id = me.group_id
    where me.user_id = (select auth.uid())
      and them.user_id = p_user_id
      and me.removed_at is null
      and them.removed_at is null
      and g.deleted_at is null
  );
$$;

revoke all on function private.uid() from public, anon, authenticated;
revoke all on function private.is_active_member(uuid) from public, anon, authenticated;
revoke all on function private.shares_group_with(uuid) from public, anon, authenticated;
grant execute on function private.uid() to authenticated;
grant execute on function private.is_active_member(uuid) to authenticated;
grant execute on function private.shares_group_with(uuid) to authenticated;

alter table public.profiles enable row level security;
alter table public.groups enable row level security;
alter table public.members enable row level security;
alter table public.expenses enable row level security;
alter table public.expense_shares enable row level security;
alter table public.settlements enable row level security;
alter table public.changes enable row level security;
alter table public.links enable row level security;
alter table public.access_ended enable row level security;
alter table public.devices enable row level security;
alter table public.idempotency_keys enable row level security;

alter table public.profiles force row level security;
alter table public.groups force row level security;
alter table public.members force row level security;
alter table public.expenses force row level security;
alter table public.expense_shares force row level security;
alter table public.settlements force row level security;
alter table public.changes force row level security;
alter table public.links force row level security;
alter table public.access_ended force row level security;
alter table public.devices force row level security;
alter table public.idempotency_keys force row level security;

-- profiles
drop policy if exists profiles_select on public.profiles;
create policy profiles_select on public.profiles
  for select to authenticated
  using (
    id = (select auth.uid())
    or private.shares_group_with(id)
  );

drop policy if exists profiles_update on public.profiles;
create policy profiles_update on public.profiles
  for update to authenticated
  using (id = (select auth.uid()))
  with check (id = (select auth.uid()));

-- groups
drop policy if exists groups_select on public.groups;
create policy groups_select on public.groups
  for select to authenticated
  using (private.is_active_member(id) or owner_user_id = (select auth.uid()));

-- members
drop policy if exists members_select on public.members;
create policy members_select on public.members
  for select to authenticated
  using (private.is_active_member(group_id) or user_id = (select auth.uid()));

-- expenses
drop policy if exists expenses_select on public.expenses;
create policy expenses_select on public.expenses
  for select to authenticated
  using (private.is_active_member(group_id));

-- expense_shares
drop policy if exists expense_shares_select on public.expense_shares;
create policy expense_shares_select on public.expense_shares
  for select to authenticated
  using (
    exists (
      select 1 from public.expenses e
      where e.id = expense_shares.expense_id
        and private.is_active_member(e.group_id)
    )
  );

-- settlements
drop policy if exists settlements_select on public.settlements;
create policy settlements_select on public.settlements
  for select to authenticated
  using (private.is_active_member(group_id));

-- changes
drop policy if exists changes_select on public.changes;
create policy changes_select on public.changes
  for select to authenticated
  using (private.is_active_member(group_id));

-- links: members of the group can see link metadata (never the raw token)
drop policy if exists links_select on public.links;
create policy links_select on public.links
  for select to authenticated
  using (private.is_active_member(group_id));

-- access_ended
drop policy if exists access_ended_select on public.access_ended;
create policy access_ended_select on public.access_ended
  for select to authenticated
  using (user_id = (select auth.uid()));

-- devices
drop policy if exists devices_select on public.devices;
create policy devices_select on public.devices
  for select to authenticated
  using (user_id = (select auth.uid()));

drop policy if exists devices_insert on public.devices;
create policy devices_insert on public.devices
  for insert to authenticated
  with check (user_id = (select auth.uid()));

drop policy if exists devices_update on public.devices;
create policy devices_update on public.devices
  for update to authenticated
  using (user_id = (select auth.uid()))
  with check (user_id = (select auth.uid()));

drop policy if exists devices_delete on public.devices;
create policy devices_delete on public.devices
  for delete to authenticated
  using (user_id = (select auth.uid()));

-- idempotency_keys
drop policy if exists idempotency_select on public.idempotency_keys;
create policy idempotency_select on public.idempotency_keys
  for select to authenticated
  using (user_id = (select auth.uid()));

-- Mutations go through RPCs. Direct writes to group tables are denied by having no INSERT/UPDATE/DELETE policies
-- except devices (own rows) and profiles (own row).

grant usage on schema public to anon, authenticated;
grant select on public.profiles, public.groups, public.members, public.expenses, public.expense_shares,
  public.settlements, public.changes, public.links, public.access_ended, public.devices, public.idempotency_keys
  to authenticated;
grant update on public.profiles to authenticated;
grant select, insert, update, delete on public.devices to authenticated;

revoke all on public.profiles from anon;
revoke all on public.groups from anon;
revoke all on public.members from anon;
revoke all on public.expenses from anon;
revoke all on public.expense_shares from anon;
revoke all on public.settlements from anon;
revoke all on public.changes from anon;
revoke all on public.links from anon;
revoke all on public.access_ended from anon;
revoke all on public.devices from anon;
revoke all on public.idempotency_keys from anon;
