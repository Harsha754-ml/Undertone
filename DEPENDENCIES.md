# Dependencies and provider evaluation

## Android stack

Pinned versions are recorded in [the root build file](build.gradle.kts) and [app build file](app/build.gradle.kts). AGP 8.13.2, Gradle 8.14.3, Kotlin 2.3.20 and SDK 36 form the tested toolchain for the existing Android SDK. Jetpack Compose, Material 3, Media3, Room, WorkManager, AndroidX Activity and Lifecycle use Apache 2.0. Networking uses OkHttp and artwork uses Coil, both Apache 2.0. JUnit 4 uses EPL 1.0. The JVM-only JSON library uses the JSON License. The app contains no third-party UI artwork.

Newer Android library releases have different SDK and Gradle requirements. Evaluate updates as a group and rerun build, lint and device checks. [AGP 8.13 compatibility](https://developer.android.com/build/releases/agp-8-13-0-release-notes) · [Jetpack release notes](https://developer.android.com/jetpack/androidx/versions) · [Media3 background playback](https://developer.android.com/media/media3/session/background-playback)

## Recognition providers

Recognition is paused in V2. This evaluation describes the V1 implementation and its options for future reactivation. V2 has no microphone permission or recognition configuration.

| Provider | Integration and privacy | Catalog and cost |
| --- | --- | --- |
| AudD | HTTPS file recognition accepts a short sample. A personal API token can be kept in the Android Keystore-protected preferences. | Broad hosted catalog, eligibility-based trial, then metered plans. Regional accuracy and latency remain to be measured. |
| ShazamKit | Android AAR plus Apple-signed developer tokens. Can submit signatures to the Shazam catalog. | Strong candidate for a later comparison. Requires Apple developer setup. Coverage of the target Indian recordings still needs a test sample. |
| ACRCloud | Android SDK and hosted recognition. Project credentials and integration add setup and may warrant a token gateway in a distributed build. | Advertises a 14-day trial. Confirm final usage pricing and regional accuracy with a test set. |
| AcoustID and Chromaprint | Open-source matching geared to near-identical audio. The web service accepts fingerprints. Useful for file metadata enrichment. | A community catalog with free noncommercial API access under its published terms. Poor fit for the noisy, short microphone-first flow. |
| Dejavu | MIT-licensed Python fingerprint matching against a collection you populate. It can match microphone recordings with a suitable reference database. | Requires sourcing and maintaining reference audio and running the matching infrastructure. |

AudD was selected for the first personal build because it works with a simple HTTPS request and requires minimal infrastructure. Track-level Indian regional coverage is unverified for every candidate. Future evaluation should use a consented sample of Telugu, Tamil, Kannada, Hindi and Malayalam recordings played at different volumes and in different noise conditions. Measure top result accuracy, no-match rate, false positives and capture-to-result latency.

[AudD docs](https://docs.audd.io/) · [AudD pricing](https://audd.io/pricing/index.html) · [ShazamKit Android](https://developer.apple.com/shazamkit/android/) · [ACRCloud Android SDK](https://github.com/acrcloud/ACRCloudUniversalSDK) · [ACRCloud pricing](https://www.acrcloud.com/pricing) · [AcoustID](https://acoustid.org/) · [Dejavu license](https://github.com/worldveil/dejavu/blob/master/LICENSE.md)

## Search and acquisition

MusicBrainz supplies recording and work metadata. Jamendo exposes a per-track artist download permission and format selection. OpenSubsonic offers a download endpoint for personal libraries, including servers such as GPLv3-licensed Navidrome. Undertone uses these HTTP APIs without bundling server code. Direct HTTPS links cover files and authorized servers outside a searchable catalog. A catalog listing or preview carries no download permission on its own.

[MusicBrainz API](https://musicbrainz.org/doc/MusicBrainz_API) · [MusicBrainz work relationships](https://musicbrainz.org/relationships/work-work) · [Jamendo tracks](https://developer.jamendo.com/v3.0/tracks) · [Jamendo API terms](https://developer.jamendo.com/v3.0/terms) · [OpenSubsonic download](https://opensubsonic.github.io/docs/endpoints/download/) · [Navidrome](https://www.navidrome.org/)
