-- Baanto schema: profiles, groups, members, expenses, settlements, invites, devices.
-- Idempotent so it can be applied to the live xkhwlmkabjqmlsmpejhp project.
-- RLS is enabled on every public table. Authorization uses (select auth.uid()), never user_metadata.

create extension if not exists pgcrypto with schema extensions;

create schema if not exists private;
revoke all on schema private from public, anon, authenticated;

-- ---------------------------------------------------------------------------
-- Tables
-- ---------------------------------------------------------------------------

create table if not exists public.profiles (
  id uuid primary key references auth.users (id) on delete cascade,
  name text not null default '',
  phone text,
  upi_id text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  constraint profiles_name_len check (char_length(name) <= 80),
  constraint profiles_phone_len check (phone is null or char_length(phone) <= 20),
  constraint profiles_upi_len check (upi_id is null or char_length(upi_id) <= 80)
);

create table if not exists public.groups (
  id uuid primary key,
  kind text not null check (kind in ('group', 'direct', 'family')),
  name text,
  owner_user_id uuid references public.profiles (id) on delete set null,
  version bigint not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  constraint groups_name_kind check (
    (kind in ('group', 'family') and name is not null)
    or (kind = 'direct' and name is null)
  )
);

create table if not exists public.members (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  user_id uuid references public.profiles (id) on delete set null,
  name text not null,
  phone text,
  added_by_member_id uuid,
  joined_at timestamptz,
  last_reminded_at timestamptz,
  join_link_id uuid,
  join_prev_name text,
  join_prev_phone text,
  version bigint not null default 0,
  created_at timestamptz not null default now(),
  removed_at timestamptz
);

create table if not exists public.expenses (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  description text not null,
  category text not null check (category in (
    'FOOD', 'GROCERIES', 'TRAVEL', 'RENT_AND_BILLS', 'SHOPPING', 'FUN', 'MEDICAL', 'CARD_BILL', 'OTHER'
  )),
  amount_paise bigint not null check (amount_paise > 0 and amount_paise <= 1000000000),
  currency text not null default 'INR' check (currency = 'INR'),
  occurred_on date not null,
  paid_by_member_id uuid not null,
  split_method text not null check (split_method in ('EQUAL', 'AMOUNTS', 'PERCENT', 'SHARES')),
  auto boolean not null default false,
  created_by_member_id uuid not null,
  updated_by_member_id uuid not null,
  version bigint not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create table if not exists public.expense_shares (
  expense_id uuid not null references public.expenses (id) on delete cascade,
  member_id uuid not null,
  share_paise bigint not null check (share_paise >= 0),
  input bigint,
  primary key (expense_id, member_id)
);

create table if not exists public.settlements (
  id uuid primary key,
  group_id uuid not null references public.groups (id) on delete cascade,
  from_member_id uuid not null,
  to_member_id uuid not null,
  amount_paise bigint not null check (amount_paise > 0),
  method text not null check (method in ('UPI', 'CASH', 'OTHER')),
  matched_from_sms boolean not null default false,
  occurred_on date not null,
  recorded_by_member_id uuid not null,
  confirmed_at timestamptz,
  version bigint not null default 0,
  created_at timestamptz not null default now(),
  deleted_at timestamptz,
  constraint settlements_distinct_parties check (from_member_id <> to_member_id)
);

create table if not exists public.changes (
  group_id uuid not null references public.groups (id) on delete cascade,
  version bigint not null,
  kind text not null check (kind in ('group', 'member', 'expense', 'settlement')),
  op text not null check (op in ('create', 'update', 'delete', 'join', 'leave', 'remove', 'confirm')),
  entity_id uuid not null,
  actor_member_id uuid,
  created_at timestamptz not null default now(),
  primary key (group_id, version)
);

create table if not exists public.links (
  id uuid primary key,
  token_hash text not null unique,
  group_id uuid not null references public.groups (id) on delete cascade,
  member_id uuid not null references public.members (id) on delete cascade,
  created_by_member_id uuid not null,
  created_at timestamptz not null default now(),
  expires_at timestamptz not null,
  revoked_at timestamptz
);

create table if not exists public.access_ended (
  user_id uuid not null references public.profiles (id) on delete cascade,
  group_id uuid not null,
  reason text not null check (reason in ('join_undone', 'removed', 'left', 'deleted')),
  ended_at timestamptz not null default now(),
  primary key (user_id, group_id)
);

create table if not exists public.devices (
  installation_id text primary key,
  user_id uuid not null references public.profiles (id) on delete cascade,
  fcm_token text not null,
  updated_at timestamptz not null default now()
);

create table if not exists public.idempotency_keys (
  user_id uuid not null references public.profiles (id) on delete cascade,
  key text not null,
  request_hash text not null,
  status integer not null,
  body jsonb,
  created_at timestamptz not null default now(),
  primary key (user_id, key)
);

-- ---------------------------------------------------------------------------
-- Indexes
-- ---------------------------------------------------------------------------

create index if not exists groups_owner_idx on public.groups (owner_user_id) where owner_user_id is not null;
create index if not exists groups_deleted_idx on public.groups (deleted_at) where deleted_at is not null;
create index if not exists members_group_version_idx on public.members (group_id, version);
create index if not exists members_user_idx on public.members (user_id) where user_id is not null;
create unique index if not exists members_one_per_user_idx
  on public.members (group_id, user_id)
  where user_id is not null and removed_at is null;
create index if not exists expenses_group_version_idx on public.expenses (group_id, version);
create index if not exists expenses_paid_by_idx on public.expenses (paid_by_member_id);
create index if not exists expense_shares_member_idx on public.expense_shares (member_id);
create index if not exists settlements_group_version_idx on public.settlements (group_id, version);
create index if not exists settlements_from_idx on public.settlements (from_member_id);
create index if not exists settlements_to_idx on public.settlements (to_member_id);
create index if not exists links_member_idx on public.links (member_id);
create index if not exists links_group_idx on public.links (group_id);
create index if not exists devices_user_idx on public.devices (user_id);
create index if not exists access_ended_user_idx on public.access_ended (user_id, ended_at);
create index if not exists idempotency_created_idx on public.idempotency_keys (created_at);

-- ---------------------------------------------------------------------------
-- Profile bootstrap
-- ---------------------------------------------------------------------------

create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = ''
as $$
declare
  display_name text;
begin
  display_name := coalesce(
    nullif(trim(new.raw_user_meta_data ->> 'full_name'), ''),
    nullif(trim(new.raw_user_meta_data ->> 'name'), ''),
    nullif(split_part(coalesce(new.email, ''), '@', 1), ''),
    ''
  );
  insert into public.profiles (id, name)
  values (new.id, display_name)
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

revoke all on function public.handle_new_user() from public, anon, authenticated;
