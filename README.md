<p align="center">
  <img src=".github/readme/icon.svg" width="128" alt="Earnest icon">
</p>

<h1 align="center">Earnest</h1>

<p align="center">A clean podcast player for Android.<br>Listen, watch, and read transcripts — no account needed.</p>

<p align="center">
  <img alt="Android 13+" src="https://img.shields.io/badge/Android-13%2B-134E59?style=flat">
  <img alt="Version 1.3.0" src="https://img.shields.io/badge/version-1.3.0-134E59?style=flat">
  <a href="LICENSE"><img alt="MIT License" src="https://img.shields.io/badge/license-MIT-134E59?style=flat"></a>
</p>

<p align="center">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="200" alt="Now Playing in colors taken from the episode artwork">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="200" alt="The Shows tab">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="200" alt="Synced transcripts in Now Playing">
  <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="200" alt="A show page with its episodes">
</p>

Earnest follows the podcasts you choose and streams their new episodes directly from each show's feed. Built with Material 3 Expressive for Android 13+, it's designed to look and feel like one of Android's own apps, down to the motion and haptics, and shares its design with [Refrain](https://github.com/gregmking/Refrain).

## Features

- **Your shows, your way** — Search [Podcast Index](https://podcastindex.org) or paste any RSS feed URL, follow shows to get their latest episodes in one New list, back up and restore your library as a single JSON file, or import and export subscriptions via OPML.
- **Discover and organize** — Browse trending podcasts and categories in Search, revisit recent searches, search a show’s archive from the top bar and filter by season. Serial shows start with the first unplayed episode. The show menu includes Mark all played and per-show auto-download; an episode’s menu can mark older episodes played.
- **Open in Earnest** — Share a feed URL, open a podcast link or import an OPML attachment. Private HTTPS feeds can ask you to sign in. Check private links for access tokens before sharing them.
- **While listening** — Leave a playing video in picture-in-picture, extend a countdown by five or fifteen minutes, or stop at the end of a chapter. Search a transcript from the top bar and long-press any line to share or copy a quote. The player menu can share the current time.
- **Your listening & Yearly Recap** — Explore listening time, time saved by trimming silence and skipping ads, top shows, listening patterns, streaks, and a shareable Spotify-Wrapped-style Yearly Recap under **History › Your listening**.
- **Downloads, saved episodes & alerts** — Download episodes to listen offline, auto-download new ones from the shows you choose (on Wi-Fi only if you like, pausing for shows you've stopped listening to), save episodes to come back to, and get an optional notification when a show you pick publishes.
- **Audio & video podcasts** — Switch seamlessly between audio and video right on Now Playing for shows that publish video over RSS (including adaptive HLS streams), with a fullscreen player and background audio playback.
- **Episode & chapter artwork** — Show artwork on show pages, per-episode artwork across lists, and chapter artwork that transitions smoothly over an ambient blurred backdrop on Now Playing, alongside Podcasting 2.0, Podlove, embedded ID3 and show-notes chapters.
- **Synced transcripts, auto-chapters & ad skipping** — Automatically fetches publisher transcripts (or lets you transcribe privately on your phone), jumps to any line, auto-generates chapters on supported devices when a show doesn't include them, and optionally shows a Skip ad button for ad breaks detected locally.
- **Thoughtful playback** — Variable speed from 0.5× to 3×, silence trimming, Enhance dialogue for clearer, more even voices, customizable skip intervals, a sleep timer, Up next queue with swipe-to-queue and drag reordering, and instant resume right where you left off.
- **Everywhere you listen** — Google Cast (Nest speakers, Chromecast and Google TV), Android Auto with New, In progress, Shows, Downloads and voice search, a home screen widget, lock screen and Bluetooth controls, and adaptive layouts for tablets, foldables and landscape.
- **Built for Android** — Light and dark themes, wallpaper-based dynamic color, cover-matched Now Playing themes with ambient blurred backdrop, a themed icon, and expressive swipe gestures.

## Download

Earnest APKs are published on [GitHub Releases](https://github.com/gregmking/Earnest/releases), or you can build it from source (see [CONTRIBUTING.md](CONTRIBUTING.md)).

Requires **Android 13 or newer**.

## Privacy & permissions

Earnest has no accounts, ads, analytics or crash reporting. Your subscriptions, listening history, playback positions, transcripts and settings stay on your phone and are never sent to the developer.

Earnest goes online only to check your followed shows' RSS feeds, stream episodes and artwork directly from each show's publisher, browse and search [Podcast Index](https://podcastindex.org) when you look for a show, and download an optional on-device speech model the first time you transcribe an episode. See the full [privacy policy](PRIVACY.md) for details.

| Permission | Why it's needed |
|---|---|
| Internet and network state | Fetch podcast feeds, stream episodes and artwork, and search Podcast Index |
| Foreground service and wake lock | Keep episodes playing reliably in the background and with the screen off |
| Vibration | Expressive haptic feedback on gestures and playback controls |
| Notifications | Optional alerts when shows you choose publish new episodes (off until you turn them on for a show) |

## Building & contributing

Interested in building Earnest from source, adding your [Podcast Index API key](https://api.podcastindex.org/signup), signing release builds, or contributing code? See [CONTRIBUTING.md](CONTRIBUTING.md) for setup instructions and an overview of the project structure.

## License

Earnest is released under the [MIT License](LICENSE).

It bundles [Google Sans Flex](https://github.com/googlefonts/googlesans-flex) (SIL Open Font License 1.1), [Material Symbols](https://github.com/google/material-design-icons) (Apache License 2.0) and [Silero VAD](https://github.com/snakers4/silero-vad) (MIT License). Third-party library licenses are listed in the app under **Settings › About › Open-source licenses**.
