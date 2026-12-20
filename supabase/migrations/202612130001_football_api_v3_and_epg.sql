-- PlayAll Football v3 cache, match provenance, match details, and request coalescing

create table if not exists public.football_provider_cache (
    cache_key text primary key,
    provider_name text not null,
    payload jsonb not null,
    fetched_at timestamptz not null default now(),
    expires_at timestamptz not null,
    etag text,
    provider_status integer,
    quota_remaining integer,
    retry_after_at timestamptz,
    in_flight_until timestamptz,
    correlation_id text
);

create index if not exists idx_football_provider_cache_expires on public.football_provider_cache (expires_at);

alter table public.matches
    add column if not exists raw_status text not null default '',
    add column if not exists canonical_key text not null default '',
    add column if not exists broadcaster_summary text,
    add column if not exists detail_json jsonb;

create index if not exists idx_matches_canonical_key on public.matches (canonical_key);

alter table public.football_provider_cache enable row level security;

create policy "Public read non-sensitive football cache"
    on public.football_provider_cache for select
    using (true);

create policy "Admin write football provider cache"
    on public.football_provider_cache for all
    using (public.is_playall_admin())
    with check (public.is_playall_admin());
