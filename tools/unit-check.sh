#!/bin/bash
# Every way the app talks to the unit, walked on a real HX Stomp from this computer (libusb), by the cable and then through a
# bridge on the loopback. Where tools/smoke.sh drives the app on a tablet, this drives core, the code under the app.
#
# It works only in the edit buffer of one preset, which must be an empty one, and loads another preset after each part: it
# never saves, never writes a stored preset, an IR or a Global Setting. Before and after, it reads the unit's state (the
# loaded preset, every Global Setting and, given a backup folder, every stored preset against it) and compares.
#
#   tools/unit-check.sh SLOT [options]
#     --backup DIR        a folder of NNN.hxp files to compare every stored preset with, before and after (desk audit)
#     --whole N,N,…       stored presets to write whole into the test preset's edit buffer (they are not saved anywhere)
#     --no-bridge         the cable only
#     --idle SECONDS      how long the three streams are held with nothing to say, through the bridge (300)
#     --buildinfo         also ask the build info (0x50) at the very end: a firmware without it refuses, and the unit is
#                         switched off and on after it
#     --out DIR           where the outputs go (a new folder under build/unit-check)
#   HX_POWER_CYCLE        a command that switches the unit off, waits ten seconds at least, and switches it on. With it a
#                         refusal is followed by a power cycle and the next part; without it a refusal ends the script.
#   HX_LOCK               a directory taken with mkdir while the unit is in use, for a unit several programs share.
set -u
cd "$(dirname "$0")/.."
SLOT=${1:?number of an empty preset}; shift
BACKUP=""; WHOLE=""; BRIDGE=1; IDLE=300; BUILDINFO=0; OUT=""
while [ $# -gt 0 ]; do case "$1" in
  --backup) BACKUP=$2; shift 2;; --whole) WHOLE=$2; shift 2;; --no-bridge) BRIDGE=0; shift;; --idle) IDLE=$2; shift 2;;
  --buildinfo) BUILDINFO=1; shift;; --out) OUT=$2; shift 2;; *) echo "what is \"$1\"?"; exit 2;; esac; done
OUT=${OUT:-build/unit-check/$(date +%Y%m%d-%H%M%S)}; mkdir -p "$OUT"
PORT=42461

./gradlew -q :desk:installDist || exit 2
DESK=desk/build/install/desk/bin/desk
say() { echo; echo "== $*"; }

if [ -n "${HX_LOCK:-}" ]; then
  mkdir "$HX_LOCK" 2>/dev/null || { echo "the unit is in use: $(cat "$HX_LOCK/who" 2>/dev/null)"; exit 4; }
  echo "hxpad tools/unit-check.sh, edit buffer of preset $SLOT only; started $(date)" > "$HX_LOCK/who"
fi
bridge_pid=""
finish() { [ -n "$bridge_pid" ] && kill "$bridge_pid" 2>/dev/null; [ -n "${HX_LOCK:-}" ] && rm -r "$HX_LOCK"; }
trap finish EXIT

cycle() {
  [ -n "${HX_POWER_CYCLE:-}" ] || { echo "no HX_POWER_CYCLE: switch the unit off and on by hand, then run again"; exit 3; }
  echo "   switching the unit off and on"; $HX_POWER_CYCLE >/dev/null 2>&1
  for _ in $(seq 30); do sleep 2; $DESK status >/dev/null 2>&1 && return 0; done
  echo "the unit did not come back"; exit 3
}

state() {   # state NAME: what the unit holds, into files
  $DESK status > "$OUT/status-$1.txt" 2>&1; head -1 "$OUT/status-$1.txt"
  $DESK globals > "$OUT/globals-$1.txt" 2>&1; echo "$(grep -c . "$OUT/globals-$1.txt") Global Settings read"
  [ -n "$BACKUP" ] && { $DESK audit "$BACKUP" > "$OUT/audit-$1.txt" 2>&1; tail -1 "$OUT/audit-$1.txt"; }
}

# walk NAME [arguments of desk check]: the walk, going on after a refusal with the part after it
walk() {
  local name=$1; shift; local from=""; local code
  while :; do
    $DESK check "$SLOT" "$@" $from 2>&1 | tee -a "$OUT/$name.txt"; code=${PIPESTATUS[0]}
    [ "$code" = 3 ] || return "$code"
    local next; next=$(grep "^stopped: switch" "$OUT/$name.txt" | tail -1 | grep -o -- "--from [a-z]*")
    cycle
    [ -n "$next" ] || return 3
    from=$next
  done
}

say "before"; state before
[ -n "$BACKUP" ] && grep -q "^no backup files" "$OUT/audit-before.txt" && { echo "nothing done: --backup needs a folder of NNN.hxp files"; exit 2; }
failed=0

say "by the cable"
if [ -n "$WHOLE" ]; then walk cable --whole "$WHOLE"; else walk cable; fi || failed=1
$DESK rt 100 2>&1 | tee "$OUT/rt-cable.txt"

if [ "$BRIDGE" = 1 ]; then
  say "through a bridge on the loopback (not announced, 127.0.0.1 only, a pairing code of its own)"
  export XDG_CONFIG_HOME="$PWD/$OUT/bridge-config"
  $DESK bridge --bind 127.0.0.1 --no-announce --port $PORT --new-code > "$OUT/bridge.txt" 2>&1 &
  bridge_pid=$!
  for _ in $(seq 20); do nc -z 127.0.0.1 $PORT 2>/dev/null && break; sleep 0.5; done
  CODE=$(cat "$XDG_CONFIG_HOME/hxpad/bridge-code")
  via=(--bridge "127.0.0.1:$PORT" --code "$CODE")
  $DESK rt 100 "${via[@]}" 2>&1 | tee "$OUT/rt-bridge.txt"
  walk bridge --parts read,block,footswitch,controllers,whole "${via[@]}" || failed=1
  $DESK idle "$IDLE" "${via[@]}" 2>&1 | tee "$OUT/idle-bridge.txt" || failed=1
  kill "$bridge_pid" 2>/dev/null; wait "$bridge_pid" 2>/dev/null; bridge_pid=""
  rm -rf "$XDG_CONFIG_HOME"; unset XDG_CONFIG_HOME
  grep -E "connected|left|gone|ms" "$OUT/bridge.txt" | tail -12
fi

if [ "$BUILDINFO" = 1 ]; then
  say "build info (0x50), last"
  $DESK check "$SLOT" --parts buildinfo 2>&1 | tee "$OUT/buildinfo.txt"
  grep -q "refused" "$OUT/buildinfo.txt" && cycle
fi

say "after"; state after
if diff -q "$OUT/globals-before.txt" "$OUT/globals-after.txt" >/dev/null; then echo "the Global Settings are as they were"; else echo "GLOBAL SETTINGS DIFFER:"; diff "$OUT/globals-before.txt" "$OUT/globals-after.txt"; failed=1; fi
[ "$(head -1 "$OUT/status-before.txt")" = "$(head -1 "$OUT/status-after.txt")" ] && echo "the unit is on the preset it was on" || { echo "THE UNIT IS ON ANOTHER PRESET"; failed=1; }
[ -n "$BACKUP" ] && { [ "$(tail -1 "$OUT/audit-before.txt")" = "$(tail -1 "$OUT/audit-after.txt")" ] && echo "the stored presets compare as before" || { echo "THE STORED PRESETS COMPARE DIFFERENTLY"; failed=1; }; }
echo "outputs in $OUT"
exit $failed
