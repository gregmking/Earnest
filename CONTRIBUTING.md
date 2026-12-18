# Contributing to Earnest

This guide covers local builds, release signing and publishing, and how the codebase is organized.

## Building

You'll need [Android Studio](https://developer.android.com/studio) (which bundles its own JDK) and a device running Android 13 or newer. Gradle downloads the required Android SDK platform automatically.

Search needs a free [Podcast Index API key](https://api.podcastindex.org/signup). Put it in `local.properties` in the project root, which git ignores:

```properties
podcastindex.key=YOUR_KEY
podcastindex.secret=YOUR_SECRET
```

The build also reads `PODCASTINDEX_KEY` and `PODCASTINDEX_SECRET` from the environment. Without either, everything except search still works.

```powershell
# Windows (PowerShell)
.\gradlew.bat installDebug
```

```bash
# macOS / Linux
./gradlew installDebug
```

This installs **Earnest Debug** (`com.gregmking.earnest.debug`), which lives alongside the release build with its own shows and settings. Android Studio's Run button installs the same build.

### Running tests

```powershell
.\gradlew.bat testDebugUnitTest lintDebug
```

CI runs lint, the unit tests and an unsigned release build on every pull request.

## Release builds

Release builds are minified with R8 and signed with your own key. Android only installs an update over an app signed with the same key, so **keep your keystore file and passwords safe**. Losing them means future updates can't install over the existing app without erasing its shows and settings.

1. Generate a signing key outside the repository (use the same password for the keystore and key):

   ```powershell
   New-Item -ItemType Directory -Force "$env:USERPROFILE\.android-signing"
   & "C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair -v -keystore "$env:USERPROFILE\.android-signing\earnest-release.jks" -alias earnest -keyalg RSA -keysize 4096 -validity 36500
   ```

2. Point Gradle at it via a `keystore.properties` file in the repository root (this file is git-ignored):

   ```properties
   storeFile=C:/Users/<you>/.android-signing/earnest-release.jks
   storePassword=<password>
   keyAlias=earnest
   keyPassword=<password>
   ```

3. Build and install:

   ```powershell
   .\gradlew.bat installRelease
   ```

For each release, bump `versionName` in [`app/build.gradle.kts`](app/build.gradle.kts); `versionCode` is derived from it automatically (1.2.3 becomes 10203). Add the release notes as `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.

### Publishing a release on GitHub

1. Build the signed APK: `.\gradlew.bat assembleRelease`. It's written to `app\build\outputs\apk\release\app-release.apk`.
2. Rename it `earnest-<version>.apk`, for example `earnest-1.0.0.apk`.
3. On GitHub, open **Releases › Draft a new release**, create the tag `v<version>` on `main`, paste the changelog as the notes, attach the APK and publish.

### Baseline profiles

Release builds ship baseline and startup profiles (in `app/src/release/generated/baselineProfiles`), so the app starts and scrolls smoothly from its first launch. They're generated on an emulator by the `baselineprofile` module. After a change to start-up or the main screens, run the **Baseline profile** workflow from the Actions tab (or `./gradlew :app:generateReleaseBaselineProfile` on a computer that can run the Android emulator) and commit the new profiles. The workflow prints them, compressed, at the end of its log and keeps them as an artifact.

## Project structure

Earnest is written in Kotlin with Jetpack Compose and plays audio with Media3 ExoPlayer, using Room, DataStore, WorkManager, Hilt, Navigation 3, OkHttp and Coil. Its design system is copied from [Refrain](https://github.com/gregmking/Refrain), so the two apps look and feel the same.

```text
app/src/main/java/com/gregmking/earnest/
├── core/         design system, motion, haptics and shared components
├── data/         feeds, chapters, OPML, Podcast Index search, the database and background refresh
├── di/           dependency injection setup
├── feature/      one package per screen: home tabs, show, episode, player, search, settings…
├── navigation/   routes and the app frame
├── playback/     the playback service and its connection to the app
└── settings/     stored preferences

baselineprofile/  generates the release build's baseline and startup profiles
```

The Google Play listing lives in [`fastlane/metadata/android/en-US`](fastlane/metadata/android/en-US), using the standard fastlane / F-Droid metadata layout.
