# Translating HXpad

**English** · [Português (Brasil)](TRANSLATING.pt-BR.md)

HXpad is made by a musician for musicians. If you play and speak another language, your translation puts the app on
more pedalboards. No coding needed for most of it: it's one text file.

## How to
1. Copy `app/src/main/res/values/strings.xml` (English, the base) to `app/src/main/res/values-<code>/strings.xml`.
   The code is the language's: `es` (Spanish), `fr` (French), `de` (German). For a variant, `es-rMX`, `fr-rCA`.
2. Translate only the text between the tags. Leave `name="…"`, `%1$s` and `%1$d` (a preset name, a number…) and `\n`
   (line break) as they are, and the marks that lay a message out: `! ` and `✓ ` before a title, `• ` before an item,
   `→ ` before what to do. You can leave `app_name` out: the app's name is the same everywhere.
3. Open a pull request. The Android app follows the device's language, so the translation shows as soon as it's in a version.

The computer version and the Bridge are only in English and Portuguese today. Another language needs code there too.

The file has to be complete to go in: the Check refuses a translation with a text missing, with a text the base
doesn't have, or with a `%1$s` lost (`python3 -I tools/translations_check.py` says which). Half done is still welcome:
open the pull request as a draft and someone else can pick up where you stopped.

No GitHub? Open an issue with the file attached and we'll put it in place.

## What stays in English
- **Effect names** (the amps, pedals and cabs) and **each effect's own knob names** (Drive, Mix, Threshold…) stay in
  English in every language, on purpose: they are what the unit's screen, HX Edit and every manual and forum call them.
  They come from the unit and from `app/src/main/assets/catalog.json`, and are not translated.
- **Names:** HXpad, HX Stomp, HX Edit, HXtra, TONE3000, NAM, Command Center.

## The unit's own texts (`labels.json`)
The names of the effect categories, of the Global Settings and of their options are not in `strings.xml`. The unit
writes them short and in English ("SnpshtUp", "Authentc"), and `app/src/main/assets/labels.json` gives each one its
full text: the `"en"` section in English and the `"pt"` section in Brazilian Portuguese, each as
`"the unit's text": "the text shown"`. A text with no entry shows as the unit has it.

Today the app reads only those two sections: `"pt"` when the device is in Portuguese, `"en"` for every other language.
So a new language gets all of `strings.xml` translated, and these names stay in English until the app learns to read a
third section. That takes a small change in `shared/src/main/kotlin/br/app/hxpad/Labels.kt`, not just a file. If you want
them translated too, add a section with your language's code to `labels.json` (copy `"pt"` and translate the right-hand
side only) and say so in the pull request; if you code, make the change in `Labels.kt` in the same pull request.

## How to write
Think of a bandmate explaining at rehearsal, not a manual.

- **Short sentences.** One idea each. Use a period instead of colons, dashes or brackets.
- **Everyday words.** "Delete", not "permanently remove". Keep the words musicians already use: preset, snapshot,
  footswitch, bypass, IR, DSP.
- **Talk to the person.** "You", plain, no "please" and no "the user".
- **Buttons start with a verb** and have one to three words: "Save", "Try again", "Check for updates".
- **Explanations in two sentences at most.** If it needs more, the text is trying to do too much.
- **No ad talk** ("amazing", "powerful", "experience").

## Brazilian Portuguese
The app's Portuguese is **pt-BR** (`values-pt-rBR`). No "ecrã", "telemóvel" or "utilizador". European Portuguese
would be another translation, in `values-pt-rPT`.
