# Translations waiting for the translations layer

`colour-material-sliders.json` holds the 10 languages for the strings added by Settings › Appearance's Colour,
Material and Material Colour sliders. The translations layer (PR 28) isn't on `main` yet, so whichever of the two
merges second copies each language's entries into `app/src/main/assets/i18n/<tag>.json` and deletes this folder.

When wiring them:
- The slider's last Material Colour stop is "Clear" the colour: draw it with `I18n.tr("colour", "Clear")`
  (key `colour::Clear`), not plain "Clear" (the button that empties something).
- The preview's "9:41" and "Prism TV" are `raw = true`.
