<p align="center"><img src="docs/logo.svg" width="128" alt="Tapedeck logo"></p>

<h1 align="center">Tapedeck</h1>

Tapedeck lets you save audiobooks, music and videos to your Android phone so you can listen offline.

I built it for walks where there is no mobile signal. Many audiobooks are only available as video uploads split into
parts. Tapedeck downloads each part as audio, puts the files in order in one folder per book, and leaves them ready for
any audiobook player.

It is a personal, non-commercial project. You install it from an APK file; it is not distributed through Google Play.

## Features

**Books**
- Create a book with a title and an optional author, then add its parts one link at a time.
- Paste a playlist link to add a whole book at once. Tapedeck shows every entry first, so you can untick the ones you
  don't want and reorder the rest before adding them.
- Each part becomes `NN - Title.m4a` in `audiobooks/<Book>/`, saved without re-encoding. Pick MP3 instead if your
  player does not handle M4A; MP3 is re-encoded on the phone, so it takes longer. The tags carry the album, track
  number and title.
- Parts download one after another, and each part shows its own status. If one fails, retry that part only.
- When you reorder, insert or delete parts, Tapedeck renames the files already downloaded so the numbering on disk
  matches the list.

**Music**
- Paste a track or playlist link. Before downloading you can rename every track and set the artist.
- Playlists can go into their own subfolder under `music/`.
- Songs are saved as MP3 by default, or as M4A without re-encoding.

**Video**
- Paste a link and choose a format (MP4, WebM, or audio only as MP3 or M4A) and a quality: best, 1080p, 720p, 480p,
  360p (only the ones available).
- Videos are saved in `video/`.

**Progress**
- Each download shows its stage: downloading, then converting or processing, then saving, with real percentages
  where the stage reports them.

**Everywhere**
- Links work from any site [yt-dlp supports](https://github.com/yt-dlp/yt-dlp/blob/master/supportedsites.md), not just
  one video platform.
- Share a link from another app to Tapedeck, then choose whether it goes to a book, music or video.
- You pick the storage folder once with the system folder picker. Tapedeck needs no "all files" permission.
- Downloads keep running in the background with a progress notification.
- Warns before downloading over mobile data, with a "don't show again" option you can undo in Settings.
- One tap updates the bundled yt-dlp when a site changes and downloads start failing.

## How it works

- **yt-dlp and FFmpeg** run on the phone through
  [youtubedl-android](https://github.com/JunkFood02/youtubedl-android), which bundles Python, yt-dlp and FFmpeg as
  native libraries.
- **Jetpack Compose** (Material 3) for the UI, **Room** for books and the download queue, **WorkManager** for
  background downloads.
- **Storage Access Framework** for writing into the folder you choose.

There is no server, account, analytics or tracking. The app connects only to the sites you paste links from, and to
GitHub when you ask it to update yt-dlp.

## Install

**[Download the latest APK](https://github.com/andrii-shpontak/tapedeck/releases/latest/download/tapedeck-arm64-v8a.apk)**
(`arm64-v8a`, fits almost every phone today). The `x86_64` build for emulators and all versions are on the
[Releases](https://github.com/andrii-shpontak/tapedeck/releases) page.

1. Download the APK on the phone with the link above.
2. Open the file on the phone and allow installing from this source when Android asks.
3. On first download, choose the folder where books, music and videos should go.

## Build from source

Requirements: JDK 17 or newer, and the Android SDK with platform 36.

```bash
./gradlew assembleDebug        # APKs in app/build/outputs/apk/debug/
./gradlew assembleRelease      # APKs in app/build/outputs/apk/release/
./gradlew testDebugUnitTest    # unit tests
```

`assembleRelease` signs the APKs when `~/.gradle/gradle.properties` defines `TAPEDECK_STORE_FILE`,
`TAPEDECK_STORE_PASSWORD`, `TAPEDECK_KEY_ALIAS` and `TAPEDECK_KEY_PASSWORD`; without them it builds unsigned APKs.

## Responsible use

Tapedeck is a tool. What you download with it is your responsibility.

- Download only content you have the right to download: your own uploads, public-domain or Creative Commons works,
  and material the rights holder lets you save for personal offline use.
- Follow the terms of service of the sites you use and the copyright law of your country.
- Do not use Tapedeck to redistribute anyone else's work.

Tapedeck is not affiliated with, endorsed by or sponsored by Google, YouTube or any other site it can download from.
All trademarks belong to their owners.

## License

Copyright (C) 2026 Andrii Shpontak

Tapedeck is free software, licensed under the [GNU General Public License v3.0](LICENSE). It comes with ABSOLUTELY NO
WARRANTY.

It includes or depends on these third-party components, each under its own license:

| Component | License |
|---|---|
| [youtubedl-android](https://github.com/JunkFood02/youtubedl-android) | GPL-3.0 |
| [yt-dlp](https://github.com/yt-dlp/yt-dlp) | Unlicense |
| [FFmpeg](https://ffmpeg.org/legal.html) | LGPL-2.1+ / GPL-2.0+ |
| [Python](https://docs.python.org/3/license.html) | PSF License |
| AndroidX, Jetpack Compose, Kotlin | Apache-2.0 |
