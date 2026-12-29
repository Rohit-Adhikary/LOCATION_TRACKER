-- PathTrace Supabase Schema (PostGIS + strict per-user RLS)
-- Apply inside Supabase SQL Editor. No secrets or hardcoded keys are stored here.

create extension if not exists postgis with schema extensions;

create table if not exists public.tracking_sessions (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    title text not null,
    start_time_utc_ms bigint not null,
    end_time_utc_ms bigint,
    total_distance_meters double precision not null default 0,
    moving_duration_ms bigint not null default 0,
    stopped_duration_ms bigint not null default 0,
    max_speed_mps real not null default 0,
    point_count integer not null default 0,
    cached_hit_count integer not null default 0,
    is_active boolean not null default false,
    updated_at timestamptz not null default now()
);

create index if not exists idx_tracking_sessions_user_start
    on public.tracking_sessions (user_id, start_time_utc_ms desc);

create table if not exists public.saved_places (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    name text not null,
    center_lat double precision not null check (center_lat between -90 and 90),
    center_lon double precision not null check (center_lon between -180 and 180),
    radius_meters real not null default 50 check (radius_meters > 0),
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create index if not exists idx_saved_places_user
    on public.saved_places (user_id, name);

create table if not exists public.location_points (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    session_id uuid not null references public.tracking_sessions(id) on delete cascade,
    latitude double precision not null check (latitude between -90 and 90),
    longitude double precision not null check (longitude between -180 and 180),
    altitude_meters double precision,
    accuracy_meters real not null,
    speed_mps real not null default 0,
    bearing_degrees real not null default 0,
    displacement_meters real not null default 0,
    timestamp_utc_ms bigint not null,
    elapsed_realtime_nanos bigint not null default 0,
    provider text not null,
    geom extensions.geography(Point, 4326)
);

create index if not exists idx_location_points_user_time
    on public.location_points (user_id, timestamp_utc_ms desc);
create index if not exists idx_location_points_session_time
    on public.location_points (session_id, timestamp_utc_ms asc);
create index if not exists idx_location_points_geom
    on public.location_points using gist (geom);

create table if not exists public.stay_episodes (
    id uuid primary key,
    user_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
    session_id uuid references public.tracking_sessions(id) on delete set null,
    place_id uuid references public.saved_places(id) on delete set null,
    center_lat double precision not null check (center_lat between -90 and 90),
    center_lon double precision not null check (center_lon between -180 and 180),
    arrived_at_utc_ms bigint not null,
    departed_at_utc_ms bigint not null,
    duration_ms bigint not null default 0,
    sample_count integer not null default 1,
    updated_at timestamptz not null default now()
);

create index if not exists idx_stay_episodes_user_arrived
    on public.stay_episodes (user_id, arrived_at_utc_ms desc);
create index if not exists idx_stay_episodes_place_id
    on public.stay_episodes (place_id) where place_id is not null;
create index if not exists idx_stay_episodes_session_id
    on public.stay_episodes (session_id) where session_id is not null;

create or replace function public.set_location_point_geom()
returns trigger
language plpgsql
security invoker
set search_path = ''
as $$
begin
    new.geom := extensions.st_setsrid(extensions.st_makepoint(new.longitude, new.latitude), 4326)::extensions.geography;
    return new;
end;
$$;

drop trigger if exists trg_location_points_set_geom on public.location_points;
create trigger trg_location_points_set_geom
    before insert or update of latitude, longitude on public.location_points
    for each row execute function public.set_location_point_geom();

alter table public.tracking_sessions enable row level security;
alter table public.saved_places enable row level security;
alter table public.location_points enable row level security;
alter table public.stay_episodes enable row level security;

revoke all on public.tracking_sessions, public.saved_places, public.location_points, public.stay_episodes from anon;
grant select, insert, update, delete on public.tracking_sessions, public.saved_places, public.location_points, public.stay_episodes to authenticated;

drop policy if exists "sessions_select_own" on public.tracking_sessions;
create policy "sessions_select_own" on public.tracking_sessions for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "sessions_insert_own" on public.tracking_sessions;
create policy "sessions_insert_own" on public.tracking_sessions for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "sessions_update_own" on public.tracking_sessions;
create policy "sessions_update_own" on public.tracking_sessions for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
drop policy if exists "sessions_delete_own" on public.tracking_sessions;
create policy "sessions_delete_own" on public.tracking_sessions for delete to authenticated using ((select auth.uid()) = user_id);

drop policy if exists "places_select_own" on public.saved_places;
create policy "places_select_own" on public.saved_places for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "places_insert_own" on public.saved_places;
create policy "places_insert_own" on public.saved_places for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "places_update_own" on public.saved_places;
create policy "places_update_own" on public.saved_places for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
drop policy if exists "places_delete_own" on public.saved_places;
create policy "places_delete_own" on public.saved_places for delete to authenticated using ((select auth.uid()) = user_id);

drop policy if exists "points_select_own" on public.location_points;
create policy "points_select_own" on public.location_points for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "points_insert_own" on public.location_points;
create policy "points_insert_own" on public.location_points for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "points_update_own" on public.location_points;
create policy "points_update_own" on public.location_points for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
drop policy if exists "points_delete_own" on public.location_points;
create policy "points_delete_own" on public.location_points for delete to authenticated using ((select auth.uid()) = user_id);

drop policy if exists "stays_select_own" on public.stay_episodes;
create policy "stays_select_own" on public.stay_episodes for select to authenticated using ((select auth.uid()) = user_id);
drop policy if exists "stays_insert_own" on public.stay_episodes;
create policy "stays_insert_own" on public.stay_episodes for insert to authenticated with check ((select auth.uid()) = user_id);
drop policy if exists "stays_update_own" on public.stay_episodes;
create policy "stays_update_own" on public.stay_episodes for update to authenticated using ((select auth.uid()) = user_id) with check ((select auth.uid()) = user_id);
drop policy if exists "stays_delete_own" on public.stay_episodes;
create policy "stays_delete_own" on public.stay_episodes for delete to authenticated using ((select auth.uid()) = user_id);

create or replace view public.daily_travel_summary
with (security_invoker = true) as
select
    user_id,
    (to_timestamp(start_time_utc_ms / 1000.0) at time zone 'Asia/Dhaka')::date as local_date,
    count(*) as session_count,
    coalesce(sum(total_distance_meters), 0) as total_distance_meters,
    coalesce(sum(moving_duration_ms), 0) as moving_duration_ms,
    coalesce(sum(stopped_duration_ms), 0) as stopped_duration_ms,
    coalesce(sum(point_count), 0) as total_points
from public.tracking_sessions
group by user_id, (to_timestamp(start_time_utc_ms / 1000.0) at time zone 'Asia/Dhaka')::date;

revoke all on public.daily_travel_summary from anon;
grant select on public.daily_travel_summary to authenticated;
