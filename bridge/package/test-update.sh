#!/bin/sh
# A packaged bridge replaces itself when an app asks: the real program, installed by docs/bridge.sh in a temporary HOME from the
# archive archive.sh just made, with the simulated unit; a made-up newer version is served from this computer. It is to come back
# by itself, as another copy, with the same pairing code; and to stay as it is when the download is damaged.
#   usage: test-update.sh mac|linux ARCH [OLD.tar.gz]        OLD: a published package, to update from what people have. Needs a screen (xvfb-run on Linux), python3, curl and java
set -eu
os=${1:?usage: test-update.sh mac|linux ARCH [OLD.tar.gz]}
arch=${2:?usage: test-update.sh mac|linux ARCH [OLD.tar.gz]}
old_package=${3:-}
here=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$(mktemp -d "${TMPDIR:-/tmp}/hxpad-update-test.XXXXXX")" && pwd -P)
port=4797
web=
pids() { ps -axo pid=,command= | grep -F "$work/home" | grep -F -- "--fake" | grep -v grep | awk '{print $1}'; }
end() { for p in $web $(pids); do kill "$p" 2>/dev/null || true; done; sleep 1; rm -rf "${work:?}"; }
trap end EXIT
fail() { echo "FAILED: $*" >&2; grep -vE '[0-9A-Z]{5}-[0-9A-Z]{5}' "$work/log" >&2 || true; exit 1; }

mkdir -p "$work/home" "$work/web"
cp "$here/../build/jpackage/dist/"*"-$os-$arch.tar.gz" "$work/web/hxpad-bridge-$os-$arch.tar.gz"
sums() { (cd "$work/web" && if command -v sha256sum >/dev/null 2>&1; then sha256sum ./*.gz; else shasum -a 256 ./*.gz; fi | sed 's|\./||' > SHA256SUMS.txt); }
new_package=$work/web/hxpad-bridge-$os-$arch.tar.gz
if [ -n "$old_package" ]; then mv "$new_package" "$work/new.tar.gz"; cp "$old_package" "$new_package"; fi
sums
echo '{"versionCode": 99999, "versionName": "0.1.99999", "notes": []}' > "$work/web/bridge-version.json"
(cd "$work/web" && exec python3 -m http.server 8797 --bind 127.0.0.1) > "$work/web.log" 2>&1 & web=$!
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20 21 22 23 24 25 26 27 28 29 30; do curl -fs -m 2 -o /dev/null http://127.0.0.1:8797/bridge-version.json && break; sleep 1; done
java=$(command -v java)
export HOME="$work/home" HXPAD_BRIDGE_URL=http://127.0.0.1:8797 JAVA_TOOL_OPTIONS="-Duser.home=$work/home"
unset XDG_DATA_HOME XDG_CONFIG_HOME
sh "$here/../../docs/bridge.sh" > /dev/null
if [ "$os" = mac ]; then place="$HOME/Applications/HXpad Bridge.app"; program="$place/Contents/MacOS/HXpad Bridge"; jars="$place/Contents/app"
else place=$HOME/.local/share/hxpad-bridge; program=$place/bin/hxpad-bridge; jars=$place/lib/app; fi
cp -R "$jars" "$work/jars"
was=$("$program" --version)
if [ -n "$old_package" ]; then mv "$work/new.tar.gz" "$new_package"; sums; fi
inode() { ls -di "$place" | awk '{print $1}'; }
ask() { "$java" -cp "$work/jars/*" "$here/AskUpdate.java" "$port" "$work/cfg/bridge-code" "$1"; }

"$program" --fake --bind 127.0.0.1 --port $port --no-announce --in-bar --config "$work/cfg" > "$work/log" 2>&1 &
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do [ -s "$work/cfg/bridge-code" ] && break; sleep 1; done
[ -s "$work/cfg/bridge-code" ] || fail "the bridge did not begin to serve within 20 s"
sleep 3
first=$(inode); old=$(pids)

sed 's/^......../00000000/' "$work/web/SHA256SUMS.txt" > "$work/bad" && mv "$work/bad" "$work/web/SHA256SUMS.txt"
ask refused || fail "a damaged download"
[ "$(inode)" = "$first" ] || fail "the program was replaced by a damaged download"
sums
ask done || fail "the update"
[ "$(inode)" != "$first" ] || fail "the program was not replaced"
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do kill -0 $old 2>/dev/null || break; sleep 1; done
! kill -0 $old 2>/dev/null || fail "the old program did not end"
ask answers || fail "the new program alone"
now=$(pids)
[ -n "$now" ] && [ "$now" != "$old" ] || fail "the old program is still the one that runs ($old, $now)"
is=$("$program" --version)
if [ -n "$old_package" ]; then
    [ "$is" != "$was" ] || fail "it says the old version still ($is)"
    # the last version says what took the Bridge's place, once, and goes on
    HXPAD_BRIDGE_URL=http://127.0.0.1:1 "$program" --terminal --fake --bind 127.0.0.1 --port 0 --no-announce --config "$work/cfg" > "$work/log" 2>&1 & p=$!
    for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do grep -q 'unit: simulated' "$work/log" && break; sleep 1; done
    kill "$p"; wait "$p" 2>/dev/null || true
    [ "$(grep -c 'https://hxpad.app.br/download/' "$work/log")" = 1 ] || fail "the last version's notice"
fi
echo "$was became $is: the bridge updated itself on $os $arch, and kept the old one over a damaged download"
