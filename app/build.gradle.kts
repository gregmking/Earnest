import java.util.Properties
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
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
        applicationId = "com.gregmking.earnest"
        minSdk = 33
        targetSdk = 37
        // Bump versionName for each release; versionCode follows it (1.2.3 -> 10203), so an
        // update always installs over the previous one.
        versionName = "0.1.0"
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
            (localProps?.getProperty(property) ?: providers.environmentVariable(env).orNull).orEmpty().trim()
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

    lint {
        // A language ships only when it's complete: a missing or stray translation fails the build.
        error += listOf("MissingTranslation", "ExtraTranslation")
    }

    packaging {
        resources {
            // Read only by kotlin-reflect and the coroutines debug agent, neither of which the app uses.
            excludes += listOf("/kotlin/**", "/DebugProbesKt.bin")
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

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.media3.datasource.okhttp) // streams through the app's HTTP client
    implementation(libs.androidx.media3.ui.compose)
    implementation(libs.kotlinx.coroutines.guava)
    implementation(libs.material.color.utilities) // Now Playing's colors from the artwork

    testImplementation(libs.junit)
    // A plain-Java XML pull parser (the one Android itself ships), so feed parsing tests run on the JVM.
    testImplementation(libs.kxml2)
}
