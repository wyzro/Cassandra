<div align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/logo-text-dark.png">
    <source media="(prefers-color-scheme: light)" srcset="docs/logo-text-light.png">
    <img src="docs/logo-text-light.png" width="420" alt="Cassandra">
  </picture>

  <p>Download video, audio, and subtitles on Android, powered by yt-dlp.</p>

  <p>
    <a href="https://github.com/wyzro/Cassandra/releases/latest"><img src="https://img.shields.io/github/v/release/wyzro/Cassandra" alt="Latest release"></a>
    <a href="LICENSE"><img src="https://img.shields.io/github/license/wyzro/Cassandra" alt="License: GPL-3.0"></a>
    <img src="https://img.shields.io/badge/Android-7.0%2B-3DDC84" alt="Android 7.0 and newer">
  </p>
</div>

> [!WARNING]
> **Cassandra is not affiliated with yt-dlp, YouTube, or any other site it can download from.** Only download content you have the right to save, and respect copyright and each site's terms. How you use the app is your responsibility.

<p align="center"><img src="docs/demo.gif" width="720" alt="Cassandra demo: paste a link, choose a format, and manage downloads"></p>

## Features

- Download video, audio, and subtitles from links, playlists, and bulk imports
- Search YouTube, YouTube Music, SoundCloud, Bilibili, and NicoNico in the app
- Pick the format and quality for every download
- Queue with pause, resume, retry, and scheduling
- Cookie profiles for sites that need sign-in
- Lyrics, metadata editing, trimming, and other finishing touches

## Download

Get the latest signed APK from [GitHub Releases](https://github.com/wyzro/Cassandra/releases/latest). Most phones use the `arm64-v8a` build.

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
