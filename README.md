# PlayAll Media+ Streaming Live TV

> **Play your music and videos offline. Watch live TV online.**

## Package & Build Info
- **Application ID**: `com.aistudio.playall.tvmedia`
- **Min SDK / Target SDK**: API 24 / API 36
- **Playback Stack**: Jetpack Media3 (`1.6.1`) ExoPlayer + HLS + MPEG-DASH + `MediaSessionService` + Picture-in-Picture + Brightness/Volume gestures + Screen Lock
- **Local Persistence**: Room (`2.7.0`, schema v2 with non-destructive `MIGRATION_1_2`) + DataStore Preferences (`1.1.7`)
- **Live TV & Sports Directories**: Public `https://iptv-org.github.io/iptv/index.m3u` and `https://iptv-org.github.io/iptv/categories/sports.m3u` (fetched dynamically, cached in Room, never frozen into APK)
- **Football Live Hub**: Separated `FootballFixtureProvider` (live scores, fixtures in local timezone, league standings) and `SportsBroadcastProvider` (authorized HLS, MPEG-DASH, iptv-org sports, official YouTube, licensed partner, and external broadcaster links; fixtures never generate a Watch Live button without a verified broadcast).

## Supabase Backend & Remote Config
- Migrations in `supabase/migrations/` provision `sports_channels`, `competitions`, `teams`, `matches`, `match_streams`, `stream_providers`, `channel_health`, `match_notifications`, `league_standings`, and `match_highlights` with strict Row-Level Security (public read-only on active/verified rows, admin-only mutations via `admin_users` / `service_role`).
- Edge Functions in `supabase/functions/` (`admin-channel-sync`, `match-reminder-dispatch`) keep privileged secrets server-side and enable remote channel updates without an APK update.
- Optionally set `SUPABASE_URL` and `SUPABASE_ANON_KEY` in the AI Studio **Secrets** panel if connecting your deployed Supabase project (never place `SUPABASE_SERVICE_ROLE_KEY` in client configuration).

## Windows PowerShell Build & Install Commands
```powershell
# Run unit & Robolectric tests
.\gradlew.bat :app:testDebugUnitTest

# Build standalone debug APK (outputs to app\build\outputs\apk\debug\app-debug.apk)
.\gradlew.bat :app:assembleDebug

# Install or update on an attached Android phone via ADB while preserving app data
adb install -r .\app\build\outputs\apk\debug\app-debug.apk

# Build release APK (set KEYSTORE_PATH, STORE_PASSWORD, KEY_PASSWORD in environment)
.\gradlew.bat :app:assembleRelease
```

## Privacy & Third-Party Disclosures
- Built-in station listings come from `https://iptv-org.github.io/iptv/index.m3u` and `https://iptv-org.github.io/iptv/categories/sports.m3u` (`https://github.com/iptv-org/iptv`).
- When you play a Live TV or Football broadcast or load badges/logos, third-party stream hosts and logo CDNs receive direct network requests from your device.
- Country of origin metadata does not establish viewing rights or stream availability.
- Local audio, video, and `.lrc` lyrics files stay on your device.
