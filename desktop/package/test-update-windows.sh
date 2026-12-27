#!/bin/bash
# test-update.sh for Windows (Git Bash on the runner): the packaged program takes a newer one from this computer and puts it in
# its own folder, and keeps the old one over a damaged download. It runs on Windows only and has not run yet.
#   usage: test-update-windows.sh
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
work=$(mktemp -d "${TMPDIR:-/tmp}/hxpad-desktop-test.XXXXXX")
port=8798
web=
end() { [ -z "$web" ] || kill "$web" 2>/dev/null || true; taskkill //F //IM HXpad.exe > /dev/null 2>&1 || true; sleep 1; rm -rf "${work:?}" || true; }
trap end EXIT
fail() { echo "FAILED: $*" >&2; exit 1; }

name=hxpad-desktop-windows-x64
mkdir -p "$work/web" "$work/apps" "$work/home"
home=$(cygpath -m "$work/home")

# a copy of the package that says another version, and leaves alone the unit and the person's own settings
made() {
    mkdir -p "$work/$1"; 7z x -y -o"$work/$1" "$here/../build/dist/$name.zip" > /dev/null
    f="$work/$1/$name/HXpad/app/HXpad.cfg"
    sed -e "s/-Dhxpad.version=[^\r]*/-Dhxpad.version=$2/" -e "s|^\[JavaOptions\]|&\njava-options=-Dhxpad.home=$home\njava-options=-Dhxpad.nousb=1|" "$f" > "$work/cfg"
    cat "$work/cfg" > "$f"
}
made old 0.1.1; made new 0.1.99999
mv "$work/old/$name/HXpad" "$work/apps/HXpad"
place=$work/apps/HXpad
(cd "$work/new" && 7z a -tzip "$work/web/$name.zip" "$name" > /dev/null)
sums() { (cd "$work/web" && sha256sum -- *.zip > SHA256SUMS.txt); }
sums
(cd "$work/web" && exec python -m http.server $port --bind 127.0.0.1) > "$work/web.log" 2>&1 & web=$!
for _ in 1 2 3 4 5 6 7 8 9 10; do curl -fs -m 2 -o /dev/null http://127.0.0.1:$port/SHA256SUMS.txt && break; sleep 0.5; done
[ "$("$place/HXpad.exe" --version | tr -d '\r')" = 0.1.1 ] || fail "the program does not say its version"
cp -R "$place/app" "$work/jars"
ask() { java -Dhxpad.home="$home" -cp "$(cygpath -w "$work/jars")\\*" "$(cygpath -w "$here/Update.java")" "$(cygpath -w "$place/HXpad.exe")" "$1" 0.1.1 x64 http://127.0.0.1:$port; }
running() { tasklist //FI "IMAGENAME eq HXpad.exe" //NH | grep -c HXpad.exe || true; }

"$place/HXpad.exe" > "$work/log" 2>&1 &
sleep 10; [ "$(running)" != 0 ] || { cat "$work/log"; fail "the program did not open"; }
old=$(powershell.exe -NoProfile -Command "(Get-Process HXpad | Sort-Object StartTime | Select-Object -First 1).Id" | tr -d '\r')
sed 's/^......../00000000/' "$work/web/SHA256SUMS.txt" > "$work/bad" && mv "$work/bad" "$work/web/SHA256SUMS.txt"
if ask "$old"; then fail "a damaged download was taken"; fi
[ "$("$place/HXpad.exe" --version | tr -d '\r')" = 0.1.1 ] && [ ! -e "$work/apps/.HXpad-update" ] || fail "a damaged download changed something"
sums
ask "$old" || fail "the update"
sleep 1; [ "$("$place/HXpad.exe" --version | tr -d '\r')" = 0.1.1 ] || fail "the program was replaced while it ran"
# only the old program and what it started: the copy that waits to swap is an HXpad.exe too
taskkill //F //T //PID "$old" > /dev/null
for _ in $(seq 1 40); do [ ! -e "$work/apps/.HXpad-update" ] && [ "$(running)" != 0 ] && break; sleep 1; done
[ "$(running)" != 0 ] || fail "the new program did not open"
[ "$("$place/HXpad.exe" --version | tr -d '\r')" = 0.1.99999 ] || fail "the program was not replaced"
[ ! -e "$work/apps/.HXpad-update" ] || fail "something was left beside it"
echo "the program updated itself on Windows, and kept the old one over a damaged download"
