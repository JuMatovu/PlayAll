# PlayAll • Status & Verification Log

## Architecture & Recent Upgrades Implemented
- **Platform & Runtime**: Native Android Kotlin + Jetpack Compose + Material 3 (`compileSdk 36`, `minSdk 24`, `targetSdk 36`, Android 7–16), Application ID `com.aistudio.playall.tvmedia`.
- **Non-Destructive Database Schema v3**: `PlayAllDatabase` with upgrade-safe `MIGRATION_1_2` and `MIGRATION_2_3` preserving all user favorites, watch history, playlists, audio stats, video progress, and SAF persisted folders while adding canonical station crosswalks, IPTV source configurations (`iptv_source_configs`), weighted failover endpoint metrics (`stream_endpoint_metrics`), XMLTV program reminders (`xmltv_reminders`), football sync diagnostics (`football_sync_state`), and `canonicalKey` / `detailJson` / `broadcasterSummary` columns.
- **P0 Football Fix & Multi-Provider Normalization**:
  - Replaced ESPN HTTP-400 multi-day `?dates=YYYYMMDD-YYYYMMDD` requests with discrete concurrent single-day `?dates=YYYYMMDD` calls covering timezone rollover (`Africa/Kampala` UTC+3 and device timezone).
  - Resolved real per-event competition slugs when querying `soccer/all/scoreboard` instead of collapsing everything into `INT`.
  - Added `OpenFootballJsonProvider` (dynamic season discovery + modern `ft` object & legacy array score formats) and `OpenMatchdayCsvProvider` (`build_summary.json` health gating + RFC-4180 CSV quote parser), unified via `FootballCanonicalMerger` (which never lets static schedules downgrade live/finished scores).
  - Surfaced `401/403`, `429 + Retry-After`, HTML error pages, and `200` error envelopes; cached last-good matches with timestamped stale banners; added `Results` tab, `Reset filters`, configurable kickoff reminder offsets (`0/5/10/15/30m`), and `MatchDetailSheet` (key events timeline, starting XIs/lineups, venue, broadcaster attribution).
  - Deployed local Supabase migration (`202612120003_football_canonical_crosswalks.sql`) and `supabase/functions/football-live-sync/index.ts` server-side adapter (`API_FOOTBALL_KEY` / `SCOREBAT_API_TOKEN` kept strictly server-side).
- **Multi-Source Live TV, Metadata Enrichment & Weighted Failover**:
  - Integrated 4 public IPTV repositories (`IPTV-org`, `Romaxa55`, `Free-TV`, `Shovo`) with per-source Settings toggles, refresh intervals, atomic catalog staging (preserving healthy cache on truncated/invalid/HTML responses), cross-repo URL deduplication, `#EXTGRP:` parsing, and streaming JSON enrichment (`channels.json`, `logos.json`, `feeds.json`, `guides.json`, `categories.json`).
  - Added weighted stream endpoint ranking (`35%` success ratio, `25%` playback stability, `15%` startup latency, `15%` bitrate, `10%` freshness, plus explicit `isUserPreferred` pin), jittered retry + non-blocking `"Trying another source"` failover banner with `Cancel` and `Change server`, `"Change server"` bottom sheet (`Automatic` + `"Remember this source"`), and one-tap `"Previous channel"` switching.
- **Playback, Seek & Live TimeShift**:
  - Single-owner `PlaybackService` (`MediaSessionService`) + `ExoPlayer` with strict pause preservation (`userExplicitlyPaused`) across rotation, PiP, and mini-player transitions.
  - Separated single-tap overlay toggle from coalesced left/right-third double-tap seek (`5/10/15/30s`, default `10s`) plus accessible `-Xs`/`+Xs` buttons, Fit/Fill/Original aspect cycling, and audio/subtitle/quality track selection in both Live TV and Local Video players.
  - Supports **Provider DVR** (`LIVE` vs `XXs behind` + `Go live` snap and automatic `ERROR_CODE_BEHIND_LIVE_WINDOW` recovery), opt-in app-private **Local Rolling HLS TimeShift** (`Off..60m`, `HlsTimeShiftManager` loopback `127.0.0.1:0` single-pass tee cache strictly bypassed on `#EXT-X-KEY` / `SAMPLE-AES` encrypted streams, bounded disk budget + `StatFs` 150 MB free-space floor), and **Live only** mode.
- **Hardened XMLTV EPG & Sticky-Time TV Guide**:
  - XXE/DTD-safe `XmltvParser` (rejects `<!DOCTYPE`/`<!ENTITY`, enforces 12M char cap), `<category>` extraction, regional `guides.json` channel linking, Now/Next/countdown overlays on cards & player EPG sheet, `TvGuideSheet` with synchronized horizontal scroll & sticky hourly time header + **Now** line + `Jump to now`, and Android `AlarmManager` + notification program reminders (`XmltvProgramReminderScheduler`).

## Decisions & Notes
- Preserved `applicationId = "com.aistudio.playall.tvmedia"`, namespace `com.example`, `debug.keystore`, all signing configs, and all user data on upgrade.
- Kept broad storage permissions (`READ_MEDIA_VIDEO`, `MANAGE_EXTERNAL_STORAGE`, `SCHEDULE_EXACT_ALARM`) absent per Google Play compliance.
- Kept all third-party provider secrets strictly out of `.env.example`, `BuildConfig`, and client Kotlin sources.

## Verification & APK Output
- **Compilation & APK Build**: `compile_applet` and `./gradlew :app:assembleDebug` succeeded cleanly.
- **Unit & Robolectric Regression Tests (`./gradlew :app:testDebugUnitTest`)**: 36/36 tests passed across:
  - `DatabaseMigrationTest` (real SQLite v1 user data migrated through `MIGRATION_1_2` + `MIGRATION_2_3` -> v3 with zero data loss and verified Room schema)
  - `FootballRegressionTest` & `FootballProvidersTest` (single-day ESPN query & `INT` slug resolution, HTTP `429 + Retry-After` / `403` / HTML / error envelopes, summary timeline & lineups, `OpenFootball` dynamic season & score shapes, `OpenMatchday` `build_summary.json` & CSV quotes, `FootballCanonicalMerger` score protection, `Africa/Kampala` UTC+3 rollover, `verifiedStreams` gating)
  - `LiveTvMultiSourceTest` (`#EXTGRP:`, cross-repo URL dedupe, weighted endpoint ranking, `channels/logos/feeds/guides` enrichment)
  - `PlaybackTimeShiftTest` (`computeClampedSeekTarget`, double-tap coalescing, `#EXT-X-KEY` / `SAMPLE-AES` DRM bypass, bounded disk + `StatFs` eviction, `LiveCapabilityMode` classification)
  - `XmltvGuideTest` (XXE/DTD rejection, UTC offset parsing, overnight boundaries, category extraction)
  - `PlayAllParsersTest` & `ExampleRobolectricTest`
- **Standalone Debug APK**: `app/build/outputs/apk/debug/app-debug.apk`
- **APK SHA-256**: `ce2afefb7d80e4d198577246bce8092e161f72404f29cd0b51fc224a0a398918`
- **Remaining Physical Device Checks**: No Android device or ADB emulator is attached in this cloud container; interactive verification of live HLS/MPEG-DASH playback over phone networks, opt-in TimeShift scrubbing during live streams, orientation/PiP persistence, TalkBack announcements, and Bluetooth headset transport controls remains for a physical Android handset (`adb install -r app/build/outputs/apk/debug/app-debug.apk`).
