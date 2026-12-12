# PlayAll Design System & Visual Reference Mapping

## Brand & Color Tokens
- **Play Accent (`PlayAllLime`)**: `#BDFF5F` paired with near-black `#071105` (`PlayAllOnLime`) for primary play pills, progress tracks, and active live cues.
- **Selection / Navigation Accent (`PlayAllBlue`)**: `#0067FF` paired with `#FFFFFF` (`PlayAllOnBlue`) for active navigation, filter chips, and selection highlights.
- **Typography**:
  - Display / Headings: `Space Grotesk` (`R.font.space_grotesk`)
  - Body / UI Controls: `Plus Jakarta Sans` (`R.font.plus_jakarta_sans`)
  - Timecodes / Technical Metadata: `JetBrains Mono` (`R.font.jetbrains_mono`)
- **Spacing & Ergonomics**: 8 dp rhythm, 16–20 dp screen gutters, 48 dp minimum touch targets, edge-to-edge system bar insets, adaptive `NavigationBar` (<600 dp) / `NavigationRail` (>=600 dp).

## Reference-to-Component Mapping
1. **Explore Vertical Arc (`ExploreArcView.kt`)**:
   - Circular album artwork along a vertical curved arc; centered track straightens into a highlighted card with a `#BDFF5F` Play pill.
   - Snap scrolling via `rememberSnapFlingBehavior`.
   - Tapping/snapping previews track details without interrupting active playback; includes an accessible normal list toggle for large fonts (`fontScale >= 1.35`) and reduced motion.
2. **Vinyl Turntable (`NowPlayingSheet.kt` → `VinylNowPlayingContent`)**:
   - `Canvas`-drawn concentric black vinyl grooves and specular sheen with circular center artwork.
   - Smooth rotation driven by `withFrameNanos` while playing; freezes at exact angle on pause and halts frame work when lifecycle-backgrounded.
   - Animated tonearm swings onto the disc on play and lifts on pause.
3. **Immersive Player (`NowPlayingSheet.kt` → `ImmersiveNowPlayingContent`)**:
   - Full-bleed upper artwork fading smoothly into a tinted lower control deck.
   - Curved arc scrubber (`Canvas` tap/drag) with an accessible linear slider toggle, elapsed/remaining `JetBrains Mono` timestamps, central `#BDFF5F` play/pause, previous/next, favorite, shuffle, and repeat.
4. **Synced Lyrics (`NowPlayingSheet.kt` → `LyricsNowPlayingContent`)**:
   - Compact artwork, title, artist, LRC import action, and pause pill above a rounded lyric panel.
   - Emphasizes active line, dims surrounding lines, supports manual scroll with floating **Return to current line** pill, binary-searches timestamps on seek, and supports tap-to-seek.

## Five Instant Themes (`ui/theme/Theme.kt`)
1. **Electric Night (default)**: Deep navy `#060E1F`, `#0D1930` cards, `#0067FF` selection, `#BDFF5F` playback.
2. **Liquid Glass**: Frosted translucent panels with `1.dp` specular border highlights; automatically uses opaque tinted surfaces when Reduced Transparency is enabled.
3. **OLED Black**: Pure `#000000` canvas with subtle `#23262E` hairline separators.
4. **Daylight**: Cool `#F3F6FB` canvas, crisp `#FFFFFF` cards, dark `#0C1524` ink, blue & lime accents.
5. **Album Glow**: Dynamically extracts muted dominant/accent hues from active local artwork (`extractAlbumGlowColors`), falling back to Electric Night when no artwork is active.
