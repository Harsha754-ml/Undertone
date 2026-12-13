# Third-party components

The project uses AndroidX, Media3, Compose, Room, WorkManager, Kotlin coroutines, OkHttp and Coil. See their upstream Apache 2.0 notices and the pinned versions in [the app build file](app/build.gradle.kts). JUnit 4 and the standalone JSON library are JVM test dependencies. [Existing dependency notes](DEPENDENCIES.md)

The Android HTTPS implementation comes from the device platform. The app embeds the pinned pure-Python yt-dlp 2026.10.26 package (Unlicense) and yt-dlp-ejs 0.9.0 (Unlicense, MIT and ISC components), plus Chaquopy 17.2.0 (MIT). Refer to the upstream [yt-dlp license](https://github.com/yt-dlp/yt-dlp/blob/master/LICENSE), [EJS license](https://github.com/yt-dlp/ejs/blob/main/LICENSE), and [Chaquopy license](https://chaquo.com/chaquopy/license/). It does not bundle youtubedl-android, Seal, FFmpeg or aria2. Cobalt support uses its documented HTTPS API contract and does not copy Cobalt code; it remains disabled until the user configures an authorized instance. See [the engine evaluation](DOWNLOAD_ENGINE.md).

Undertone's project license remains a maintainer decision. Third-party licenses apply independently to their components.
