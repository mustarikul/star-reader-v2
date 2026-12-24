# Star Reader

Star Reader is an unofficial, personal Android news reader for The Daily Star and The Business Standard (TBS), built with Jetpack Compose and Material 3 Expressive. It brings both English publications into one unified reading experience with dynamic per-article color extraction, spring-based motion and tactile haptics, offline bookmarks, on-device text-to-speech narration, fast Gemini AI summaries, home-screen widgets, and signed in-app updates via GitHub Releases.

## Screenshots

### Feed (Light and Dark)

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/feed-light.png" alt="Star Reader feed in light mode" width="300" /> | <img src="docs/screenshots/feed-dark.png" alt="Star Reader feed in dark mode" width="300" /> |

Unified feed with segmented `All`, `Daily Star`, and `TBS` filters, hero story presentation, high-touch-target bookmark controls, and a floating navigation dock.

### Discover (Light and Dark)

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/discover-light.png" alt="Star Reader discover screen in light mode" width="300" /> | <img src="docs/screenshots/discover-dark.png" alt="Star Reader discover screen in dark mode" width="300" /> |

Dedicated publication switcher and structured desk directory for jumping directly into sections and sub-topics across both sites without crowding the main feed.

### Reader: Adaptive Color and Hero Header (Light and Dark)

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/reader-hero-light.png" alt="Star Reader article view in light mode" width="300" /> | <img src="docs/screenshots/reader-hero-dark.png" alt="Star Reader article view in dark mode" width="300" /> |

Each article dynamically adapts the reader palette from its hero thumbnail, pairing editorial serif typography, a drop cap opening, a `Key points` summary action, and a compact floating capsule with `A-` / `A+` text controls and `Listen`.

### Reader: Scrolled View (Light and Dark)

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/reader-scrolled-light.png" alt="Star Reader scrolled article view in light mode" width="300" /> | <img src="docs/screenshots/reader-scrolled-dark.png" alt="Star Reader scrolled article view in dark mode" width="300" /> |

When scrolling through a story, the top chrome collapses smoothly into a tonal bar with a wavy reading progress indicator, share button, and morphed bookmark toggle.

### Settings (Light and Dark)

| Light Mode | Dark Mode |
| :---: | :---: |
| <img src="docs/screenshots/settings-light.png" alt="Star Reader settings sheet in light mode" width="300" /> | <img src="docs/screenshots/settings-dark.png" alt="Star Reader settings sheet in dark mode" width="300" /> |

Centralized controls for System, Light, and Dark appearance modes, optional pure black OLED dark mode, adjustable reader text size with live preview, device-stored Gemini API key configuration, and GitHub Releases updates.

### Offline Bookmarks and In-App Updates

| Saved Offline (Light Mode) | In-App Update Download (Dark Mode) |
| :---: | :---: |
| <img src="docs/screenshots/saved-light.png" alt="Star Reader saved bookmarks in light mode" width="300" /> | <img src="docs/screenshots/updater-dark.png" alt="Star Reader downloading an update with wavy progress bar" width="300" /> |

Bookmarked stories remain available offline with quick removal, while the built-in updater checks GitHub Releases and displays wavy download progress directly inside Settings.

## Features

### Sources and Browsing
- **Unified dual-source feed**: Interleaves English articles from The Daily Star and The Business Standard under `All`, alongside focused `Daily Star` and `TBS` tabs.
- **Full section and sub-topic navigation**: Discover organizes every supported desk and nested topic cleanly (for example, News, Opinion, Business, and sub-desks) while keeping the main feed uncluttered.
- **Deduplication and English-only scope**: Filters out duplicate stories across sources and excludes non-English editions, videos, and podcasts.
- **Original source attribution**: Every article links directly back to its publisher page and supports native Android link sharing.

### Material 3 Expressive Design and Motion
- **Adaptive color system**: Follows Android 12+ dynamic wallpaper color with an editorial crimson fallback theme, optional pure black OLED dark mode, and per-article tonal palettes extracted smoothly from each opened story's thumbnail (`DynamicArticleTheme.kt`).
- **Editorial typography and shapes**: Uses high-contrast serif display and headline scales paired with tabular-numeral sans labels, generous outer rounding, connected grouped-card geometry, and a floating bottom navigation dock.
- **Spring motion and tactile haptics**: Distinguishes bouncy spatial springs from calm no-overshoot effects springs (`ExpressiveMotion.kt`), with API-aware haptics including a distinct double-latch confirmation when saving a bookmark and a softer release pulse when removing one.
- **Expressive indicators**: Includes wavy progress bars for reading progress and APK downloads, a morphing refresh indicator, and animated bookmark and play/pause transitions.

