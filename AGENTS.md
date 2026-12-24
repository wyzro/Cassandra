# Cassandra

## Project

Cassandra is a native Android media downloader powered by yt-dlp. The application is written in Kotlin with Jetpack Compose and Material 3.

## Architecture

- `core/model`: typed download specifications and shared domain models, in the `:core:model` Gradle module (pure Kotlin, serialization only; the app installs the platform secret protector the model serializers delegate to).
- `core/domain`: repository and gateway interfaces, backup use-case, and UI-model seams feature code depends on.
- `core/data`: Room database, entities, and repository adapters behind the domain seams.
- `core/engine`: yt-dlp probing, command construction, execution, progress, and error classification.
- `core/security`: encrypted cookie profiles and credential handling.
- `core/storage`: temporary download storage and publishing to MediaStore or SAF.
- `core/settings`: DataStore-backed application settings.
- `feature`: Compose screens and per-feature controllers (home, downloads, cookies, settings) behind a thin ViewModel facade; feature code uses UI models, not Room entities.
- `service`: foreground download execution.
- `worker`: deferred scheduling, observation, recovery, and update checks.

The UI must not call the yt-dlp Android library directly. Downloads flow through repositories, the scheduler, and the engine layer. Room is the source of truth for queue and history state.

## Development

- Use JDK 21.
- Keep API 24 compatibility unless a dependency raises the minimum. Guard newer platform APIs at runtime.
- Keep layouts adaptive across compact, medium, expanded, landscape, and large-font configurations.
- Build with `./gradlew assembleDebug`.
- Showcase screenshots in `docs/screenshots` come from the `showcase-*` Roborazzi goldens in `app/src/test/snapshots`, rendered from the full app shell by `ShowcaseScreenshotTest`. Regenerate goldens with the record-screenshots workflow and copy the showcase set over together.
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
- Material 3 expressive floating design: one generated color scheme drives every component role. Dynamic color and accent seeds derive the full scheme (primary, secondary, tertiary, containers, surfaces, outlines) from one hue family; never recolor only the primary roles. No hardcoded colors outside the theme definition, accent choices, and brand assets.
- Standard full-width bottom navigation and navigation rail, floating toolbars and primary action surfaces, clean filled tonal surfaces with no decorative outlines or borders (filled fields, tonal segmented controls and chips, borderless cards), one radius scale (8/14/20/28/36dp), subtle shadow, and one primary action per screen. No glass, blur, or translucency. Keep the surface simple: rare options stay behind advanced disclosure.
- Prefer flat sections separated by spacing and dividers over nested cards. A surface should not contain another card unless it is a distinct selectable object.
- Bulk toolbars use symmetric rows with a fixed number of cells; disabled cells stay in place instead of collapsing the row.
- Loading states use skeletons that match the final row layout. Empty states use the shared EmptyState component.
- User-facing text belongs in `res/values/strings.xml`. Translations are separate files under `res/values-<locale>/strings.xml`; new locales also need an entry in `AppLanguage.supported`. Run `python3 scripts/check_translations.py` after string changes; see TRANSLATING.md.
