# Earnest privacy policy

Effective December 18, 2026.

Earnest is a podcast player. It has no accounts, no ads, no analytics and no crash reporting, and the developer receives no data from it.

## What stays on your phone

Everything Earnest keeps is stored in its own private app storage on your phone:

- the shows you follow, and their episode lists
- copies of show, episode and chapter artwork, resized for the screen
- which episodes you've played, and where you stopped in each
- episodes you've saved, and audio you've downloaded to listen offline
- transcripts you've loaded or generated on your phone, along with optional cached episode audio and downloaded speech models
- up to five recent search terms, which you can clear in Search
- listening sessions, time saved by trimming silence and skipping ads, and your yearly recap
- private feed credentials, encrypted using Android Keystore and excluded from backups
- your settings

Your settings and your library (the shows you follow or have played, playback progress, saved episodes and listening stats) are included in Android's own backup of your phone, if you have it turned on, and in a transfer to a new phone. Android handles that backup, and the developer can't see it. Private feed credentials, downloaded audio, artwork cache and speech models always stay on this phone and are excluded from backups. You can also export or restore a single JSON backup file at any time in Settings.

## What leaves your phone

A podcast player has to use the internet. Earnest connects only to:

- **The shows you follow.** Earnest downloads each show's feed from its publisher to check for new episodes, and streams audio, video, chapters, publisher transcripts and artwork from wherever the publisher hosts them. Like any website, those servers see your phone's IP address, and some publishers count downloads. Earnest sends no identifier of its own. If you sign in to a private feed, Earnest answers HTTPS Basic authentication challenges from that server for the same authentication realm. The publisher sees the credentials you provide.
- **[Podcast Index](https://podcastindex.org), when you search.** Opening Search requests trending shows and categories. Selecting a category requests shows in that category. Directory searches send your search terms. Direct feed URLs and searches within a show, your episodes or a transcript stay out of directory queries. Podcast Index is a free, open podcast directory. It sees your search and your IP address, under its own terms at podcastindex.org.
- **[GitHub](https://github.com/k2-fsa/sherpa-onnx), if you transcribe on your phone.** The first time you transcribe an episode on your device, Earnest downloads an open-source Moonshine speech model from sherpa-onnx's GitHub releases (verified by SHA-256). Transcription itself runs entirely on your phone, and no audio or transcript text is sent anywhere.

All of these connections are encrypted (HTTPS) whenever the publisher supports it. Where a show only offers an unencrypted address, Earnest uses that, so others on the same network could see what is loaded. Private feed passwords are only ever sent over HTTPS.

Earnest doesn't send the list of shows you follow, what you listen to, or anything that identifies you to the developer or anyone else.

**Sharing and exporting.** Episode links, show links and OPML files can contain private access tokens provided by publishers. Check links and recipients before sharing. Shares can also include a playback time or transcript quotation if you choose. Saved Basic authentication credentials are excluded from OPML.

**Google Cast**, if you cast an episode, sends the episode's stream URL and title to the Cast device you choose on your local network through Google Play Services so that device can play it directly.

**Android Auto**, if you use it, reads your shows, episodes, downloads and their artwork from Earnest to show them on your car's screen. That stays between the two apps on your phone as far as Earnest is concerned; Android Auto is Google's, under Google's privacy policy.

**Send feedback** in Settings opens a new issue on GitHub in your browser, with Earnest's version, your Android version and your phone's model filled in. Nothing is sent unless you post it, and you can edit or remove those details first.

## Children

Earnest doesn't collect personal information from anyone, including children.

## Changes

If this policy changes, the new version will be posted here with a new effective date.

## Contact

Questions about this policy: email [development@gregmking.com](mailto:development@gregmking.com), or open an issue at [github.com/gregmking/Earnest](https://github.com/gregmking/Earnest/issues).
