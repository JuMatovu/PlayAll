# FOOTBALL_FIX.md — PlayAll Mobile Football Diagnosis & Repair Report

## 1. Executive Summary
When navigating from **Home → Live TV → Football**, users observed an empty Football schedule (`Today`, `Live`, `Upcoming`) with 0 fixtures displayed or only an unexplained blank/empty state despite a working internet connection.

Live verification against the upstream endpoints and end-to-end tracing of `OpenPublicFootballFixtureProvider` → `FootballRepository` → `FootballDao` → `FootballViewModel` → `FootballHubScreen` identified **one primary blocking API defect** plus **four UI/filtering/resilience defects**.

---

## 2. Root Causes Verified

### Root Cause 1 (Primary P0 Blocker): ESPN Date-Range Query Returns `HTTP 400`
- **Where**: `app/src/main/java/com/example/data/football/FootballProviders.kt` (`OpenPublicFootballFixtureProvider.fetchCompetitionsAndMatches`, `buildUtcDateWindowParam`)
- **What happened**:
  - `buildUtcDateWindowParam(now)` generated a multi-day range string `YYYYMMDD-YYYYMMDD` (e.g., `20261211-20261217`).
  - `OpenPublicFootballFixtureProvider` appended `?dates=$dateRange` to every per-league request (`eng.1`, `uefa.champions`, `esp.1`, `ita.1`, `ger.1`, `fra.1`, `caf.nations`, `uga.1`) and to the fallback `all/scoreboard?dates=$dateRange` request.
  - **Live upstream evidence**:
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261211-20261217` → **HTTP 400** `{"code":400,"message":"Failed to get events endpoint."}`
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261212-20261213` → **HTTP 400** `{"code":400,"message":"Failed to get events endpoint."}`
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/eng.1/scoreboard?dates=20261212` → **HTTP 200** (`4` events)
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/esp.1/scoreboard?dates=20261212` → **HTTP 200** (`4` events)
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/ita.1/scoreboard?dates=20261212` → **HTTP 200** (`3` events)
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/ger.1/scoreboard?dates=20261212` → **HTTP 200** (`5` events)
    - `GET https://site.api.espn.com/apis/site/v2/sports/soccer/fra.1/scoreboard?dates=20261212` → **HTTP 200** (`5` events)
  - Because `OpenPublicFootballFixtureProvider` returned `emptyList()` for any non-2xx per-league call and then hit the same `HTTP 400` on `all/scoreboard?dates=...`, **0 matches were returned across all 8 competitions** on every refresh.

### Root Cause 2: `all/scoreboard` Overwrote Real Competition Codes with `"INT"`
- **Where**: `OpenPublicFootballFixtureProvider.parseScoreboardJson`
- **What happened**:
  - When falling back to `all/scoreboard`, every match received `competitionCode = "INT"`, discarding the actual competition slug present in the ESPN payload. Any user filtering by a league chip saw zero matches from `all/scoreboard`.

### Root Cause 3: Missing Date Navigation, `Results` View, and UTC-Midnight Timezone Boundaries
- **Where**: `FootballViewModel.kt`, `FootballHubScreen.kt`
- **What happened**:
  - `Today` previously filtered against a single `Calendar.getInstance()` window with **no date strip or date picker**, and finished matches had no `Results` section.
  - Fixtures near UTC midnight (e.g., `21:30 UTC` = `00:30` the following day in `Africa/Kampala`) cannot be browsed across day boundaries without explicit date-window fetches (single-day `YYYYMMDD` queries across yesterday/today/tomorrow/+2d/+3d) and timezone-aware `ZonedDateTime` local-day bucketing.

### Root Cause 4: Missing Multi-Provider Fallback, Body Error Validation, & Actionable Empty States
- **Where**: `FootballProviders.kt`, `FootballRepository.kt`, `FootballHubScreen.kt`
- **What happened**:
  - Only a single unauthenticated ESPN direct call existed—no server-side API-Football v3 Edge Function integration (`x-apisports-key` kept strictly on server) and no key-free open schedule/result backup (`openfootball/football.json` current-season files + `L1nu-X/open-matchday` with `build_summary.json` verification).
  - HTTP 200 JSON error envelopes, rate limits (`429`), auth errors (`401/403`), HTML error pages, and empty live windows had no normalized state machine distinguishing:
    - loading,
    - live matches empty vs valid empty day vs filtered-to-zero (**Reset filters** CTA),
    - cached stale data with last-updated timestamp,
    - match detail inspection with **No broadcast listed** when unlinked,
    - sanitized correlation-ID diagnostics (`correlationId` logged without keys/tokens).

