-- PlayAll Phase 11: Row-Level Security & Admin-Only Stream Governance
-- Only authorized administrators may create, update, or remove streaming sources.

create table if not exists public.admin_users (
    user_id uuid primary key references auth.users(id) on delete cascade,
    granted_at timestamptz not null default now()
);

alter table public.admin_users enable row level security;
alter table public.stream_providers enable row level security;
alter table public.sports_channels enable row level security;
alter table public.competitions enable row level security;
alter table public.teams enable row level security;
alter table public.matches enable row level security;
alter table public.match_streams enable row level security;
alter table public.channel_health enable row level security;
alter table public.match_notifications enable row level security;
alter table public.league_standings enable row level security;
alter table public.match_highlights enable row level security;

create or replace function public.is_playall_admin()
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1 from public.admin_users where user_id = auth.uid()
    ) or coalesce((auth.jwt() -> 'app_metadata' ->> 'role') = 'admin', false);
$$;

-- Public read-only access for verified/active catalog data
create policy "Public read active stream providers"
    on public.stream_providers for select
    using (is_active = true or public.is_playall_admin());

create policy "Public read active sports channels"
    on public.sports_channels for select
    using (is_active = true or public.is_playall_admin());

create policy "Public read competitions"
    on public.competitions for select
    using (true);

create policy "Public read teams"
    on public.teams for select
    using (true);

create policy "Public read matches"
    on public.matches for select
    using (true);

-- Strict verification gate: clients can only read authorized + verified broadcasts
create policy "Public read verified authorized match streams"
    on public.match_streams for select
    using ((is_authorized = true and is_verified = true) or public.is_playall_admin());

create policy "Public read channel health"
    on public.channel_health for select
    using (true);

create policy "Public read league standings"
    on public.league_standings for select
    using (true);

create policy "Public read official highlights"
    on public.match_highlights for select
    using (is_official = true or public.is_playall_admin());

-- Admin-only writes across all sports, fixture, and stream tables
create policy "Admin write stream_providers"
    on public.stream_providers for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write sports_channels"
    on public.sports_channels for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write competitions"
    on public.competitions for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write teams"
    on public.teams for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write matches"
    on public.matches for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write match_streams"
    on public.match_streams for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write channel_health"
    on public.channel_health for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write league_standings"
    on public.league_standings for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

create policy "Admin write match_highlights"
    on public.match_highlights for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());

-- User-scoped match notifications
create policy "Users manage own match notifications"
    on public.match_notifications for all
    using (auth.uid() = user_id or public.is_playall_admin())
    with check (auth.uid() = user_id or public.is_playall_admin());
