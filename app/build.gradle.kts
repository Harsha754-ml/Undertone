plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("androidx.room")
    id("com.chaquo.python")
}

android {
    namespace = "dev.undertone"
    compileSdk = 36
    defaultConfig {
        applicationId = "dev.undertone"
        minSdk = 26
        targetSdk = 36
        versionCode = providers.gradleProperty("releaseVersionCode").orNull?.toInt() ?: 4
        versionName = providers.gradleProperty("releaseVersionName").orNull ?: "0.3.1"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    signingConfigs {
        create("releaseKey") {
            storeFile = System.getenv("UNDERTONE_KEYSTORE")?.let(::file)
            storePassword = System.getenv("UNDERTONE_STORE_PASSWORD")
            keyAlias = System.getenv("UNDERTONE_KEY_ALIAS")
            keyPassword = System.getenv("UNDERTONE_KEY_PASSWORD")
        }
    }
    buildTypes { getByName("release") { if (System.getenv("UNDERTONE_KEYSTORE") != null) signingConfig = signingConfigs.getByName("releaseKey") } }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

chaquopy {
    defaultConfig {
        version = "3.12"
        pip {
            install("yt-dlp==2026.10.26")
            install("yt-dlp-ejs==0.9.0")
        }
    }
}
kotlin {
    jvmToolchain(21)
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}
room { schemaDirectory("$projectDir/schemas") }

// The native surface is isolated behind an opt-in debug build until it passes parity testing.
if (providers.gradleProperty("runePreview").orNull == "true") {
    val abi = providers.gradleProperty("runeAbi").orElse("x86_64").get()
    val target = when (abi) {
        "x86_64" -> "x86_64-linux-android"
        "arm64-v8a" -> "aarch64-linux-android"
        else -> error("Unsupported Rune preview ABI: $abi")
    }
    val sdk = System.getenv("ANDROID_HOME") ?: error("Set ANDROID_HOME for the Rune preview")
    val host = if (System.getProperty("os.name").startsWith("Windows")) "windows-x86_64" else "linux-x86_64"
    val ndkBin = file("$sdk/ndk/28.2.13676358/toolchains/llvm/prebuilt/$host/bin")
    val clang = file("$ndkBin/${target}26-clang" + if (host.startsWith("windows")) ".cmd" else "")
    val llvmAr = file("$ndkBin/llvm-ar" + if (host.startsWith("windows")) ".exe" else "")
    val nativeDir = layout.buildDirectory.dir("rune-preview/jniLibs")
    val buildRunePreview = tasks.register<Exec>("buildRunePreview") {
        workingDir(rootProject.file("rune-preview"))
        commandLine("cargo", "+1.99.1", "build", "--locked", "--target", target)
        environment("CARGO_TARGET_${target.uppercase().replace('-', '_')}_LINKER", clang.absolutePath)
        environment("CC_${target.replace('-', '_')}", clang.absolutePath)
        environment("AR_${target.replace('-', '_')}", llvmAr.absolutePath)
        doLast {
            copy {
                from(rootProject.file("rune-preview/target/$target/debug/libundertone_rune_preview.so"))
                into(nativeDir.get().dir(abi))
            }
            project.exec {
                commandLine(
                    file("$ndkBin/llvm-strip" + if (host.startsWith("windows")) ".exe" else "").absolutePath,
                    "--strip-unneeded",
                    nativeDir.get().file("$abi/libundertone_rune_preview.so").asFile.absolutePath
                )
            }
        }
    }
    android.sourceSets.getByName("debug").apply {
        java.srcDir(rootProject.file("third_party/rune/crates/rune/android/src/main/java"))
        manifest.srcFile("src/runePreview/AndroidManifest.xml")
        jniLibs.srcDir(nativeDir)
    }
    tasks.configureEach {
        if (name == "preDebugBuild") dependsOn(buildRunePreview)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.03.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.media3:media3-exoplayer:1.9.2")
    implementation("androidx.media3:media3-session:1.9.2")
    implementation("androidx.room:room-runtime:2.8.4")
    implementation("androidx.room:room-ktx:2.8.4")
    ksp("androidx.room:room-compiler:2.8.4")
    implementation("androidx.work:work-runtime-ktx:2.11.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.coil-kt.coil3:coil-compose:3.4.0")
    implementation("io.coil-kt.coil3:coil-network-okhttp:3.4.0")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
