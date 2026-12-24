# Releasing and updating Undertone

The GitHub workflows build the LastWave-based project in `undertone-native/`, package ID `dev.undertone.player`. It includes the LastWave source, assets, license and third-party notices. This is a separate Android application from the earlier `dev.undertone` prototype; it cannot install over that package or automatically migrate its data.

## Release signing

In GitHub repository settings, add these Actions secrets:

- `UNDERTONE_KEYSTORE_BASE64`: base64-encoded release keystore.
- `UNDERTONE_STORE_PASSWORD`: keystore password.
- `UNDERTONE_KEY_ALIAS`: signing key alias.
- `UNDERTONE_KEY_PASSWORD`: signing key password.

Use the **same private signing key** for every release of `dev.undertone.player`. The workflow verifies that its certificate SHA-256 is `21a86a6722e0bf9aa42a48cae6382b4b321bd16aa223af9a968e1a7fb507f433`. If the existing key does not match, find the correct key before publishing an update. A new key will not update installations signed with the old key. Keep the key and passwords backed up privately; do not commit them.

Each push to `main` runs the release workflow. You can also run **Actions → Release → Run workflow**. Each run generates a version name `1.0.<run number>` and a version code `1000000 + <run number>`, builds a signed APK, verifies its package and certificate, and publishes it with an SHA-256 checksum and `update.json`. The workflow checks the previous release metadata for a downgrade when available. A failed build publishes nothing. Pull requests build a debug APK through Android CI.

GitHub Actions must be enabled and granted permission to create releases. The checkout and workflow changes must be committed and pushed before GitHub can run them. Do not publish an unverified APK merely to bypass a failing build.

## Installing updates

A manual check starts the update when a newer release is found. The app checks the latest GitHub Release, chooses an APK and verifies the GitHub asset SHA-256 and package ID before passing it to Android's installer. Android also checks the signing certificate. Android may require the user to allow Undertone to install unknown apps and confirm the installation. If the in-app download or installation fails, the app opens the GitHub release page; it also has a GitHub button in the update dialog.

A debug build is usually signed by a different key from the release APK. It cannot be updated by that release unless their signing certificates match. Keep a copy of any data before uninstalling an incompatible app.

## Local build

Install JDK 21, Android SDK Platform 37, Build Tools 37.0.0, NDK 28.2.13676358 and CMake 3.22.1. Configure `undertone-native/local.properties` with your SDK location, then run:

```powershell
cd undertone-native
.\gradlew.bat :app:assembleDebug -PtargetAbis=arm64-v8a
```

The LastWave-based code is GPL-3.0; preserve its license, attribution, third-party notices and corresponding source when distributing the app. See `undertone-native/LICENSE` and `undertone-native/docs/credits.md`.
