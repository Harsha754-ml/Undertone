# Playback and Recent Apps

Settings → Playback → **Stop playback when app is closed** defaults to on. It applies when Android removes Undertone's task from Recent Apps, including Clear all when Android delivers the task-removal callback. Turning it off keeps Media3’s normal background playback behavior.

Home, leaving the foreground, locking the phone, and Activity recreation do not invoke this stop policy. With the setting enabled, the media service saves the queue, current track and position, shuffle and repeat before stopping and releasing ExoPlayer and its MediaSession. Android removes the playback notification. The service is non-sticky and a new session restores saved playback paused. Saving also respects the separate Remember playback queue setting. An Android force-stop ends playback immediately and leaves the latest saved checkpoint available on the next launch.

WorkManager downloads run independently of the playback service. File imports use an application-scoped queue while the app process and file access remain available. Dismissing playback does not explicitly cancel other jobs. Android can limit background execution, and an OS force-stop applies to the entire package.

Different launchers and manufacturers may deliver lifecycle events differently. See the [test report](HOTFIX_TEST_REPORT.md) for the verified behavior. [Media3 task removal](https://developer.android.com/media/media3/session/background-playback#on-task-removed)
