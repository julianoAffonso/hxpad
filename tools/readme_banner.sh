#!/bin/sh
# Draws docs/readme/banner-en.png, banner-pt.png and social-en.png from tools/readme_banner.html, with agent-browser.
#   tools/readme_banner.sh [english-pictures [portuguese-pictures]]     (default: docs/help/img and docs/ajuda/img)
# Each folder gives pc_routing_two (or pc_editor), tablet_editor and phone_editor, as .jpg (the help's) or .png (as drawn).
set -eu
root=$(cd "$(dirname "$0")/.." && pwd)
en=$(cd "${1:-$root/docs/help/img}" && pwd)
pt=$(cd "${2:-$root/docs/ajuda/img}" && pwd)
work=$(mktemp -d)
trap 'agent-browser --session hxpad-banner close >/dev/null 2>&1 || true; rm -rf "$work"' EXIT
cp "$root/tools/readme_banner.html" "$root/docs/logo.svg" "$work/"
for lang in en pt; do
  mkdir "$work/$lang"
  eval "from=\$$lang"
  for name in pc_routing_two pc_editor tablet_editor phone_editor; do
    # a .png goes in under the .jpg name the page asks for: the browser reads what is in the file, not its name
    for file in "$from/$name.jpg" "$from/$name.png"; do
      if [ -f "$file" ]; then cp "$file" "$work/$lang/$name.jpg"; break; fi
    done
  done
done
draw() { # hash width height file
  ab="agent-browser --session hxpad-banner"
  $ab open about:blank >/dev/null
  $ab set viewport "$2" "$3" >/dev/null
  $ab open "file://$work/readme_banner.html#$1" >/dev/null
  $ab wait 1500 >/dev/null
  $ab screenshot "$4" >/dev/null
  echo "$4"
}
draw en 2560 1280 "$root/docs/readme/banner-en.png"
draw pt 2560 1280 "$root/docs/readme/banner-pt.png"
draw en-social 1280 640 "$root/docs/readme/social-en.png"
