# Development notes

See the [disclaimer](../DISCLAIMER.md).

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
