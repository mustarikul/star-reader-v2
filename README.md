# Star Reader

An unofficial, personal Android reader for The Daily Star (thedailystar.net), built with
Jetpack Compose and Material 3 Expressive, plus two home-screen widgets.

**Features**
- Two sites in one app: **The Daily Star** and **The Business Standard (TBS)**, with an All feed that interleaves both
- Every menu heading and sub-topic from each site (e.g. Business → Economy, Agriculture; Economy → Banking, Stocks), with older stories loading as you scroll or tap Show more
- English only: no Bangla edition, videos or podcasts
- Clean in-app reader with adjustable text size, share, and "Read on The Daily Star"
- Cached, so it opens instantly and works offline with the last loaded stories
- Widgets: **Top stories** (resizable scrolling list) and **Top story** (one big headline).
  Both refresh every ~30 minutes and have a refresh button. Tapping a headline opens it in the app.
- Dynamic color on Android 12+, crimson fallback theme otherwise

## First-time setup in Termux

```bash
pkg update && pkg install git openjdk-17 gh
gh auth login
```

### 1. Create a signing key (once, keep it forever)
Updates only install over each other if every build is signed with the same key.

```bash
keytool -genkeypair -v -keystore release.jks -alias starreader \
  -keyalg RSA -keysize 2048 -validity 10000
```
Back up `release.jks` somewhere safe. It is git-ignored, never commit it.

### 2. Create the GitHub repo and store the key as secrets
```bash
cd StarReader
git init -b main && git add . && git commit -m "Initial commit"
gh repo create star-reader --private --source=. --remote=origin   # first push comes next

gh secret set KEYSTORE_BASE64   < <(base64 -w0 release.jks)
gh secret set KEYSTORE_PASSWORD --body 'your-store-password'
gh secret set KEY_ALIAS         --body 'starreader'
gh secret set KEY_PASSWORD      --body 'your-key-password'
git push -u origin main
```

### 3. Every release after that
```bash
git add . && git commit -m "Change something" && git push
```
The workflow builds a signed release APK and publishes it as a GitHub Release
(`v<run number>`). Download the APK from the Releases page and install it.

Without the secrets the workflow still builds, but signs with the debug key.

## How news is loaded
The Daily Star offers no public RSS feed, so the app reads the public web pages and finds
article links by their numeric id suffix. If the site is redesigned, the parsing in
`data/DailyStarSource.kt` is the only place that needs updating.

Content belongs to The Daily Star. Keep this app for personal use and always link back to the
source, which the reader does.
