#!/usr/bin/env bash
# The help, from the app as it is now: draws its screens (HelpPictures.kt: a tablet and a phone, in Portuguese and in English,
# with no device and no unit), the computer version's (desktop's HelpScreens.kt, once in each language) and the Bridge's window and
# icons (its PicturesTest.kt), and builds docs/ajuda and docs/help with them. Run after a change to a screen, a text or tools/help_pages.py. On a Mac.
set -euo pipefail
cd "$(dirname "$0")/.."
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
./gradlew -q :app:testDebugUnitTest --tests '*HelpPictures' -PpicturesDir="$WORK" --rerun \
    :bridge:test --tests '*gui.PicturesTest' --rerun
for language in en pt; do
    ./gradlew -q :desktop:test --tests '*HelpScreens' -PpicturesDir="$WORK" -PpicturesLanguage="$language" --rerun
done
python3 -I tools/help_pages.py "$WORK/help"
python3 -I tools/help_check.py pages
