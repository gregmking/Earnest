import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.baselineprofile)
}

android {
    namespace = "com.gregmking.earnest"
    // Android 17 QPR2 (37.2): current Compose libraries require at least 37.1.
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        applicationId = "com.gregmking.earnest"
        minSdk = 33
        targetSdk = 37
        // Speech recognition is native code: 64-bit phones (every Pixel Earnest supports) and
        // x86_64 emulators. Leaving out 32-bit and x86 keeps the download smaller.
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
        // Bump versionName for each release; versionCode follows it (1.2.3 -> 10203), so an
        // update always installs over the previous one.
        versionName = "1.4.0"
        // A suffix ("1.0.1-beta") is ignored; each part must stay under 100 so codes never collide.
        versionCode = versionName!!.substringBefore('-').split(".").map(String::toInt).let { (a, b, c) ->
            require(b < 100 && c < 100) { "versionName parts after the first must be under 100: $versionName" }
            a * 10000 + b * 100 + c
        }

        // Podcast Index credentials for search, from local.properties (podcastindex.key and
        // podcastindex.secret, git-ignored) or else the environment (PODCASTINDEX_KEY and
        // PODCASTINDEX_SECRET). They're compiled into the app; without them, search says it isn't
        // set up and everything else still works.
        val localProps = rootProject.file("local.properties").takeIf { it.exists() }?.let { file ->
            Properties().apply { file.inputStream().use(::load) }
        }
        fun credential(property: String, env: String): String =
            (localProps?.getProperty(property) ?: localProps?.getProperty(env) ?: providers.environmentVariable(env).orNull).orEmpty().trim()
        buildConfigField("String", "PODCAST_INDEX_KEY", "\"${credential("podcastindex.key", "PODCASTINDEX_KEY")}\"")
        buildConfigField("String", "PODCAST_INDEX_SECRET", "\"${credential("podcastindex.secret", "PODCASTINDEX_SECRET")}\"")
    }

    // Release signing. The key and its passwords live outside the repo: keystore.properties
    // (git-ignored) in the project root names them.
    val signingProps = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { file ->
        Properties().apply { file.inputStream().use(::load) }
    }
    signingConfigs {
        if (signingProps != null) create("release") {
            storeFile = file(signingProps.getProperty("storeFile"))
            storePassword = signingProps.getProperty("storePassword")
            keyAlias = signingProps.getProperty("keyAlias")
            keyPassword = signingProps.getProperty("keyPassword")
        }
    }

    buildTypes {
        debug {
            // Debug builds install beside the release build as "Earnest Debug", with their own data.
            applicationIdSuffix = ".debug"
            // English (XA) and Arabic (XB) in Developer options: accented, longer text and a
            // mirrored layout, to catch clipped or hard-coded text before any translation exists.
            isPseudoLocalesEnabled = true
        }
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Lists Earnest's languages for Android's per-app language setting, from the values-xx
    // folders. The default language is in res/resources.properties.
    androidResources {
        generateLocaleConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true // Robolectric reads the app's strings and icons
    }

    lint {
        // A language ships only when it's complete: a missing or stray translation fails the build.
        error += listOf("MissingTranslation", "ExtraTranslation")
    }

    packaging {
        resources {
            // Read only by kotlin-reflect and the coroutines debug agent, neither of which the app uses.
            excludes += listOf("/kotlin/**", "/DebugProbesKt.bin")
        }
        jniLibs {
            // sherpa-onnx's C and C++ APIs, for apps that don't use its Kotlin one; the JNI library stands alone.
            excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true // version name for Settings › About, Podcast Index credentials
    }
}

// Each database version's schema is kept in the repo, so migrations can be checked against it.
room {
    schemaDirectory("$projectDir/schemas")
}

// Baseline and startup profiles: generated by the :baselineprofile module on an emulator (the
// Baseline profile workflow runs it), then committed under src/release/generated. Builds use
// the committed files and never regenerate them.
baselineProfile {
    // Lays out the dex files so the classes startup needs load first.
    dexLayoutOptimization = true
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive) // window size classes
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.kotlinx.serialization.core)

    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)
    // Hilt 2.61 bundles a Kotlin metadata reader that stops at Kotlin 2.4; this one reads 2.5.
    // Drop both lines once a Hilt release supports Kotlin 2.5.
    ksp(libs.kotlin.metadata.jvm)
    annotationProcessor(libs.kotlin.metadata.jvm)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)

    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.hilt.work)
    ksp(libs.androidx.hilt.compiler)

    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.reorderable) // drag to reorder Up next

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.exoplayer.hls) // HLS video podcasts (podcast:alternateEnclosure)
    implementation(libs.androidx.media3.cast) // Google Cast (Nest speakers, Chromecast, Google TV)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp) // streams through the app's HTTP client
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.material.color.utilities) // Now Playing's colors from the artwork

    // On-device transcription: sherpa-onnx runs the speech model; commons-compress unpacks the
    // model's download (.tar.bz2) the first time it's needed.
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }
    implementation(libs.commons.compress)
    // Ad detection: Gemini Nano on the phone, where the phone has it (through AICore).
    implementation(libs.mlkit.genai.prompt)

    implementation(libs.androidx.profileinstaller)
    baselineProfile(project(":baselineprofile"))

    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4-accessibility")
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation("androidx.test:runner:1.7.0")
    testImplementation(libs.junit)
    // A plain-Java XML pull parser (the one Android itself ships), so feed parsing tests run on the JVM.
    testImplementation(libs.kxml2)
    // Screens and gestures are tested on the JVM too, under Robolectric.
    testImplementation(libs.robolectric)
    // The playback service is tested as it runs, with everything Hilt gives it.
    testImplementation(libs.hilt.android.testing)
    kspTest(libs.hilt.compiler)
    kspTest(libs.kotlin.metadata.jvm)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

// Audit branch only: run just the tests that check the audit's findings, and print what they saw.
tasks.withType<Test>().configureEach {
    filter { includeTestsMatching("com.gregmking.earnest.audit.*F24*"); includeTestsMatching("com.gregmking.earnest.audit.*S2*") }
    ignoreFailures = false
    testLogging {
        events("passed", "failed", "skipped")
        showStandardStreams = true
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
