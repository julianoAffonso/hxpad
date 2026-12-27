#!/bin/sh
# The packaged program takes a newer one from this computer and puts it in its own place: the real program, from the archive
# archive.sh just made, in a temporary folder, with no USB and a home of its own. It keeps the old one over a damaged download.
#   usage: test-update.sh mac|linux ARCH        needs a screen (xvfb-run on Linux), python3, curl and java
set -eu
os=${1:?usage: test-update.sh mac|linux ARCH}
arch=${2:?usage: test-update.sh mac|linux ARCH}
here=$(cd "$(dirname "$0")" && pwd)
work=$(cd "$(mktemp -d "${TMPDIR:-/tmp}/hxpad-desktop-test.XXXXXX")" && pwd -P)
port=8798
web=
unset SSH_CONNECTION SSH_CLIENT SSH_TTY
pids() { ps -axo pid=,command= | grep -F "$work/apps" | grep -v grep | awk '{print $1}'; }
end() { for p in $web $(pids); do kill "$p" 2>/dev/null || true; done; sleep 1; rm -rf "${work:?}"; }
trap end EXIT
fail() { echo "FAILED: $*" >&2; exit 1; }

name=hxpad-desktop-$os-$arch
if [ "$os" = mac ]; then app=HXpad.app; inside=Contents/MacOS/HXpad; cfg=Contents/app/HXpad.cfg; jars=Contents/app
else app=hxpad; inside=bin/HXpad; cfg=lib/app/HXpad.cfg; jars=lib/app; fi
mkdir -p "$work/web" "$work/apps" "$work/home"

# a copy of the package that says another version, and leaves alone the unit and the person's own settings
made() {
    mkdir -p "$work/$1"; tar -xzf "$here/../build/dist/$name.tar.gz" -C "$work/$1"
    f="$work/$1/$name/$app/$cfg"
    sed -e "s/-Dhxpad.version=.*/-Dhxpad.version=$2/" -e "s|^\[JavaOptions\]|[JavaOptions]\njava-options=-Dhxpad.home=$work/home\njava-options=-Dhxpad.nousb=1|" "$f" > "$work/cfg" 
    cat "$work/cfg" > "$f"
    if [ "$os" = mac ]; then codesign --force --sign - "$work/$1/$name/$app" 2>/dev/null; fi
}
made old 0.1.1; made new 0.1.99999
mv "$work/old/$name/$app" "$work/apps/$app"
place=$work/apps/$app
tar -C "$work/new" -czf "$work/web/$name.tar.gz" "$name"
sums() { (cd "$work/web" && if command -v sha256sum >/dev/null 2>&1; then sha256sum -- *.gz; else shasum -a 256 -- *.gz; fi > SHA256SUMS.txt); }
sums
(cd "$work/web" && exec python3 -m http.server $port --bind 127.0.0.1) > "$work/web.log" 2>&1 & web=$!
for _ in 1 2 3 4 5 6 7 8 9 10; do curl -fs -m 2 -o /dev/null http://127.0.0.1:$port/SHA256SUMS.txt && break; sleep 0.5; done
[ "$("$place/$inside" --version)" = 0.1.1 ] || fail "the program does not say its version"
"$place/$inside" --check-libusb || fail "no libusb"
cp -R "$place/$jars" "$work/jars"
ask() { java -Dhxpad.home="$work/home" -cp "$work/jars/*" "$here/Update.java" "$place/$inside" "$1" 0.1.1 "$arch" http://127.0.0.1:$port; }

# a Mac opens a program with a window only for who is at its screen: `open` asks that one's session, also over SSH
if [ "$os" = mac ]; then open -n --stdout "$work/log" --stderr "$work/log" "$place"; else "$place/$inside" > "$work/log" 2>&1 & fi
sleep 6; old=$(pids); [ -n "$old" ] || { cat "$work/log"; fail "the program did not open"; }
sed 's/^......../00000000/' "$work/web/SHA256SUMS.txt" > "$work/bad" && mv "$work/bad" "$work/web/SHA256SUMS.txt"
# where the launcher is two processes (its own and Java's), the update waits for the first, and both are ended
first=${old%%[!0-9]*}
if ask $first; then fail "a damaged download was taken"; fi
[ "$("$place/$inside" --version)" = 0.1.1 ] && [ ! -e "$work/apps/.hxpad-update" ] || fail "a damaged download changed something"
sums
ask $first || fail "the update"
sleep 1; [ "$("$place/$inside" --version)" = 0.1.1 ] || fail "the program was replaced while it ran"
kill $old
now=
for _ in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do now=$(pids); [ -n "$now" ] && [ ! -e "$work/apps/.hxpad-update" ] && break; sleep 0.5; done
[ -n "$now" ] || fail "the new program did not open"
sleep 5; [ -n "$(pids)" ] || fail "the new program did not stay open"
[ "$("$place/$inside" --version)" = 0.1.99999 ] || fail "the program was not replaced"
[ ! -e "$work/apps/.hxpad-update" ] || fail "something was left beside it"
echo "the program updated itself on $os $arch, and kept the old one over a damaged download"
