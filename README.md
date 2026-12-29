# Koma — Offline Manga & Manhwa Reader

A 100% offline, native Android manga and manhwa reader built with **Kotlin** and **Jetpack Compose**.

## Key Features
- **100% Offline:** Zero `INTERNET` permission, no online catalogs, no extensions, no telemetry, and no background downloaders.
- **Persistent Folder Access (SAF):** Select a local root folder once (`ACTION_OPEN_DOCUMENT_TREE` with persistable read permission). Each subfolder containing `.cbz`/`.zip` files becomes a Series (or the selected folder itself if it directly contains archives).
- **Memory-Safe CBZ/ZIP Engine:** Reads only the ZIP Central Directory on demand — never decompresses whole archives into RAM. Supports `STORED` and `DEFLATED` entries, filters `.jpg`/`.jpeg`/`.webp`/`.png`/`.avif`/`.gif`, ignores `__MACOSX/` and metadata files, and applies natural numeric sorting (handling split strips like `001__001.jpg`, `001__002.jpg`, `002.webp`).
- **Focused 2-Tab UI:** Strictly **Library** and **Updates** in the bottom navigation bar.
  - **Library:** 2-column 2:3 portrait cover grid with `#C4B5FD` unread badges, inline search, Filter (`All` / `Unread Only`) & Sort (`Recent` / `A–Z` / `Unread Count`), and overflow menu.
  - **Updates:** Offline feed grouped into **Today** and **Earlier** with one-tap Play directly into the Reader.
  - **Series Detail:** Blurred cover backdrop, **Resume / Start Reading** button targeting the lowest unread chapter, descending chapter list, and per-chapter / bulk Mark Read toggles.
  - **Full-Screen Reader:** Pure `#000000` canvas, **Vertical (0px Gap)** default seamless webtoon/manhwa mode, **Paged (RTL)**, **Paged (LTR)**, center-tap HUD, edge-tap page turns, page scrubber, Prev/Next chapter navigation, and automatic last-page + read-state tracking.

## Folder Structure
```
app/src/main/java/com/koma/reader/
├── MainActivity.kt
├── model/Models.kt
├── engine/
│   ├── NaturalSort.kt
│   ├── ImageEntryFilter.kt
│   ├── SeekableCbzReader.kt
│   ├── CoverCache.kt
│   ├── LibraryScanner.kt
│   ├── KomaPreferences.kt
│   └── PageBitmapCache.kt
├── viewmodel/KomaViewModel.kt
└── ui/
    ├── theme/Theme.kt
    ├── KomaApp.kt
    └── screens/
        ├── LibraryScreen.kt
        ├── UpdatesScreen.kt
        ├── SeriesDetailScreen.kt
        └── ReaderScreen.kt
```

## Build & Test
```bash
# Run unit tests (including 10 golden CBZ/sorting/grouping cases)
./gradlew testDebugUnitTest

# Run full verification script (tests + offline/palette/nav checks)
./scripts/verify_all.sh

# Build debug APK
./gradlew assembleDebug
```
