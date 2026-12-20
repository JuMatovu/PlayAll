# PlayAll Media+ Streaming Live TV

> **Play your music and videos offline. Watch live TV online.**

## Package & Build Info
- **Application ID**: `com.aistudio.playall.tvmedia`
- **Min SDK / Target SDK**: API 24 / API 36 (Android 7–16)
- **Playback Stack**: Jetpack Media3 (`1.6.1`) ExoPlayer + HLS + MPEG-DASH + `MediaSessionService` + PiP + Coalesced Double-Tap Seek (`5/10/15/30s`) + Provider DVR + Opt-In Clear-HLS Rolling TimeShift (`Off..60m`) + Fit/Fill/Original + Audio/Subtitle/Quality Track Pickers
- **Local Persistence**: Room (`2.7.0`, schema v3 with upgrade-safe `MIGRATION_1_2` & `MIGRATION_2_3`) + DataStore Preferences (`1.1.7`)
- **Live TV Directory & EPG**: Multi-source IPTV (`IPTV-org`, `Romaxa55`, `Free-TV`, `Shovo`) + `iptv-org` JSON metadata enrichment (`channels.json`, `logos.json`, `feeds.json`, `guides.json`, `categories.json`) + weighted endpoint failover & manual source selector (`Change server` + `Previous channel`) + XXE-hardened XMLTV EPG & sticky-time TV Guide + Sports `sports.m3u`
- **Football Live Hub**: Single-day multi-timezone (`Africa/Kampala` UTC+3 & device TZ) ESPN live scores + `OpenFootball` JSON & `Open-Matchday` CSV canonical schedules + `Results` tab + Match Detail (events timeline, lineups, broadcaster attribution) + separated `SportsBroadcastProvider` (`verifiedStreams` strict `Watch Live` gating)

## Supabase Backend & Remote Config
- Migrations in `supabase/migrations/` (`001`, `002`, and `202612120003_football_canonical_crosswalks.sql`) provision `sports_channels`, `competitions`, `teams`, `matches`, `match_streams`, `stream_providers`, `channel_health`, `match_notifications`, `league_standings`, and `match_highlights` with strict Row-Level Security.
- Edge Functions in `supabase/functions/` (`football-live-sync`, `admin-channel-sync`, `match-reminder-dispatch`) keep privileged provider secrets (`API_FOOTBALL_KEY`, `SCOREBAT_API_TOKEN`, `SUPABASE_SERVICE_ROLE_KEY`) strictly on the server.
- Optionally set `SUPABASE_URL` and `SUPABASE_ANON_KEY` in the AI Studio **Secrets** panel to connect a deployed Supabase project.

## Windows PowerShell Build & Install Commands
```powershell
# Run full JVM & Robolectric test suite (36/36 tests)
.\gradlew.bat :app:testDebugUnitTest

# Build standalone debug APK (outputs to app\build\outputs\apk\debug\app-debug.apk)
.\gradlew.bat :app:assembleDebug

# Install or update on an attached Android phone while preserving user library/favorites
adb install -r .\app\build\outputs\apk\debug\app-debug.apk

# Build release APK (set KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD in environment)
.\gradlew.bat :app:assembleRelease
```

## Privacy & Third-Party Disclosures
- Public IPTV directories are fetched dynamically (`iptv-org`, `Romaxa55`, `Free-TV`, `Shovo`); each repository can be toggled independently in **Settings -> Live TV Sources**.
- Playback streams, station logos, and football badges trigger direct network requests to their respective hosts.
- Country metadata and channel listings do not guarantee viewing rights or uptime; Match Detail shows broadcaster attribution text only unless an authorized stream exists.
- Local audio, video, `.lrc` lyrics, and optional clear-HLS TimeShift ring buffers remain on your device.
