pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
        // sherpa-onnx (on-device speech recognition) publishes its Android library only as a
        // GitHub release asset, so it's fetched from there, pinned to a version.
        ivy("https://github.com/k2-fsa/sherpa-onnx/releases/download") {
            name = "sherpa-onnx releases"
            patternLayout { artifact("v[revision]/[module]-[revision].[ext]") }
            metadataSources { artifact() }
            content { includeGroup("com.k2fsa.sherpa.onnx") }
        }
    }
}

rootProject.name = "Earnest"
include(":app")
include(":baselineprofile")
