<p align="center">
  <img src=".github/readme/icon.svg" width="128" alt="Earnest icon">
</p>

<h1 align="center">Earnest</h1>

<p align="center">A clean podcast player for Android.<br>Listen, watch, and read transcripts — no account needed.</p>

<p align="center">
  <img alt="Android 13+" src="https://img.shields.io/badge/Android-13%2B-0F5D6B?style=flat">
  <img alt="Version 1.4.2" src="https://img.shields.io/badge/version-1.4.2-0F5D6B?style=flat">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/license-MIT-0F5D6B?style=flat"></a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Now Playing in colors taken from the episode artwork">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The Shows tab">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Synced transcripts in Now Playing">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="A show page with its episodes">
</p>

Earnest follows the podcasts you choose and streams their new episodes directly from each show's feed. Built with Material 3 Expressive for Android 13+, it's designed to look and feel like one of Android's own apps, down to the motion and haptics, and shares its design with [Refrain](https://github.com/gregmking/Refrain).

## Features

- **Your shows, your way** — Search [Podcast Index](https://podcastindex.org), browse trending shows and categories, or add any RSS or private HTTPS feed. Follow shows to get new episodes in one New list, search a show's archive or filter by season, back up and restore your library as a single JSON file, or import and export via OPML.
- **Offline & alerts** — Download episodes for offline listening, auto-download new episodes on Wi-Fi (automatically pausing for inactive shows), save episodes for later, and enable optional new-episode notifications per show.
- **Audio & video podcasts** — Switch seamlessly between audio and video right on Now Playing for RSS and HLS video feeds, with fullscreen playback, picture-in-picture, and background audio.
- **Transcripts, chapters & ad skipping** — Automatically fetches publisher transcripts or transcribes privately on your device, with top-bar search and long-press quote sharing. Supports Podcasting 2.0, Podlove, ID3, show-notes and auto-generated chapters with chapter artwork, plus an optional Skip ad button for locally detected ad breaks.
- **Your listening & yearly Recap** — See your listening time, time saved by trimming silence and skipping ads, top shows, listening patterns and streaks under **History › Your listening**, plus a shareable yearly Recap every December.
- **Thoughtful playback** — Playback speed from 0.5× to 3×, trim silence, Enhance dialogue, customizable skip intervals, a sleep timer with +5/+15 min extend and end-of-chapter stop, a reorderable Up next queue, and instant resume right where you left off.
- **Everywhere you listen** — Google Cast (Nest speakers, Chromecast and Google TV), Android Auto with New, In progress, Shows, Downloads and voice search, a home screen widget, lock screen and Bluetooth controls, and adaptive layouts for tablets, foldables and landscape.
- **Built for Android** — Light and dark themes, wallpaper-based dynamic color, cover-matched Now Playing over a color-keyed ambient backdrop, a themed icon, and expressive swipe gestures.

## Download

Earnest APKs are published on [GitHub Releases](https://github.com/gregmking/Earnest/releases), or you can build it from source (see [CONTRIBUTING.md](CONTRIBUTING.md)).

Requires **Android 13 or newer**.

## Privacy & permissions

Earnest has no accounts, ads, analytics or crash reporting. Your subscriptions, listening history, playback positions, transcripts and settings stay on your phone and are never sent to the developer.

Earnest goes online only to check your followed shows' RSS feeds, stream episodes and artwork directly from each show's publisher, browse and search [Podcast Index](https://podcastindex.org) when you look for a show, and download an optional on-device speech model the first time you transcribe an episode. See the full [privacy policy](PRIVACY.md) for details.

| Permission | Why it's needed |
|---|---|
| Internet and network state | Fetch podcast feeds, stream episodes and artwork, and search Podcast Index |
| Foreground service and wake lock | Keep episodes playing in the background and with the screen off, and finish downloads and transcriptions |
| Vibration | Expressive haptic feedback on gestures and playback controls |
| Notifications | Optional alerts when shows you choose publish new episodes (off until you turn them on for a show) |

## Building & contributing

Interested in building Earnest from source, adding your [Podcast Index API key](https://api.podcastindex.org/signup), signing release builds, or contributing code? See [CONTRIBUTING.md](CONTRIBUTING.md) for setup instructions and an overview of the project structure.

## License

Earnest is released under the [MIT License](LICENSE).

It bundles [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (SIL Open Font License 1.1), [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0) and [Silero VAD](https://github.com/snakers4/silero-vad) (MIT License). Third-party library licenses are listed in the app under **Settings › About › Open-source licenses**.
