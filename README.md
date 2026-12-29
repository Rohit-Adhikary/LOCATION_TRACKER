# PathTrace — Free Personal Location & Displacement Tracker (Android)

A **$0, zero-credit-card, offline-first** Android location tracker built with **Kotlin**, **Jetpack Compose**, **Room (SQLite)**, **MapLibre Native**, and **OpenFreeMap**.

## Features
- **Live & Background Tracking** using a proper Android `ForegroundService` (`foregroundServiceType="location"`) with persistent notification and quick Stop button.
- **Smart Location Engine**: Uses **Google Play Services (`FusedLocationProviderClient`)** when available and automatically falls back to Android's built-in **`LocationManager`** (GPS + Network) on de-Googled phones (or when forced in Settings).
- **Displacement & GPS Jitter Filter**: Drops noisy fixes (`accuracy > threshold`), stationary jitter (`displacement < threshold`), stale timestamps, and impossible teleport spikes.
- **Offline-First Database (Room / SQLite)**: Stores every accepted position with UTC timestamp (`timestampUtcMs`), monotonic clock (`elapsedRealtimeNanos`), lat/lng, altitude, accuracy, speed, bearing, displacement from previous fix, provider, and `isSynced` flag (ready for future Cloudflare D1 / Neon / Supabase sync).
- **100% Free Maps**: **MapLibre Native (OpenGL)** + **OpenFreeMap** (`https://tiles.openfreemap.org/styles/liberty`) — no API key, no account, no credit card.
- **History, Timeline & Export**: View past trips on the map, inspect every timestamped coordinate, rename/delete trips, and export routes as **GPX**, **GeoJSON**, or **CSV** (viewable for free on [geojson.io](https://geojson.io), QGIS, or Google Earth Web).
- **Battery & Permission Diagnostics**: Built-in presets (High Accuracy, Balanced, Battery Saver, Custom) plus one-tap shortcuts for Background Location and Battery Optimization settings.
- **One-Click In-App Self-Update**: Every push to `main` triggers GitHub Actions (`.github/workflows/release.yml`) to run unit tests, build signed APKs (`arm64-v8a`, `armeabi-v7a`, `universal`) with an incrementing `versionCode`, and publish a GitHub Release. Inside PathTrace, tap **Update** on the banner or **Settings → App Updates → Check for Update**.

## Auto-Update Setup (GitHub Releases)
- Release signing uses the GitHub Actions secrets `ANDROID_KEYSTORE_BASE64`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, and `ANDROID_KEY_PASSWORD` (matching `~/.pathtrace/signing.properties` locally so updates always install in-place without losing saved routes).
- If the repository is **Public**, updates work with zero setup/tokens.
- If the repository stays **Private**, enter a fine-grained read-only GitHub token (`Contents: Read-only` for this repo) under **Settings → App Updates → Private Repo**.

## Build & Install (Free, no Play Store needed)
```bash
export JAVA_HOME="$HOME/.sdkman/candidates/java/17.0.21.1+2-tem"
export ANDROID_HOME="$HOME/Android/Sdk"
./gradlew testDebugUnitTest assembleDebug
```
The APK will be generated at:
`app/build/outputs/apk/debug/app-debug.apk`

Install on your connected Android phone (with USB Debugging enabled):
```bash
"$ANDROID_HOME/platform-tools/adb" install -r app/build/outputs/apk/debug/app-debug.apk
```
Or copy `app-debug.apk` to your phone and open it to install directly.
