<p align="center">
  <img src="assets/undertone_logo.png" width="96" height="96" alt="Undertone" />
</p>

<h1 align="center">Undertone</h1>

<p align="center">
  A native Android music player featuring YouTube Music streaming, Material 3 Expressive &amp; Liquid Glass UI, parametric EQ with AutoEQ, time-synced lyrics, offline downloads, and bit-perfect USB DAC output.
</p>

## Package & Releases

- **Package ID:** `dev.undertone.player`
- **Repository:** [github.com/Harsha754-ml/Undertone](https://github.com/Harsha754-ml/Undertone)
- **Desktop App:** Coming Soon

### Automatic GitHub Releases

Pushing a version bump (`versionName` in `app/build.gradle.kts`) to `main` automatically runs [`.github/workflows/release.yml`](.github/workflows/release.yml):

1. Computes a strictly monotonic `versionCode` (`10000 + GITHUB_RUN_NUMBER`).
2. Signs `:app:assembleRelease` using the repository secrets (`UNDERTONE_KEYSTORE_BASE64`, `UNDERTONE_STORE_PASSWORD`, `UNDERTONE_KEY_ALIAS`, `UNDERTONE_KEY_PASSWORD`).
3. Verifies package name `dev.undertone.player` and signing certificate SHA-256.
4. Publishes `Undertone-v<version>.apk`, `.sha256`, and `update.json` to GitHub Releases.

The in-app updater checks `https://api.github.com/repos/Harsha754-ml/Undertone/releases/latest`, verifies SHA-256 digests and package ID, and installs updates in place.

## Local Development Builds

Requires Android SDK Platform `37.0`, Build Tools `37.0.0`, CMake `3.22.1`, NDK `28.2.13676358`, and JDK 21/25.

Create `local.properties` (never committed):

```properties
sdk.dir=C\:\\path\\to\\Android\\Sdk
```

### Fast Single-ABI Builds (Recommended for Dev)

Compiling all 4 ABIs rebuilds `lastwave_audio`, `libsoxr`, and `decent_usb_audio` four times. Use `-PtargetAbis` for ~4× faster local builds:

```powershell
# Emulator (x86_64)
.\gradlew.bat :app:assembleDebug -PtargetAbis=x86_64

# Real phone (arm64-v8a)
.\gradlew.bat :app:assembleDebug -PtargetAbis=arm64-v8a
```

Sentry is disabled by default (`BuildConfig.SENTRY_DSN = ""`) and bytecode instrumentation is skipped unless `SENTRY_DSN` is explicitly set.

## Attribution & License

Undertone is a modified fork of [Clash-Projects/LastWave-Native](https://github.com/Clash-Projects/LastWave-Native), distributed under the **GNU General Public License v3.0 (GPL-3.0)**. See [`LICENSE`](LICENSE) and [`docs/credits.md`](docs/credits.md) for full license terms and third-party notices (including GPLv3 `media3-ffmpeg-decoder`, LGPL `libsoxr`, and `decent-usb-audio-driver`).
