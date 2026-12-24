# Texts that the site and the apps share

`domain.<lang>.json` holds the care vocabulary, `checks.<lang>.json` the questions and the advice of the plant check. The
languages are Dutch (`nl`, written first), English (`en`), French (`fr`) and German (`de`). The site's own texts are in
`apps/web/src/lib/i18n/`, the Android app's in `apps/android/app/src/main/res/values*/`.

- A new or changed text goes into all four languages in the same change. The tests compare the keys and the parameters.
- "Red je plant" is a name: it stays the same in every language.
- French says *tu* and German says *du*. A plant is *elle* and *sie*. French has a non-breaking space before `? ! : ;` and
  inside « ».
- `{plant}` in `checks.<lang>.json` is the name as it stands in a sentence. In Dutch and English the text says "your" itself.
  In French and German that word depends on the gender of the name, so it is **part of `{plant}`**: "ton pothos", "ta misère",
  "deine Monstera", "dein Efeu". So `{plant}` never starts a sentence there, never follows "ton" or "dein", and in German it is
  always the subject. The names and their genders are in `data/curated/plants.tsv`.
- The plant check's texts are also part of `plant.db`: installed apps get a changed text with the next data release.
