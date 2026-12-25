# Contributing

Thanks for helping improve Cassandra.

## Development

- Use JDK 21 and Android SDK Platform 37.1 with Build Tools 36.0.0.
- Build: `./gradlew assembleDebug`
- Unit tests: `./gradlew testDebugUnitTest`
- Lint: `./gradlew lintDebug`
- Translations: `python3 scripts/check_translations.py`
- Keep API 24 compatibility and guard newer platform APIs at runtime.
- Keep layouts adaptive across compact, medium, expanded, landscape, and large-font configurations.
- Follow the project architecture, security, and design standards in [AGENTS.md](AGENTS.md).
- English is required for code, comments, documentation, commits, issues, and pull requests. Translations belong only in `app/src/main/res/values-<locale>/strings.xml`.
- Keep credentials and signed media URLs out of logs and diagnostic output.

## Pull requests

- Use Conventional Commits in English, for example `feat: add playlist download queue`.
- Keep each pull request focused on one change.
- Describe what changed, how it was tested, and anything that still needs device testing.
- UI changes should include screenshots when possible.

## Translations

Translations are welcome. See [TRANSLATING.md](TRANSLATING.md) for the string file and language picker steps.

## Code of conduct

See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
