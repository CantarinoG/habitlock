-- Habitlock schema. Paste into the Supabase SQL Editor and run once.
-- Every row belongs to one user, and row level security keeps users apart.

create table public.categories (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null check (char_length(id) <= 80),
  parent_id text check (char_length(parent_id) <= 80),
  name text not null check (char_length(name) <= 200),
  icon text not null check (char_length(icon) <= 40),
  color text not null check (char_length(color) <= 40),
  sort_order integer not null default 0,
  deleted boolean not null default false,
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp(),
  primary key (user_id, id)
);

create table public.habits (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null check (char_length(id) <= 80),
  title text not null check (char_length(title) <= 500),
  description text not null default '' check (char_length(description) <= 5000),
  category_id text not null check (char_length(category_id) <= 80),
  subcategory_id text check (char_length(subcategory_id) <= 80),
  start_date date not null,
  time smallint not null check (time between 0 and 1439),
  days smallint not null check (days between 1 and 127),
  proof text not null check (proof in ('manual', 'photo')),
  prompt text not null default '' check (char_length(prompt) <= 5000),
  reminder text not null check (reminder in ('notify', 'alarm', 'repeat', 'block')),
  remind_at smallint not null check (remind_at between 0 and 1439),
  every_minutes integer not null default 10 check (every_minutes between 1 and 1440),
  fail_at smallint check (fail_at between 0 and 1439),
  active_from bigint not null,
  deleted boolean not null default false,
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp(),
  primary key (user_id, id)
);

create table public.entries (
  user_id uuid not null default auth.uid() references auth.users (id) on delete cascade,
  id text not null check (char_length(id) <= 100),
  habit_id text not null check (char_length(habit_id) <= 80),
  date date not null,
  status text not null check (status in ('open', 'done', 'failed', 'waiting')),
  auto boolean not null default false,
  note text check (char_length(note) <= 2000),
  updated_at bigint not null,
  synced_at timestamptz not null default clock_timestamp(),
  primary key (user_id, id)
);

create index categories_sync on public.categories (user_id, synced_at);
create index habits_sync on public.habits (user_id, synced_at);
create index entries_sync on public.entries (user_id, synced_at);

-- The server applies the same conflict rules as the app, in case two devices upload at once.
create function public.keep_newest() returns trigger language plpgsql set search_path = '' as $$
begin
  if new.updated_at < old.updated_at then
    return null;
  end if;
  new.synced_at := clock_timestamp();
  return new;
end $$;

create function public.keep_newest_entry() returns trigger language plpgsql set search_path = '' as $$
declare
  old_decided boolean := not old.auto and old.status <> 'open';
  new_decided boolean := not new.auto and new.status <> 'open';
begin
  -- A failure recorded by the clock never replaces something the user did.
  if new.auto and old_decided then
    return null;
  end if;
  if new.updated_at < old.updated_at and not (old.auto and new_decided) then
    return null;
  end if;
  new.synced_at := clock_timestamp();
  return new;
end $$;

create trigger keep_newest before update on public.categories for each row execute function public.keep_newest();
create trigger keep_newest before update on public.habits for each row execute function public.keep_newest();
create trigger keep_newest before update on public.entries for each row execute function public.keep_newest_entry();

create function public.stamp_synced() returns trigger language plpgsql set search_path = '' as $$
begin
  new.synced_at := clock_timestamp();
  return new;
end $$;

create trigger stamp_synced before insert on public.categories for each row execute function public.stamp_synced();
create trigger stamp_synced before insert on public.habits for each row execute function public.stamp_synced();
create trigger stamp_synced before insert on public.entries for each row execute function public.stamp_synced();

alter table public.categories enable row level security;
alter table public.habits enable row level security;
alter table public.entries enable row level security;

create policy own_rows on public.categories for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
create policy own_rows on public.habits for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
create policy own_rows on public.entries for all to authenticated
  using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);

-- Rows are marked as deleted rather than removed, so nobody needs delete rights.
revoke all on public.categories, public.habits, public.entries from anon, authenticated;
grant select, insert, update on public.categories, public.habits, public.entries to authenticated;
