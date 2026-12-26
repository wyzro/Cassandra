<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo-text-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/logo-text-light.png">
    <img src="docs/logo-text-light.png" width="420" alt="Cassandra">
  </picture>
</div>

> [!WARNING]
> **Cassandra is an unofficial app and is not affiliated with yt-dlp, YouTube, or any other site it can download from.** Only download content you have the right to save, and respect copyright and each site's terms. How you use the app is your responsibility.

Cassandra is an Android media downloader powered by yt-dlp. Paste a link, choose the format and quality, and save video, audio, or subtitles to your device.

<p align="center"><img src="docs/demo.gif" width="720" alt="Cassandra demo: paste a link, choose a format, and manage downloads"></p>

## Features

- Download video, audio, and subtitles from links, playlists, and bulk imports
- Search YouTube, YouTube Music, SoundCloud, Bilibili, and NicoNico in the app
- Pick the format and quality for every download
- Queue with pause, resume, retry, and scheduling
- Cookie profiles for sites that need sign-in
- Lyrics, metadata editing, trimming, and other finishing touches

## Screenshots

| Home | Search | Downloads |
| --- | --- | --- |
| <img src="docs/screenshots/home.png" width="260" alt="Home with unified search field"> | <img src="docs/screenshots/search.png" width="260" alt="Search with provider chips and recent searches"> | <img src="docs/screenshots/downloads.png" width="260" alt="Download queue with progress"> |

| History | Settings | About |
| --- | --- | --- |
| <img src="docs/screenshots/history.png" width="260" alt="Completed downloads in history"> | <img src="docs/screenshots/settings.png" width="260" alt="Settings"> | <img src="docs/screenshots/about.png" width="260" alt="About Cassandra"> |

## Download

Cassandra 1.1.3 is available from [GitHub Releases](https://github.com/wyzro/Cassandra/releases). Download the signed APK for your device; most phones use `arm64-v8a`.

Cassandra supports Android 7.0 (API 24) and newer.

## Usage

1. Paste a link, or search for something in the app.
2. Check the preview, then pick a format and quality.
3. Tap Download. Progress, pause, and retry live in the queue.

For sites that need sign-in, add a cookie profile in Settings. Downloads save to your chosen folder, with separate folders for video and audio if you want them.

## Build from source

You need JDK 21, Android SDK Platform 37.1, and Android SDK Build Tools 36.0.0.

```bash
./gradlew assembleDebug
./gradlew :core:model:test :app:testDebugUnitTest
```

Release builds are signed through an untracked `keystore.properties` file with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` entries:

```bash
./gradlew assembleRelease
```

## Project structure

- `app`: Compose UI, feature screens, services, and workers
- `core/model`: download specifications and shared models
- `core/domain`: repository and gateway interfaces
- `core/data`: Room database, settings, and file publishing
- `core/security`: encrypted cookie profiles and credentials
- `core/engine`: yt-dlp probing, commands, and execution

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). To translate the app, see [TRANSLATING.md](TRANSLATING.md).

## License

Cassandra is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE) and the [Terms & Conditions](TERMS.md).
