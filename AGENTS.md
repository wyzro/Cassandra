# Cassandra

## Project

Cassandra is a native Android media downloader powered by yt-dlp. The application is written in Kotlin with Jetpack Compose and Material 3.

## Architecture

- `core/model`: typed download specifications and shared domain models.
- `core/data`: Room database, entities, and repositories.
- `core/engine`: yt-dlp probing, command construction, execution, progress, and error classification.
- `core/security`: encrypted cookie profiles and credential handling.
- `core/storage`: temporary download storage and publishing to MediaStore or SAF.
- `core/settings`: DataStore-backed application settings.
- `feature`: Compose screens and feature state.
- `service`: foreground download execution.
- `worker`: deferred scheduling, observation, recovery, and update checks.

The UI must not call the yt-dlp Android library directly. Downloads flow through repositories, the scheduler, and the engine layer. Room is the source of truth for queue and history state.

## Development

- Use JDK 21.
- Keep API 24 compatibility unless a dependency raises the minimum. Guard newer platform APIs at runtime.
- Keep layouts adaptive across compact, medium, expanded, landscape, and large-font configurations.
- Build with `./gradlew assembleDebug`.
- Run unit tests with `./gradlew testDebugUnitTest`.
- Run lint with `./gradlew lintDebug`.
- Keep source code and technical text in professional English.
- Avoid comments unless they explain a non-obvious technical decision.
- Do not log cookies, authorization headers, proxy credentials, PO tokens, or signed media URLs.
- Treat cookie profiles as credentials. Plaintext cookie files may exist only in app-private storage during an active job.
- Keep download commands typed. Do not construct shell command strings.
- Preserve pause and resume behavior by retaining partial files and rerunning the same typed specification.

## Commits

Use Conventional Commits in English, for example `feat: add playlist download queue`.

## Design system

- Use a 4dp spacing scale (4, 8, 12, 16, 20, 24) and one alignment line per section.
- Chips and action rows use equal-width, equal-height grid cells. Do not use wrap-flow rows that leave ragged edges.
- Choice sets with many options use full-width exposed dropdown fields, not chip or card grids.
- Keep icon seats consistent (same size, same padding) and metadata aligned in one line where possible.
- Use Material 3 patterns only: colorScheme, typography, and shapes tokens plus standard Material 3 components with default styling. No hardcoded colors, custom shapes, glass, blur, or translucency outside the theme definition and brand icon assets.
- One global radius scale from the theme shapes tokens: extraSmall 8dp, small 12dp, medium 16dp, large 20dp, extraLarge 28dp. Fields and dropdowns use medium, cards and tonal surfaces use large, dialogs and bottom sheets use extraLarge, thumbnails and skeletons use small. No square corners and no ad-hoc outlines; outlined styling only where the Material pattern requires it (outlined text fields and buttons).
- Prefer flat sections separated by spacing and dividers over nested cards. A surface should not contain another card unless it is a distinct selectable object.
- Bulk toolbars use symmetric rows with a fixed number of cells; disabled cells stay in place instead of collapsing the row.
- Loading states use skeletons that match the final row layout. Empty states use the shared EmptyState component.
- User-facing text belongs in `res/values/strings.xml`. Translations are separate files under `res/values-<locale>/strings.xml`; see TRANSLATING.md.