### Reading, AI Summaries, and Narration
- **Distraction-free reader**: Curved header overlapping parallax hero artwork, standfirst styling, drop cap opening paragraph, dynamic text scaling (`A-` / `A+`) without distracting percentage overlays in the reading capsule, and `keepScreenOn` while reading.
- **Fast Gemini AI summaries**: Powered by `gemini-helium` by default (automatically migrating legacy `gemini-3.5-flash` defaults). Uses concise system instructions, a 7,500-character input cap, `maxOutputTokens` of 260, `temperature` of 0.25, and zero thinking budget (`thinkingBudget: 0`) for fast mobile responses, with a one-shot fallback retry if a custom model rejects thinking configuration. The user's API key is stored locally on the device and transmitted only via the `x-goog-api-key` header.
- **On-device narration studio**: Built-in Android Text-to-Speech transforms the floating capsule into a compact playback studio with equalizer bars, paragraph tracking, read-along highlighting with auto-scroll, playback rate cycling, and voice switching.

### Offline Support and Home-Screen Widgets
- **Local caching**: Feed snapshots (`NewsCache`), parsed articles (`ArticleCache`), and bookmarks (`BookmarksStore`) let the app open immediately and keep saved stories readable offline.
- **Glance widgets**: Ships with two resizable Material 3 home-screen widgets: **Top stories** (scrollable headline list) and **Top story** (single featured headline). Both support manual refresh and periodic background updates via WorkManager (`RefreshWorker`, approximately every 30 minutes), opening tapped articles directly in the reader.

### In-App Updates
- **GitHub Releases self-updater**: `AppUpdater.kt` checks `api.github.com/repos/<repo>/releases/latest` against `BuildConfig.VERSION_CODE`.
- **Carrier rate-limit resilience**: When shared mobile IPs (such as LTE CGNAT) receive HTTP 403 or 429 from the unauthenticated GitHub API, the updater automatically falls back to GitHub's public web redirect (`/releases/latest` to `/releases/expanded_assets/<tag>`) to locate the release APK.
- **Strict transport checks**: Restricts requests and redirects to trusted HTTPS GitHub hosts, downloads to `cacheDir/updates/`, and launches Android's package installer through `FileProvider`.

## Project Structure

```text
.
├── .github/workflows/
│   └── release.yml                  # CI workflow: builds, signs, verifies, and publishes APKs
├── app/
│   ├── build.gradle.kts             # Android config (applicationId: app.starreader)
│   └── src/main/java/app/starreader/
│       ├── MainActivity.kt
│       ├── data/
│       │   ├── AppUpdater.kt        # GitHub Releases update checker & installer
│       │   ├── ArticleCache.kt      # Cached article bodies for offline reading
│       │   ├── BookmarksStore.kt    # Persistent saved articles
│       │   ├── DailyStarSource.kt   # The Daily Star parser
│       │   ├── Dedupe.kt            # Cross-source article deduplication
│       │   ├── Feed.kt              # Feed interleaving and pagination
│       │   ├── Gemini.kt            # Fast Gemini REST client (gemini-helium default)
│       │   ├── Html.kt              # HTML cleanup helpers
│       │   ├── Models.kt            # Core article and block models
│       │   ├── NewsCache.kt         # Feed snapshot cache
│       │   ├── NewsRepository.kt    # Repository coordination layer
│       │   ├── NewsSource.kt        # Source abstraction
│       │   └── TbsSource.kt         # The Business Standard parser
│       ├── ui/
│       │   ├── AppRoot.kt           # Top-level navigation and shell
│       │   ├── Components.kt        # Shared M3 Expressive controls and wavy bars
│       │   ├── DiscoverScreen.kt    # Source switcher and desk directory
│       │   ├── DynamicArticleTheme.kt # Thumbnail-derived reader palettes
│       │   ├── ExpressiveMotion.kt  # Spatial/effects springs and haptic palette
│       │   ├── FloatingNavDock.kt   # Floating pill navigation bar
│       │   ├── HomeScreen.kt        # Main feed screen
│       │   ├── Narrator.kt          # Android TTS narration controller
│       │   ├── NewsViewModel.kt     # UI state, preferences, updater, summaries
│       │   ├── ReaderScreen.kt      # Adaptive parallax reader and capsule controls
│       │   ├── SavedScreen.kt       # Offline bookmarks view
│       │   ├── SettingsSheet.kt     # Theme, scale, Gemini key, and updater sheet
│       │   ├── SummaryUi.kt         # Summary bottom sheet and API key dialog
│       │   ├── Theme.kt             # App theme, OLED black mode, typography, shapes
│       │   └── Util.kt              # Formatting and browser/share helpers
│       └── widget/
│           ├── HeadlinesWidget.kt   # Scrollable Top stories widget
│           ├── RefreshWorker.kt     # WorkManager periodic refresh
│           ├── TopStoryWidget.kt    # Featured Top story widget
│           └── WidgetRefresher.kt   # Manual/background refresh coordinator
├── docs/screenshots/                # Light and dark mode showcase captures
├── scripts/
│   └── release.sh                   # Helper script to push main and watch release CI
├── src/                             # Companion React/Vite web preview UI
├── server.ts                        # Express server with /api/feed, /api/summarize, /api/image-proxy
└── build.gradle.kts                 # Root Gradle build configuration
```

