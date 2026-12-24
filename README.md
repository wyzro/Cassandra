<p align="center"><img src="docs/logo.png" width="96" alt="Cassandra logo"></p>

# Cassandra

Cassandra is an Android media downloader powered by yt-dlp. Paste a link to analyze it, choose the format and quality, and download video, audio, or subtitles. It supports bulk links, search, playlists, a persistent queue, cookie profiles for sites that need sign-in, and organized output files.

## Features

- Video, audio, subtitle, playlist, and channel downloads
- Bulk link import with auto best video, auto best MP3, or manual setup for every link
- Search on YouTube, SoundCloud, Bilibili, and NicoNico
- Format and quality selection with searchable advanced download options
- Persistent queue with pause, resume, retry, scheduling, and progress notifications
- Cookie profiles with encrypted storage and WebView sign-in
- Metadata, thumbnail, chapter, SponsorBlock, clip, and custom command support
- MediaStore and Storage Access Framework destinations, with separate video and audio folders
- yt-dlp stable and nightly update channels
- Accessibility options: caption-first downloads, high contrast, reduced motion
- Duplicate manager, storage budget, retention cleanup, and provenance export with SHA-256 checksum

## Showcase

| Home | Preview | Downloads |
| --- | --- | --- |
| <img src="docs/screenshots/home.png" width="260" alt="Home with a detected link"> | <img src="docs/screenshots/preview.png" width="260" alt="Preview with audio options"> | <img src="docs/screenshots/downloads.png" width="260" alt="Download queue with progress"> |

| History | Settings | About |
| --- | --- | --- |
| <img src="docs/screenshots/history.png" width="260" alt="Completed downloads in history"> | <img src="docs/screenshots/settings.png" width="260" alt="Settings"> | <img src="docs/screenshots/about.png" width="260" alt="About Cassandra 1.0.0"> |

## Install

Cassandra 1.0.0 is available from [GitHub Releases](https://github.com/wyzro/Cassandra/releases). Download the signed APK for your device; most phones use `arm64-v8a`.

## Android support

Cassandra supports Android 7.0 (API 24) and newer on arm64-v8a, armeabi-v7a, x86, and x86_64. API 24 is the minimum supported by the bundled yt-dlp Android runtime. Newer platform features are enabled when available, including dynamic color, notification permission, scoped MediaStore publishing, and typed foreground services.

## Technology

- Kotlin
- Jetpack Compose
- Material 3
- Room
- WorkManager
- yt-dlp, FFmpeg, and aria2c

## Build

Requirements:

- JDK 21
- Android SDK Platform 37.1
- Android SDK Build Tools 36.0.0

Build a debug APK:

```bash
./gradlew assembleDebug
```

Build a release APK:

```bash
./gradlew assembleRelease
```

Release signing is configured through an untracked `keystore.properties` file with `storeFile`, `storePassword`, `keyAlias`, and `keyPassword` entries.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Translations live in separate string files; see [TRANSLATING.md](TRANSLATING.md).

## License

Cassandra is licensed under the GNU General Public License v3.0. See [LICENSE](LICENSE).

Created by Wyzro.