---

## 3. Fixes Implemented
1. **Single-Day Concurrent ESPN Queries (`YYYYMMDD`) & Real Slug Mapping**:
   - Replaced the invalid `YYYYMMDD-YYYYMMDD` range query with bounded concurrent single-day `YYYYMMDD` fetches covering `[selectedDate - 1d .. selectedDate + 3d]` (respecting UTC + device/Kampala rollover) plus league-slug resolution on `all/scoreboard`.
   - Added `/summary?event={id}` detail loading for goals/cards/subs events, lineups, and broadcaster attribution (`"No broadcast listed"` unless an authorized playable stream is verified).
2. **Server-Side API-Football v3 + ScoreBat Highlights Backend (`supabase/`)**:
   - Added `supabase/migrations/202612130001_football_api_v3_and_epg.sql` and `supabase/functions/football-live-sync/index.ts` implementing authenticated server-side calls to `https://v3.football.api-sports.io` (`x-apisports-key`), ScoreBat highlights, global database caching (`football_provider_cache`), request coalescing, `errors`/`results`/`response` body validation, exact status mapping (`1H/HT/2H/ET/BT/P/SUSP/INT/FT/AET/PEN/PST/CANC/ABD/AWD/WO/NS/TBD`), and quota protection.
3. **Key-Free Open Schedule/Result Backup (`OpenFootballJsonProvider` & `OpenMatchdayCsvProvider`)**:
   - Dynamically discovers current-season directories from `openfootball/football.json` (e.g. `2026-27/en.1.json`, `es.1.json`, `de.1.json`, `it.1.json`, `fr.1.json`) and validates `build_summary.json` + quoted CSVs (`results_{season}.csv`, `fixtures_{season}.csv`) in `L1nu-X/open-matchday`.
   - Deduplicates by canonical match key without ever letting stale CSVs downgrade verified `LIVE`/`HALFTIME`/`FINISHED` scores.
4. **Upgraded Room Schema (`MIGRATION_2_3`) & Football Hub UI**:
   - Added upgrade-safe Room migration `2 -> 3` preserving all user playlists, favorites, watch history, audio/video progress, and reminders.
   - Defaulted Football Hub to **Today** with horizontal **Date Strip + Calendar Picker**, **Live now**, **Upcoming**, **Results**, **Standings**, **Highlights**, **Sports TV**, **My Teams**, **Search + League Filter + Reset filters**, **Last updated** / stale-cache banners, configurable **Reminder offsets** (`0/5/10/15/30 min`), and **Match Detail Sheet** with events, lineups, and explicit broadcast status.

---

## 4. Before / After Evidence (Live API Check & Regression Tests)
| Check | Before Fix | After Fix |
| --- | --- | --- |
| `eng.1/scoreboard` query (`2026-12-12`) | `dates=20261211-20261217` → **HTTP 400** (`0` matches) | Single-day `dates=20261212` → **HTTP 200** (`4` EPL matches) |
| Top-5 leagues (`eng.1`, `esp.1`, `ita.1`, `ger.1`, `fra.1`) on `2026-12-12` | **0 matches** (`HTTP 400` on all leagues) | **21 real matches** loaded + standings across all 8 leagues |
| `Africa/Kampala` (`UTC+3`) `21:30 UTC` kickoff bucketing | Could fall out of device day boundary without range/TZ window | Grouped on **next local day (`00:30 EAT`)** via `ZoneId` bounds |
| Filter + Search -> 0 matches | Generic message without filter reset | **"Reset filters"** CTA + non-blank tab transitions |
| Empty Live tab | Stuck or confusing | **"No matches live right now."** + **Open Today** / **Next match** |
