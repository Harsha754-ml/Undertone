# Rune preview dependencies

The development preview uses the official [Rune repository](https://github.com/anomalyco/rune) at submodule commit `1063cb9b76606425641dd7bc19b3b65215a86c08`. Its root license is MIT. The complete third-party notice review for any shipped native build remains outstanding.

Rust 1.99.1 and the Android `x86_64-linux-android` and `aarch64-linux-android` targets are specified in `rune-preview/rust-toolchain.toml`. Android NDK 28.2.13676358 is selected by the opt-in Gradle task. `rune-preview/Cargo.lock` locks the preview dependency graph. The preview applies the same nine workspace-level crates.io patches as the pinned Rune revision, using its vendored source. It currently uses Rune's default feature set while Android feasibility is assessed. Feature reduction and ABI coverage remain release work.

Initialize the pinned source with `git submodule update --init --recursive`. With `ANDROID_HOME` pointing to an Android SDK containing NDK 28.2.13676358, run `gradlew -PrunePreview=true -PruneAbi=x86_64 :app:assembleDebug`. Select `arm64-v8a` for the phone ABI. This creates a debug-only, explicitly launched Rune activity. It is an integration experiment and is not the Undertone interface.
