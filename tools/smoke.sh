#!/bin/bash
# A walk through the app on a real tablet with the HX Stomp on its USB port, checking what the unit gives back at each step.
# It edits only the edit buffer of one preset, which must be an empty one, and discards every change at the end: nothing is
# saved on the unit. The same rule one layer down, with no tablet, is tools/unit-check.sh: core against the unit from a computer,
# every command the app sends. Usage:
#   tools/smoke.sh <adb serial> <tablet model, as ro.product.model says> <number of an empty preset>
# The tablet is named twice on purpose: the serial says where, the model says what, and a device that is not the one meant
# is left alone (an adb address is reused by whatever answers there).
set -u
SERIAL=${1:?adb serial}; MODEL=${2:?tablet model}; SLOT=${3:?number of an empty preset}
export ANDROID_SERIAL=$SERIAL
APP=br.app.hxpad
pass=0; failed=()

got=$(adb shell getprop ro.product.model | tr -d '\r')
[ "$got" = "$MODEL" ] || { echo "the device at $SERIAL is \"$got\", not \"$MODEL\": nothing done"; exit 2; }

dump() { adb shell uiautomator dump /sdcard/hxpad-ui.xml >/dev/null 2>&1; adb shell cat /sdcard/hxpad-ui.xml; }
texts() { dump | python3 -c "
import sys,re,html
print('|'.join(html.unescape(x) for x in re.findall(r'text=\"([^\"]+)\"',sys.stdin.read())))"; }
# at <attribute> <exact value>: the centre of the first node that has it
at() { dump | python3 -c "
import sys,re,html
for m in re.finditer(r'<node [^>]*?'+sys.argv[1]+r'=\"([^\"]*)\"[^>]*?bounds=\"\[(\d+),(\d+)\]\[(\d+),(\d+)\]\"',sys.stdin.read()):
    if html.unescape(m.group(1))==sys.argv[2]:
        a,b,c,d=map(int,m.groups()[1:]); print((a+c)//2,(b+d)//2); break
" "$1" "$2"; }
tap() { local xy; xy=$(at text "$1"); [ -z "$xy" ] && { echo "    no \"$1\" on the screen"; return 1; }; adb shell input tap $xy; sleep "${2:-3}"; }
icon() { local xy; xy=$(at content-desc "$1"); [ -z "$xy" ] && { echo "    no icon \"$1\""; return 1; }; adb shell input tap $xy; sleep "${2:-3}"; }
hold() { local xy; xy=$(at text "$1"); [ -z "$xy" ] && return 1; adb shell input swipe $xy $xy 900; sleep 2; }
# check <what is being checked> <text that must be on the screen>
check() { if texts | tr '|' '\n' | sed 's/^ *//;s/ *$//' | grep -qxF -- "$2"; then pass=$((pass+1)); echo "  ok    $1"; else failed+=("$1"); echo "  FAIL  $1 (no \"$2\")"; fi; }
absent() { if texts | tr '|' '\n' | sed 's/^ *//;s/ *$//' | grep -qxF -- "$2"; then failed+=("$1"); echo "  FAIL  $1 (\"$2\" still there)"; else pass=$((pass+1)); echo "  ok    $1"; fi; }
discard() { icon "Desfazer" 2 >/dev/null && tap "Desfazer" 7 >/dev/null; }

adb shell am force-stop $APP; adb shell am start -n $APP/.MainActivity >/dev/null; sleep 14
start=$(texts | cut -d'|' -f1 | tr -d ' ')
echo "connected, on preset $start; testing on $SLOT"
[ -z "$start" ] && { echo "the app shows no preset: is the unit on the tablet's USB port?"; exit 2; }

tap "▾" 3; tap "$(printf %03d "$SLOT")" 8
check "the test preset is loaded" "$(printf %03d "$SLOT")"
if texts | grep -q "Toque num bloco" && [ "$(texts | tr '|' '\n' | grep -c '^ *+ *$')" = 16 ]; then echo "  ok    it is empty"; pass=$((pass+1))
else echo "preset $SLOT is not empty: nothing done"; tap "▾" 3; tap "$(printf %03d "$start")" 8; exit 2; fi

echo "blocks"
tap "+" 3; tap "Distorção" 2; tap "Alpaca Rouge  ·  Mono" 8
check "a block is added" "Alpaca Rouge"
check "its values come back" "Drive"

echo "footswitch"
tap "FS –" 9; tap "FS1" 9
check "the block's on/off goes to FS1" "FS1"
tap "FS1" 9; tap "Nenhum footswitch" 9
check "and leaves it" "FS –"

echo "held footswitch"
if tap "FS –" 12 && tap "FS6  (FS1)" 10; then
  check "the block is turned on and off by a held footswitch" "FS –  ·  FS6"
  tap "FS –  ·  FS6" 12; tap "Nada" 10
  check "and no longer" "FS –"
else echo "  skip  this firmware has no held footswitches, or FS1's hold is not FS6"; adb shell input keyevent KEYCODE_BACK; sleep 2; fi

echo "controllers"
tap "Drive" 3; tap "EXP 1" 2; tap "OK" 9
check "a value goes to the expression pedal" "EXP 1"
tap "Drive" 3; tap "Nada" 2; tap "OK" 9
absent "and leaves it" "EXP 1"

echo "two rows, split and merge"
adb shell input tap $(at text "+" | awk '{print $1+140, $2+130}'); sleep 3
tap "Delay" 2; tap "Adriatic Delay  ·  Mono" 9
check "a block goes on the second row" "Adriatic Delay"
tap "S" 3; check "the split opens" "Split  ·  Y"
tap "Crossover" 9; check "the split changes kind" "Split  ·  Crossover"
tap "M" 3; check "the merge opens" "Mixer"

echo "snapshots"
tap "SNAPSHOT 1" 2; check "the selected snapshot has its menu" "Copiar"
tap "Renomear" 3; adb shell input text "Limpo"; sleep 1; tap "OK" 9
check "a snapshot takes a name" "Limpo"

echo "command center"
tap "⋮" 2; tap "Command Center" 10; tap "1" 3; tap "MIDI CC" 2; tap "OK" 9
check "an instant command is kept" "MIDI CC"
tap "FS1" 3; tap "Snapshot" 2; tap "OK" 10
check "a footswitch's command is kept" "Snapshot"
adb shell input keyevent KEYCODE_BACK; sleep 3
tap "Alpaca Rouge" 3; tap "FS –" 12
check "and the unit made the footswitch's own node for it" "·  Snapshot"
tap "Cancelar" 2

echo "leaving"
discard
if [ "$(texts | tr '|' '\n' | grep -c '^ *+ *$')" = 16 ]; then pass=$((pass+1)); echo "  ok    every change is discarded"; else failed+=("discard"); echo "  FAIL  the preset is not empty after the discard"; fi
tap "▾" 3; tap "$(printf %03d "$start")" 8
check "back on the preset it started on" "$start"
adb shell rm -f /sdcard/hxpad-ui.xml

echo; echo "$pass passed, ${#failed[@]} failed"; for f in "${failed[@]:-}"; do [ -n "$f" ] && echo "  failed: $f"; done
[ ${#failed[@]} -eq 0 ]
