// PlayAll Supabase Edge Function: football-live-sync
// Proxies API-Football v3 (x-apisports-key) and optional ScoreBat highlights feed on the server.
// Implements DB caching, short-lease request coalescing, envelope validation, quota tracking, and 429 propagation.

import { createClient } from "https://esm.sh/@supabase/supabase-js@2";

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers": "authorization, x-client-info, apikey, content-type, x-correlation-id",
};

interface NormalizedStatus {
  status: string;
  minute: string | null;
}

export function mapApiFootballStatus(shortCode: string | null | undefined, elapsed: number | null | undefined): NormalizedStatus {
  const s = (shortCode ?? "").trim().toUpperCase();
  const minStr = elapsed && elapsed > 0 ? `${elapsed}'` : null;
  switch (s) {
    case "1H":
    case "2H":
    case "ET":
      return { status: "LIVE", minute: minStr ?? s };
    case "HT":
      return { status: "HALFTIME", minute: "HT" };
    case "BT":
      return { status: "HALFTIME", minute: "BT" };
    case "P":
      return { status: "LIVE", minute: "PEN" };
    case "SUSP":
    case "INT":
      return { status: "INTERRUPTED", minute: s };
    case "FT":
      return { status: "FINISHED", minute: "FT" };
    case "AET":
      return { status: "FINISHED", minute: "AET" };
    case "PEN":
      return { status: "FINISHED", minute: "PEN" };
    case "PST":
      return { status: "POSTPONED", minute: "PST" };
    case "CANC":
    case "ABD":
      return { status: "CANCELLED", minute: s };
    case "AWD":
    case "WO":
      return { status: "FINISHED", minute: s };
    case "NS":
    case "TBD":
    default:
      return { status: "SCHEDULED", minute: null };
  }
}

function validateJsonEnvelope(json: unknown): { ok: boolean; errorMessage?: string } {
  if (!json || typeof json !== "object") {
    return { ok: false, errorMessage: "Upstream returned non-JSON object" };
  }
  const obj = json as Record<string, unknown>;
  const errors = obj["errors"];
  if (Array.isArray(errors) && errors.length > 0) {
    return { ok: false, errorMessage: `Upstream provider reported error: ${String(errors[0])}` };
  }
  if (errors && typeof errors === "object" && Object.keys(errors as Record<string, unknown>).length > 0) {
    const firstVal = Object.values(errors as Record<string, unknown>)[0];
    return { ok: false, errorMessage: `Upstream provider error: ${String(firstVal)}` };
  }
  if (!Array.isArray(obj["response"]) && obj["results"] === undefined) {
    return { ok: false, errorMessage: "Unexpected upstream response schema" };
  }
  return { ok: true };
}

