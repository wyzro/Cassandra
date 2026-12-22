# Translating Cassandra

Cassandra keeps every translation in its own file, so translating does not require touching code.

## Files

- English (source): `app/src/main/res/values/strings.xml`
- Indonesian: `app/src/main/res/values-in/strings.xml`
- New language: copy the English file to `app/src/main/res/values-<locale>/strings.xml`, for example `values-es` for Spanish or `values-pt-rBR` for Brazilian Portuguese.

## How to translate

1. Copy `app/src/main/res/values/strings.xml` to your locale folder.
2. Translate only the text inside each `<string>` element. Keep the `name` attribute unchanged.
3. Keep format placeholders exactly as they are, for example `%1$s` and `%1$d`. They are replaced with values at runtime.
4. Escape apostrophes as `\'` and ampersands as `&amp;`.
5. You may translate a subset. Missing strings fall back to English automatically.
6. Open a pull request with only your locale file changed.

## Notes

- Keep labels short. Buttons and chips use fixed grid cells, so long text gets clipped.
- Brand and format names stay as they are: YouTube, SoundCloud, Bilibili, NicoNico, MP3, MP4, Wi-Fi.
- Some advanced settings screens still contain English text in code. Those strings will move to `strings.xml` over time; translate what is in the file today.
