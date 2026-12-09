# Translations

Prism TV Launcher's menus come in 11 languages: English, German (`de`), Spanish (`es`), French (`fr`), Italian (`it`),
Brazilian Portuguese (`pt-BR`, also used for Portugal), Vietnamese (`vi`), Japanese (`ja`), Korean (`ko`),
Simplified Chinese (`zh-Hans`) and Traditional Chinese (`zh-Hant`, also used for Hong Kong and Macau).
Translations are free in both editions.

Settings › Appearance › Language picks one. **Automatic** (the default) uses the first of the TV's own languages
that Prism TV Launcher speaks, and English when it speaks none of them. Changing it redraws everything at once, with no
restart. The choice is kept in the `prism_language` preferences (`language`: `""` for Automatic, or a tag).

Prism Keyboard's word list, predictions and letters stay English; keyboard languages are their own setting.

## How it works

The code keeps its English. Each language is one file, `app/src/main/assets/i18n/<tag>.json`, that maps each
English string to that language's words. `i18n/I18n.kt` loads the chosen file and looks text up as it's drawn:

- **`PText`** passes everything it shows through `I18n.tr`, so a plain English string in a settings row, a
  dialog or a banner is translated without any change to the code that made it.
- **`raw = true`** on a `PText` shows the text as it is. Use it for anything that isn't Prism TV Launcher's own words: app
  names, titles, notification text, profile and folder names, the clock, what someone typed, and language names.
- **`I18n.f("%d Hidden", n)`** for text built from parts. The English template (with `%s`, `%d`, `%.1f`, or
  `%1$s` / `%2$s` where a language needs the parts in another order) is the key, so a template is looked up
  before it's filled. Don't build sentences with `"$n Hidden"` or by joining pieces: there's nothing to look up.
- **`I18n.tr("colour", "Clear")`** where the same English means two things: the file has the key
  `colour::Clear` for the see-through colour, and `Clear` for the button that empties something.
- Lines made of parts joined with `" · "` are translated part by part, so a name in one stays as it is.
- Text that's already been translated passes through unchanged, so translating twice is harmless.
- The Play edition's wording (`Edition.text`, `Edition.shellIntro`) has its own entries, since it's different
  English.

Search matches a setting by its translated name or its English one, ignoring accents.

Android's own labels for Prism TV Launcher (the accessibility service, notification access, the keyboard) are ordinary
resources: `app/src/main/res/values-<language>/strings.xml`, with the Play edition's accessibility description in
`app/src/play/res/values-<language>/`. The accessibility service's label must match the name Prism TV Launcher's menus use
for it (a unit test checks).

## Adding or changing English text

1. Write the English in the code as usual (through `PText`, or `I18n.f` for a template).
2. Add the same English as a key to **every** file in `assets/i18n/`, with each language's words. Keep `%s`,
   `%d`, `%.1f`, `%%` and `%1$s` exactly as they are, keep `\n` line breaks, and keep names that aren't translated:
   Prism TV Launcher, Prism Pro, Prism Glass, Liquid Glass, Top Shelf, Prism Aerials, Shizuku, ATV Connect, Downloader,
   Google TV, Google Play. Don't add tvOS, Liquid Glass or Apple where the English doesn't have them (the Play
   edition avoids them).
3. A string that isn't in a file yet simply shows in English, so nothing breaks while a translation is missing.

`I18nTest` checks that every language has the same keys, that each translation keeps its `%` parts (and
formats without an error), that no translation adds Apple's names, and that the Play edition's wording is
translated too.

## Finding text that's still English

On a TV with a test build:

```
adb shell dumpsys activity com.prismtv.launcher/.MainActivity i18n ja
```

switches Prism TV Launcher to Japanese (or `de`, `vi`… or `auto` for Automatic) and prints the language, how many strings
it has, and the English drawn since then that had no translation. Open the screens to check, then run it again
without a tag to see the list. App names and titles show up there too; those are meant to stay as they are.

## Adding a language

1. Add it to `I18n.Languages` (tag and its own name for itself), and to `I18n.match` if Android names it
   differently (as `pt-PT` → `pt-BR`, or `zh-HK` → `zh-Hant`).
2. Copy `de.json` to `<tag>.json` and translate every value.
3. Add `res/values-<qualifier>/strings.xml` in `main` and `play`, as for the others.
4. Check the screens with the `dumpsys` line above, especially for longer words in buttons and rows.

Likely next languages for a wider Play audience: Russian, Polish, Turkish, Dutch, Indonesian and Thai.
