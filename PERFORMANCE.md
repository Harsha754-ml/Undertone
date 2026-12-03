# Performance

V2 and V3 keep audio streaming and file operations off the UI thread. V3 reads downloads in reusable 64 KiB blocks, limits active jobs to two, and throttles progress reports to at most two regular updates per second. Transfers use range continuation where supported and leave successful audio in its original format. Resume metadata remains small and uses private cache storage.

The previous Android 16 debug-emulator comparison measured 5.75 s for V1 and 5.82 s for V2 in a three-launch sample. No comparable controlled V3 startup or low-end physical-device benchmark has been run. [Previous measurements](TESTING.md)

The performance release gate should cover release-build cold and warm startup, scroll jank with a large library, concurrent download CPU and battery use, and memory use while displaying artwork.