## Technical Stack

| Component | Details |
| :--- | :--- |
| Platform | Android (`minSdk 26`, `targetSdk 36`, `compileSdk 36`) |
| Language and Build | Kotlin, Java 17, Gradle 8.13 |
| UI Framework | Jetpack Compose (`compose-bom:2025.09.00`), Material 3, `graphics-shapes:1.0.1` |
| Lifecycle and Concurrency | AndroidX Lifecycle `2.9.0`, Kotlin Coroutines `1.9.0` |
| Parsing and Images | Jsoup `1.18.3`, Coil 3 (`coil-compose` and `coil-network-okhttp` `3.1.0`) |
| Widgets and Background Work | Jetpack Glance `1.1.1` (Material 3), WorkManager `2.10.0` |
| AI Summaries | Gemini `generateContent` REST API (`gemini-helium` default) |

## Signing and Automated Releases

In-place Android updates only succeed when every release APK is signed with the same keystore and carries a strictly increasing `versionCode`.

### Required Repository Secrets

Configure these four GitHub Actions repository secrets under **Settings > Secrets and variables > Actions**:

| Secret | Description |
| :--- | :--- |
| `KEYSTORE_BASE64` | Base64-encoded contents of your `release.jks` (`base64 -w0 release.jks`) |
| `KEYSTORE_PASSWORD` | Password for the keystore file |
| `KEY_ALIAS` | Alias name inside the keystore |
| `KEY_PASSWORD` | Password for the signing key alias |

The workflow (`.github/workflows/release.yml`) refuses to fall back to an ephemeral debug key: if any of the four secrets is missing, the build fails immediately to prevent signature conflicts on installed devices.

### Versioning and Release Flow

1. Pushing to `main` (or triggering `workflow_dispatch`) starts `.github/workflows/release.yml`.
2. The workflow computes `RELEASE_CODE=$(( github.run_number + 10 ))`, keeping version codes strictly above legacy builds, and sets `versionName` to `2.0.<RELEASE_CODE>`.
3. After running `gradle :app:assembleRelease`, it prints the APK certificate fingerprint with `apksigner` for verification.
4. It publishes `StarReader-v2.0.<RELEASE_CODE>.apk` and its `.sha256` checksum as the latest GitHub Release (`v2.0.<RELEASE_CODE>`).

### First-Time Keystore Setup (Termux)

If you are setting up a fresh repository from Termux:

```bash
pkg update && pkg install git openjdk-17 gh
gh auth login

# Generate one persistent signing key and keep a secure backup outside Git
keytool -genkeypair -v -keystore release.jks -alias starreader \
  -keyalg RSA -keysize 2048 -validity 10000

gh secret set KEYSTORE_BASE64   < <(base64 -w0 release.jks)
gh secret set KEYSTORE_PASSWORD --body 'your-store-password'
gh secret set KEY_ALIAS         --body 'starreader'
gh secret set KEY_PASSWORD      --body 'your-key-password'
```

Never commit `release.jks` or any `*.jks` / `*.keystore` file (both are git-ignored).

### Publishing Subsequent Releases

Push changes directly to `main`, or run the included helper script when `gh` is installed:

```bash
./scripts/release.sh "Short summary of changes"
```

## Companion Web Preview

The repository also includes a React + Vite + Express preview (`src/` and `server.ts`) for inspecting layout and reading flows in a browser. The server proxies article images and provides server-side `POST /api/summarize` handling with `GEMINI_API_KEY` and `gemini-helium`.

```bash
cp .env.example .env
# Set GEMINI_API_KEY in .env for server-side summaries
npm install
npm run dev
```

## How Content Is Loaded

Neither publication exposes a full public RSS feed for all desks, so Star Reader parses publicly accessible web pages with Jsoup in `data/DailyStarSource.kt` and `data/TbsSource.kt`. If either site changes its markup, updating the corresponding source parser isolates the fix from the rest of the app.

## Disclaimer

Star Reader is an unofficial personal project and is not affiliated with, endorsed by, or sponsored by The Daily Star or The Business Standard. All article text, headlines, and imagery belong to their respective publishers. The app is intended for personal reading and always links back to the original article.
