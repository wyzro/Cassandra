# Translating Cassandra

Cassandra keeps every translation in its own file, so translating does not require touching code.

## Files

- English (source): `app/src/main/res/values/strings.xml`
- Indonesian: `app/src/main/res/values-in/strings.xml`
- New language: copy the English file to `app/src/main/res/values-<locale>/strings.xml`, for example `values-es` for Spanish or `values-pt-rBR` for Brazilian Portuguese.

## How to translate

1. Copy `app/src/main/res/values/strings.xml` to your locale folder.
2. Translate only the text inside each `<string>` element. Keep the `name` attribute unchanged.
3. Keep format placeholders exactly as they are, for example `%1$s` and `%1$d`. They are replaced with values at runtime. A literal percent sign is written `%%`.
4. Escape apostrophes as `\'` and ampersands as `&amp;`.
5. You may translate a subset. Missing strings fall back to English automatically.
6. Add your language tag to `AppLanguage.supported` in `core/domain/src/main/java/com/wyzro/cassandra/core/util/AppLanguage.kt` so it appears in Settings. Use the same tag as the folder suffix, for example `"es"` or `"pt-BR"`. The picker shows the language name in that language automatically.
7. Run `python3 scripts/check_translations.py` to check duplicate keys, unknown keys, and placeholder mismatches.
8. Open a pull request with your locale file and the one-line picker entry.

## Notes

- Keep labels short and direct so they fit compact controls and large font scales.
- Brand and format names stay as they are: YouTube, SoundCloud, Bilibili, NicoNico, MP3, MP4, Wi-Fi.
- User-facing text, including advanced options, lives in `strings.xml`. A small number of proper names and format examples stay in English.
