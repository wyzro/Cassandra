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
- Follow the design system notes in [AGENTS.md](AGENTS.md): 4dp spacing scale, equal grid cells, flat sections instead of nested cards.
- Source code and technical text use professional English. Avoid comments unless they explain a non-obvious technical decision.
- Never log cookies, authorization headers, proxy credentials, PO tokens, or signed media URLs.

## Pull requests

- Use Conventional Commits in English, for example `feat: add playlist download queue`.
- Keep each pull request focused on one change.
- Describe what changed, how it was tested, and anything that still needs device testing.
- UI changes should include screenshots when possible.

## Translations

Translations are welcome. See [TRANSLATING.md](TRANSLATING.md) for the string file and language picker steps.

## Code of conduct

See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
