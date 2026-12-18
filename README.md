<h1 align="center">Earnest</h1>

<p align="center">A clean, private podcast player for Android.<br>No accounts, no ads, no tracking.</p>

Earnest follows the shows you choose and streams their new episodes. It's built with Material 3 Expressive for Android 13+, to look and feel like one of Android's own apps, and shares its design with [Refrain](https://github.com/gregmking/Refrain).

**Get it:** download the APK from [Releases](https://github.com/gregmking/Earnest/releases). Android 13 or newer.

## Privacy

Earnest has no accounts, ads, analytics or crash reporting. It goes online only to read your shows' feeds, to stream their episodes from the show's own host, and to search [Podcast Index](https://podcastindex.org) when you look for a show. Your subscriptions and listening history stay on your phone.

## Building

Open the project in Android Studio, or run `./gradlew assembleDebug`. Search needs a free [Podcast Index API key](https://api.podcastindex.org/signup). Add it to `local.properties`, which git ignores:

```properties
podcastindex.key=YOUR_KEY
podcastindex.secret=YOUR_SECRET
```

The build also reads `PODCASTINDEX_KEY` and `PODCASTINDEX_SECRET` from the environment. Without them, everything except search still works.

See [CONTRIBUTING.md](CONTRIBUTING.md) for tests, release signing and publishing, and how the code is organized.

## License

[MIT](LICENSE)
