# PlayAll • Status & Verification Log

## Architecture Implemented
- **Platform & Runtime**: Native Android Kotlin + Jetpack Compose + Material 3 (`compileSdk 36`, `minSdk 24`, `targetSdk 36`), Application ID `com.aistudio.playall.tvmedia`.
- **Playback Engine**: Single-owner `PlaybackService` (`androidx.media3.session.MediaSessionService`) + `ExoPlayer` (`DefaultTrackSelector`, HLS `MimeTypes.APPLICATION_M3U8` & MPEG-DASH `MimeTypes.APPLICATION_MPD` adaptive streaming, audio focus, noisy headphone disconnect handling, media notification) driven by `PlayAllPlaybackController` with monotonic `requestId` cancellation, `ConnectivityManager.NetworkCallback` automatic interruption recovery, alternative source switching, Data-Saver cap, LIVE edge return, Screen Lock, and Brightness/Volume gestures.
- **IPTV & Football Directory**: Room database v2 (`PlayAllDatabase` with non-destructive `MIGRATION_1_2`) + `M3uParser` + `IptvDirectoryRepository` (`https://iptv-org.github.io/iptv/index.m3u`) + `IptvOrgSportsPlaylistClient` (`https://iptv-org.github.io/iptv/categories/sports.m3u`).
- **Phase 11 Football Hub & Broadcast Separation**:
  - `FootballFixtureProvider` (`OpenPublicFootballFixtureProvider`) strictly separated from `SportsBroadcastProvider` (`SupabaseFootballBackendProvider`).
  - `MatchWithBroadcasts.verifiedStreams` ensures fixtures never render a **Watch Live** button unless an authorized, verified broadcast URL exists.
  - Supports Live matches, Today's fixtures, Upcoming schedule (in user's local timezone), Competition filters, Favorite Teams, League Standings, Official Highlights, Sports TV (`sports.m3u` + `channel_health`), and local `AlarmManager` + `NotificationChannel` Match Reminders.
- **Supabase Backend & Edge Functions**:
  - SQL migrations (`supabase/migrations/202612120001_football_and_sports_schema.sql`, `202612120002_rls_and_admin_policies.sql`) covering `sports_channels`, `competitions`, `teams`, `matches`, `match_streams`, `stream_providers`, `channel_health`, `match_notifications`, `league_standings`, `match_highlights`, and `admin_users` with strict Row-Level Security.
  - Edge Functions (`supabase/functions/admin-channel-sync/index.ts`, `match-reminder-dispatch/index.ts`) keeping privileged credentials strictly server-side while allowing remote channel/stream updates without an APK update.
- **Offline Music & Videos**: Automatic MediaStore audio/video indexing + persistent SAF `OpenDocumentTree` bulk folder syncing + Android Photo Picker (`PickVisualMedia.VideoOnly`) + LRC lyrics parser + thumbnails + Private Video Vault PIN; completely resilient to remote/streaming provider failures.

## Decisions & Notes
- Implemented natively in Kotlin + Jetpack Compose + Media3 inside this Android Studio Gradle project (preserving all Gradle/signing/AI Studio configurations).
- Zero broad storage permissions (`READ_MEDIA_VIDEO` / `READ_MEDIA_IMAGES` / `SCHEDULE_EXACT_ALARM` omitted per Google Play policy).
- Fixed Football tab Compose `Column` non-local `return`, isolated `sports_m3u` / `supabase_sports` namespaces from `builtin` `index.m3u` refreshes, parallelized ESPN fixture & directory syncs with UTC date windows, and replaced `'X'` in `parseIso8601Utc` for full Android API 24+ compatibility.
- Supabase read-only client coordinates (`SUPABASE_URL`, `SUPABASE_ANON_KEY`) are optional BuildConfig parameters configured via AI Studio Secrets; `SUPABASE_SERVICE_ROLE_KEY` never enters the Android app.

## Verification & APK Output
- **Compilation**: `compile_applet` and `./gradlew :app:assembleDebug` succeeded.
- **Unit & Robolectric Tests**: `./gradlew :app:testDebugUnitTest` passed (`PlayAllParsersTest`, `ExampleRobolectricTest`, `FootballProvidersTest` covering scoreboard/standings JSON parsing, ISO-8601 UTC normalization, `sports_m3u` namespace isolation across `builtin` refreshes, empty remote match preservation, media folder parsing, and strict `verifiedStreams` gating).
- **Standalone Debug APK**: `app/build/outputs/apk/debug/app-debug.apk`
- **APK SHA-256**: `45cb92c79a08bca4600643ac4dbc3b672cd0ce993dada753db71f69b2f052b6f`
- **Pending Physical Phone Checks**: No Android device or ADB emulator is attached in this cloud container; physical-device HLS/MPEG-DASH football playback, brightness/volume gestures, screen lock, landscape rotation, PiP, Bluetooth AVRCP transport controls, and live stream interruption recovery require verification on a physical Android phone.
