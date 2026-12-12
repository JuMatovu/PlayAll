-- PlayAll Phase 11: Football Live & Sports Streaming Schema
-- Preserves separation between fixture providers and authorized broadcast streams.

create extension if not exists "pgcrypto";

create table if not exists public.stream_providers (
    id uuid primary key default gen_random_uuid(),
    slug text not null unique,
    name text not null,
    provider_type text not null check (
        provider_type in (
            'iptv_org_sports',
            'hls',
            'mpeg_dash',
            'youtube_official',
            'licensed_partner',
            'external_broadcaster'
        )
    ),
    base_domain text not null,
    requires_external_launch boolean not null default false,
    is_active boolean not null default true,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

create table if not exists public.sports_channels (
    id uuid primary key default gen_random_uuid(),
    channel_key text not null unique,
    tvg_id text,
    name text not null,
    country_code text not null default 'INT',
    logo_url text,
    stream_url text not null,
    stream_format text not null default 'HLS' check (stream_format in ('HLS', 'DASH', 'PROGRESSIVE')),
    provider_id uuid references public.stream_providers(id) on delete set null,
    is_active boolean not null default true,
    sort_order integer not null default 0,
    updated_at timestamptz not null default now()
);

create table if not exists public.competitions (
    id uuid primary key default gen_random_uuid(),
    code text not null unique,
    name text not null,
    country_code text not null default 'INT',
    emblem_url text,
    season text,
    is_featured boolean not null default false,
    sort_order integer not null default 0,
    updated_at timestamptz not null default now()
);

create table if not exists public.teams (
    id uuid primary key default gen_random_uuid(),
    external_team_id text unique,
    name text not null,
    short_name text,
    tla text,
    badge_url text,
    country_code text,
    competition_id uuid references public.competitions(id) on delete set null,
    updated_at timestamptz not null default now()
);

create table if not exists public.matches (
    id uuid primary key default gen_random_uuid(),
    external_match_id text unique,
    competition_id uuid not null references public.competitions(id) on delete cascade,
    home_team_id uuid not null references public.teams(id) on delete cascade,
    away_team_id uuid not null references public.teams(id) on delete cascade,
    kickoff_utc timestamptz not null,
    status text not null check (
        status in ('SCHEDULED', 'TIMED', 'LIVE', 'HALFTIME', 'FINISHED', 'POSTPONED', 'CANCELLED')
    ),
    match_minute integer,
    home_score integer,
    away_score integer,
    venue text,
    updated_at timestamptz not null default now()
);

create index if not exists idx_matches_kickoff on public.matches (kickoff_utc);
create index if not exists idx_matches_competition on public.matches (competition_id, status);

create table if not exists public.match_streams (
    id uuid primary key default gen_random_uuid(),
    match_id uuid not null references public.matches(id) on delete cascade,
    provider_id uuid not null references public.stream_providers(id) on delete cascade,
    sports_channel_id uuid references public.sports_channels(id) on delete set null,
    stream_url text not null,
    stream_type text not null check (
        stream_type in ('HLS', 'DASH', 'YOUTUBE_EMBED', 'PARTNER_DEEP_LINK', 'EXTERNAL_BROADCASTER')
    ),
    quality_label text,
    language text,
    is_authorized boolean not null default false,
    is_verified boolean not null default false,
    geo_regions text[] not null default array[]::text[],
    priority integer not null default 0,
    updated_at timestamptz not null default now()
);

create index if not exists idx_match_streams_match on public.match_streams (match_id, is_authorized, is_verified);

create table if not exists public.channel_health (
    id uuid primary key default gen_random_uuid(),
    sports_channel_id uuid references public.sports_channels(id) on delete cascade,
    match_stream_id uuid references public.match_streams(id) on delete cascade,
    status text not null default 'UNKNOWN' check (status in ('HEALTHY', 'DEGRADED', 'OFFLINE', 'UNKNOWN')),
    last_checked_at timestamptz not null default now(),
    latency_ms integer,
    error_code text,
    notes text
);

create table if not exists public.match_notifications (
    id uuid primary key default gen_random_uuid(),
    user_id uuid references auth.users(id) on delete cascade,
    device_install_id text not null,
    match_id uuid not null references public.matches(id) on delete cascade,
    team_id uuid references public.teams(id) on delete set null,
    notify_minutes_before integer not null default 15 check (notify_minutes_before between 1 and 120),
    is_enabled boolean not null default true,
    last_sent_at timestamptz,
    created_at timestamptz not null default now(),
    unique (device_install_id, match_id)
);

create table if not exists public.league_standings (
    id uuid primary key default gen_random_uuid(),
    competition_id uuid not null references public.competitions(id) on delete cascade,
    team_id uuid not null references public.teams(id) on delete cascade,
    position integer not null,
    played integer not null default 0,
    won integer not null default 0,
    drawn integer not null default 0,
    lost integer not null default 0,
    goals_for integer not null default 0,
    goals_against integer not null default 0,
    goal_diff integer not null default 0,
    points integer not null default 0,
    updated_at timestamptz not null default now(),
    unique (competition_id, team_id)
);

create table if not exists public.match_highlights (
    id uuid primary key default gen_random_uuid(),
    match_id uuid not null references public.matches(id) on delete cascade,
    provider_id uuid references public.stream_providers(id) on delete set null,
    title text not null,
    youtube_video_id text,
    official_url text not null,
    thumbnail_url text,
    duration_sec integer,
    is_official boolean not null default false,
    published_at timestamptz not null default now()
);