Deno.serve(async (req: Request) => {
  if (req.method === "OPTIONS") {
    return new Response("ok", { headers: corsHeaders });
  }

  const correlationId = req.headers.get("x-correlation-id") || crypto.randomUUID();
  const supabaseUrl = Deno.env.get("SUPABASE_URL") ?? "";
  const serviceKey = Deno.env.get("SUPABASE_SERVICE_ROLE_KEY") ?? "";
  const apiFootballKey = Deno.env.get("API_FOOTBALL_KEY") ?? "";
  const scorebatToken = Deno.env.get("SCOREBAT_API_TOKEN") ?? "";

  if (!supabaseUrl || !serviceKey) {
    return jsonResponse({ error: "Server Supabase configuration missing", correlationId }, 500);
  }

  const url = new URL(req.url);
  const mode = url.searchParams.get("mode") || "matches";
  const date = url.searchParams.get("date") || new Date().toISOString().slice(0, 10);
  const timezone = url.searchParams.get("timezone") || "UTC";
  const league = url.searchParams.get("league") || "";
  const season = url.searchParams.get("season") || "";
  const fixtureId = url.searchParams.get("fixture") || "";

  const cacheKey = `v3:${mode}:${date}:${timezone}:${league}:${season}:${fixtureId}`;
  const admin = createClient(supabaseUrl, serviceKey);
  const now = Date.now();

  // 1. Check fresh DB cache first
  const { data: cached } = await admin
    .from("football_provider_cache")
    .select("*")
    .eq("cache_key", cacheKey)
    .maybeSingle();

  if (cached && new Date(cached.expires_at).getTime() > now) {
    return jsonResponse({
      source: cached.provider_name,
      cached: true,
      fetchedAt: cached.fetched_at,
      quotaRemaining: cached.quota_remaining,
      correlationId,
      data: cached.payload,
    }, 200);
  }

  // Respect upstream Retry-After cooldown if previously rate-limited
  if (cached?.retry_after_at && new Date(cached.retry_after_at).getTime() > now) {
    const retrySec = Math.max(1, Math.ceil((new Date(cached.retry_after_at).getTime() - now) / 1000));
    return jsonResponse(
      {
        error: "Rate limited; serving last known snapshot",
        retryAfterSeconds: retrySec,
        stale: true,
        fetchedAt: cached.fetched_at,
        correlationId,
        data: cached.payload ?? { matches: [], highlights: [] },
      },
      cached.payload ? 200 : 429,
      { "Retry-After": String(retrySec) }
    );
  }

  // 2. Request coalescing lease (prevents burst quota burn)
  if (cached?.in_flight_until && new Date(cached.in_flight_until).getTime() > now && cached.payload) {
    return jsonResponse({
      source: cached.provider_name,
      cached: true,
      coalesced: true,
      fetchedAt: cached.fetched_at,
      correlationId,
      data: cached.payload,
    }, 200);
  }

  if (mode === "highlights") {
    if (!scorebatToken) {
      return jsonResponse({ error: "ScoreBat token not configured on server", correlationId, data: { highlights: [] } }, 200);
    }
    const sbUrl = `https://www.scorebat.com/video-api/v3/feed/?token=${encodeURIComponent(scorebatToken)}`;
    const sbRes = await fetch(sbUrl, { headers: { Accept: "application/json" } });
    if (!sbRes.ok) {
      return jsonResponse(
        { error: `Highlights upstream HTTP ${sbRes.status}`, correlationId, data: cached?.payload ?? { highlights: [] } },
        sbRes.status === 429 ? 429 : 502
      );
    }
    const sbBody = await sbRes.json();
    const payload = { highlights: Array.isArray(sbBody?.response) ? sbBody.response.slice(0, 40) : [] };
    await admin.from("football_provider_cache").upsert({
      cache_key: cacheKey,
      provider_name: "scorebat_v3",
      payload,
      fetched_at: new Date().toISOString(),
      expires_at: new Date(now + 15 * 60_000).toISOString(),
      provider_status: sbRes.status,
      correlation_id: correlationId,
    });
    return jsonResponse({ source: "scorebat_v3", cached: false, fetchedAt: new Date().toISOString(), correlationId, data: payload }, 200);
  }

  if (!apiFootballKey) {
    return jsonResponse(
      { error: "API_FOOTBALL_KEY not configured on server", correlationId, data: { matches: [] } },
      503
    );
  }

  // Acquire 10s coalescing lock
  await admin.from("football_provider_cache").upsert({
    cache_key: cacheKey,
    provider_name: "api_football_v3",
    payload: cached?.payload ?? { matches: [] },
    fetched_at: cached?.fetched_at ?? new Date().toISOString(),
    expires_at: cached?.expires_at ?? new Date(now).toISOString(),
    in_flight_until: new Date(now + 10_000).toISOString(),
    correlation_id: correlationId,
  });

  let endpoint = `https://v3.football.api-sports.io/fixtures?date=${encodeURIComponent(date)}&timezone=${encodeURIComponent(timezone)}`;
  let ttlMs = 120_000;
  if (mode === "live") {
    endpoint = `https://v3.football.api-sports.io/fixtures?live=all&timezone=${encodeURIComponent(timezone)}`;
    ttlMs = 30_000;
  } else if (fixtureId) {
    endpoint = `https://v3.football.api-sports.io/fixtures?id=${encodeURIComponent(fixtureId)}`;
    ttlMs = 60_000;
  } else if (mode === "standings" && league && season) {
    endpoint = `https://v3.football.api-sports.io/standings?league=${encodeURIComponent(league)}&season=${encodeURIComponent(season)}`;
    ttlMs = 900_000;
  }

  const upstream = await fetch(endpoint, {
    headers: {
      "x-apisports-key": apiFootballKey,
      Accept: "application/json",
    },
  });

  const quotaRem = Number(upstream.headers.get("x-ratelimit-requests-remaining"));
  const retryHeader = upstream.headers.get("retry-after");
  const retrySec = retryHeader ? Math.max(1, Number(retryHeader) || 60) : 60;

  if (upstream.status === 429) {
    await admin.from("football_provider_cache").upsert({
      cache_key: cacheKey,
      provider_name: "api_football_v3",
      payload: cached?.payload ?? { matches: [] },
      fetched_at: cached?.fetched_at ?? new Date().toISOString(),
      expires_at: new Date(now + retrySec * 1000).toISOString(),
      provider_status: 429,
      retry_after_at: new Date(now + retrySec * 1000).toISOString(),
      in_flight_until: null,
      correlation_id: correlationId,
    });
    return jsonResponse(
      { error: "Upstream rate limit exceeded", retryAfterSeconds: retrySec, correlationId },
      429,
      { "Retry-After": String(retrySec) }
    );
  }

  const rawText = await upstream.text();
  if (!upstream.ok || rawText.trimStart().startsWith("<")) {
    return jsonResponse(
      { error: `Upstream returned HTTP ${upstream.status}`, correlationId, data: cached?.payload ?? null },
      upstream.status >= 400 ? upstream.status : 502
    );
  }

  let parsed: Record<string, unknown>;
  try {
    parsed = JSON.parse(rawText);
  } catch {
    return jsonResponse({ error: "Invalid upstream JSON", correlationId }, 502);
  }

  const validation = validateJsonEnvelope(parsed);
  if (!validation.ok) {
    return jsonResponse({ error: validation.errorMessage, correlationId }, 502);
  }

  const responseArr = Array.isArray(parsed["response"]) ? (parsed["response"] as Record<string, unknown>[]) : [];

  const normalizedPayload = mode === "standings"
    ? { standings: responseArr }
    : fixtureId
    ? { fixtureDetail: responseArr[0] ?? null }
    : {
        matches: responseArr.map((item) => {
          const fix = (item["fixture"] ?? {}) as Record<string, unknown>;
          const lg = (item["league"] ?? {}) as Record<string, unknown>;
          const teams = (item["teams"] ?? {}) as Record<string, Record<string, unknown>>;
          const goals = (item["goals"] ?? {}) as Record<string, number | null>;
          const st = (fix["status"] ?? {}) as Record<string, unknown>;
          const mapped = mapApiFootballStatus(
            String(st["short"] ?? "NS"),
            typeof st["elapsed"] === "number" ? (st["elapsed"] as number) : null
          );
          return {
            matchId: `af_${String(fix["id"] ?? "")}`,
            rawStatus: String(st["short"] ?? "NS"),
            status: mapped.status,
            matchMinute: mapped.minute,
            kickoffUtc: fix["date"],
            venue: (fix["venue"] as Record<string, unknown> | undefined)?.["name"] ?? null,
            competitionId: String(lg["id"] ?? ""),
            competitionName: String(lg["name"] ?? ""),
            competitionCountry: String(lg["country"] ?? "INT"),
            competitionEmblem: lg["logo"] ?? null,
            homeTeamId: `team_${String(teams["home"]?.["id"] ?? "")}`,
            homeTeamName: String(teams["home"]?.["name"] ?? ""),
            homeTeamBadge: teams["home"]?.["logo"] ?? null,
            awayTeamId: `team_${String(teams["away"]?.["id"] ?? "")}`,
            awayTeamName: String(teams["away"]?.["name"] ?? ""),
            awayTeamBadge: teams["away"]?.["logo"] ?? null,
            homeScore: goals["home"] ?? null,
            awayScore: goals["away"] ?? null,
          };
        }),
      };

  await admin.from("football_provider_cache").upsert({
    cache_key: cacheKey,
    provider_name: "api_football_v3",
    payload: normalizedPayload,
    fetched_at: new Date().toISOString(),
    expires_at: new Date(now + ttlMs).toISOString(),
    provider_status: 200,
    quota_remaining: Number.isFinite(quotaRem) ? quotaRem : null,
    retry_after_at: null,
    in_flight_until: null,
    correlation_id: correlationId,
  });

  return jsonResponse({
    source: "api_football_v3",
    cached: false,
    fetchedAt: new Date().toISOString(),
    quotaRemaining: Number.isFinite(quotaRem) ? quotaRem : null,
    correlationId,
    data: normalizedPayload,
  }, 200);
});

function jsonResponse(body: unknown, status: number, extraHeaders: Record<string, string> = {}) {
  return new Response(JSON.stringify(body), {
    status,
    headers: {
      ...corsHeaders,
      ...extraHeaders,
      "Content-Type": "application/json",
    },
  });
}
