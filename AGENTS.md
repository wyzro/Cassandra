# Cassandra

## Project overview

Cassandra is a native Android media downloader powered by yt-dlp. It is
written in Kotlin with Jetpack Compose and Material 3, supports Android 7.0
(API 24) and newer, and provides search, format selection, a persistent
download queue, cookie profiles, and organized output files.

## Language

Use English for source code, identifiers, comments, documentation, and
user-facing text.

Translated user-facing text belongs only in Android localization resources:
`app/src/main/res/values-<locale>/strings.xml`. Each language's native name
may also appear in the language picker. Keep every other project surface in
English.

## Architecture

- `:core:model` contains typed download specifications and shared domain
  models. It is a pure Kotlin module with serialization support.
- `:core:domain` defines repository and gateway interfaces used by feature
  code, plus shared utilities. It depends only on `:core:model`.
- `:core:data` contains the Room database and entities, DataStore-backed
  application settings, and publishing through MediaStore or the Storage
  Access Framework. Room schemas live in `core/data/schemas`.
- `:core:security` handles encrypted cookie profiles and other credentials.
  It depends on `:core:data` for cookie profile storage.
- `:core:engine` handles yt-dlp probing, typed command construction,
  execution, progress reporting, and error classification. It depends on
  `:core:data` and `:core:security`.
- The `app` module wires the core modules together, owns the repository
  adapters and application updates, and contains the Compose UI.
- `feature` contains Compose screens and feature controllers for Home,
  Search, Downloads, Cookies, Settings, and download options.
- `service` runs foreground download execution.
- `worker` handles deferred scheduling, observation, recovery, and update
  checks.
- `notification` builds download progress and completion notifications.
- `ui/theme` defines the Material 3 color schemes, typography, and shapes.

Feature code depends on domain interfaces and UI models. The UI layer does
not call the yt-dlp Android library directly; downloads pass through the
repository, scheduling, and engine layers. Room is the source of truth for
queue and history state.

## Development

- Use JDK 21, Android SDK Platform 37.1, and Android SDK Build Tools 36.0.0.
- Preserve API 24 compatibility. Guard newer platform APIs at runtime and
  enable newer platform features when they are available.
- Keep layouts adaptive across compact, medium, and expanded widths,
  landscape orientation, and large font scales.
- Build a debug APK with `./gradlew assembleDebug`.
- Run model and unit tests with
  `./gradlew :core:model:test :app:testDebugUnitTest`.
- Verify screenshot tests with `./gradlew :app:verifyRoborazziDebug`.
- Run lint with `./gradlew :app:lintDebug :app:lintRelease`.
- Run `python3 scripts/check_translations.py` after changing strings.
- Add or update tests for behavior changes. UI changes include updated
  screenshot tests, and showcase images in `docs/screenshots` show the full
  application shell with the current interface.
- Write code in idiomatic Kotlin with clear responsibilities and descriptive
  English names. Comments explain non-obvious technical decisions and
  constraints.

## Security

- Treat cookie profiles, authorization headers, proxy credentials, PO
  tokens, passwords, and signed media URLs as secrets.
- Keep secrets out of logs, notifications, backups, and user-visible errors.
- Store cookie profiles encrypted. Plaintext cookie files exist only in
  app-private storage while a download job is active.
- Build download commands from typed arguments. Command construction uses
  argument lists throughout the engine layer.
- Validate imported data, templates, backups, and custom arguments before
  use.
- Preserve partial files and the original typed specification so paused
  downloads can resume consistently.
- Signing credentials are never committed to the repository.

## Design system

- Stock Material 3 components and defaults. Dynamic color on Android 12+
  uses the whole system color scheme; accent color is the fallback.
- Search inputs use `SearchBar`; form inputs use `OutlinedTextField`.
- Compact widths use a single-page Home with Settings and Downloads actions
  in the top app bar. Medium and expanded widths use a labeled
  `NavigationRail` and a centered content column.
- System bar icon contrast follows the effective app theme.
- Interface copy is short and task-focused.

## Localization

- English user-facing text lives in `app/src/main/res/values/strings.xml`.
- Translations live in `app/src/main/res/values-<locale>/strings.xml`.
- A new locale also needs an entry in `AppLanguage.supported`.
- Preserve string names and format placeholders across locales.
- Follow [TRANSLATING.md](TRANSLATING.md) for contributor translation steps.
