<!-- workflow-sync: v1-4role-10refs -->
# Koma — Offline Manga & Manhwa Reader (`AGENTS.md`)

## Project Basics
- **Project Name:** Koma — Offline Manga & Manhwa Reader
- **Platform:** Native Android (Kotlin + Jetpack Compose, Material 3)
- **Main Files:**
  - `app/src/main/AndroidManifest.xml` (offline-first; `INTERNET` permission strictly for optional cover thumbnail search)
  - `app/src/main/java/com/koma/reader/engine/` (`NaturalSort.kt`, `ImageEntryFilter.kt`, `SeekableCbzReader.kt`, `CoverCache.kt`, `OnlineCoverFetcher.kt`, `LibraryScanner.kt`, `KomaPreferences.kt`, `PageBitmapCache.kt`)
  - `app/src/main/java/com/koma/reader/model/Models.kt`
  - `app/src/main/java/com/koma/reader/viewmodel/KomaViewModel.kt`
  - `app/src/main/java/com/koma/reader/ui/` (`theme/Theme.kt`, `KomaApp.kt`, `screens/LibraryScreen.kt`, `screens/UpdatesScreen.kt`, `screens/SeriesDetailScreen.kt`, `screens/ReaderScreen.kt`)
  - `app/src/test/java/com/koma/reader/KomaGoldenTest.kt`
- **Build & Test Commands:**
  - Unit tests: `./gradlew testDebugUnitTest`
  - Debug APK build: `./gradlew assembleDebug`
  - Verification suite: `scripts/verify_all.sh`

## Protected Rules
1. **Offline-First & Zero Bloat:** `INTERNET` permission is strictly limited to optional cover thumbnail search via stdlib `HttpURLConnection` (`Auto-Fetch Covers` toggleable in overflow menu). Zero third-party networking/telemetry SDKs, no online catalogs, no extensions, no telemetry, no background chapter downloaders.
2. **Strictly 2 Bottom Navigation Tabs:** `Library` and `Updates` only. Never add `History`, `Browse`, or `More`.
3. **Exact Color Palette (`Theme.kt`):**
   - App Background: `#14151E`
   - Bottom Nav Bar: `#1C1D28` (~`68.dp`)
   - Active Tab Pill: `#353252`
   - Accent & Unread Badge: `#C4B5FD`
   - Cover Cards: `#222433`
   - Reader Canvas: `#000000`
4. **Memory-Safe CBZ/ZIP Engine:** Parse Central Directory on demand; never decompress whole archives or the whole library into RAM. Filter `.jpg`/`.jpeg`/`.webp`/`.png`/`.avif`/`.gif`, ignore `__MACOSX/`, dotfiles, and non-image metadata, and use natural numeric sorting.
5. **Default Reading Mode:** Vertical (0px Gap) seamless panel stitching, with Paged (RTL) and Paged (LTR) options.
6. **Workflow Roles:** Worker (Builder), Checker (Read-Only Reviewer), Reference Verifier (Read-Only Verification against `scripts/verify_all.sh` and 10 golden test cases).
