#!/bin/sh
# Tries both Linux packages that archive.sh made, on a test machine (GitHub's): it installs and removes the .deb with sudo, so it
# is not for a computer somebody uses. No unit is there or looked for. Needs a screen (xvfb-run), x11-utils, desktop-file-utils,
# xdg-utils, gio (libglib2.0-bin), and the Bridge's .deb in bridge/build/jpackage/out to install beside.
#   usage: test-linux.sh ARCH VERSION
set -eu
arch=${1:?usage: test-linux.sh ARCH VERSION}
version=${2:?usage: test-linux.sh ARCH VERSION}
here=$(cd "$(dirname "$0")" && pwd)
dist=$here/../../build/dist
work=$(mktemp -d "${TMPDIR:-/tmp}/hxpad-linux-test.XXXXXX")
# a folder whose name a menu entry has to quote
hard="$work/a \$home"
# the user's own folder has a plain name: Ubuntu's xdg-mime (xdg-utils 1.1.3) finds nothing under one with a space, whatever the program
home="$work/home"
mkdir -p "$hard" "$home"
running=
end() { [ -z "$running" ] || kill "$running" 2>/dev/null || true; rm -rf "${work:?}"; }
trap end EXIT
fail() { echo "FAILED: $*" >&2; cat "$work/log" >&2 2>/dev/null || true; exit 1; }
until_says() { n=0; until "$@" >/dev/null 2>&1; do n=$((n + 1)); [ $n -lt 100 ] || return 1; sleep 0.2; done; }

# opens the program ($1), waits for its window; a second launch ends; a link opened by the menu entry ($2), as a browser's is,
# reaches the one that runs, its Exec line read by the system's own reader
tried() {
    : > "$work/log"
    JAVA_TOOL_OPTIONS="-Dhxpad.home=$work/settings -Dhxpad.nousb=1" "$1" > "$work/log" 2>&1 & running=$!
    until_says sh -c 'xwininfo -root -tree | grep -q br-app-hxpad-desktop-MainKt' || { xwininfo -root -tree >> "$work/log" 2>&1; fail "no window of the class the menu entry names"; }
    JAVA_TOOL_OPTIONS="-Dhxpad.home=$work/settings -Dhxpad.nousb=1" timeout 30 "$1" > "$work/second" 2>&1 || fail "a second launch did not end: $(cat "$work/second")"
    JAVA_TOOL_OPTIONS="-Dhxpad.home=$work/settings -Dhxpad.nousb=1" gio launch "$2" 'hxpad://bridge?a=test' || fail "the menu entry does not start the program"
    until_says grep -q 'a link came: hxpad://bridge' "$work/log" || fail "the link did not reach the program that runs"
    kill -0 "$running" || fail "the program did not stay open"
    kill "$running"; wait "$running" 2>/dev/null || true; running=
}
# the program ($1) where there is no screen: it says so and names the option, and with it serves (a simulated unit, in this test's own
# folder) until a Ctrl-C, that the program sees as a signal and ends in order
screenless() {
    options="-Dhxpad.home=$work/terminal -Dhxpad.nousb=1"
    status=0
    env -u DISPLAY -u WAYLAND_DISPLAY JAVA_TOOL_OPTIONS="$options" timeout 60 "$1" > "$work/log" 2>&1 || status=$?
    [ "$status" = 1 ] && grep -q -e --remote-control "$work/log" || fail "with no display it ended with $status and did not name the option"
    status=0
    env -u DISPLAY -u WAYLAND_DISPLAY JAVA_TOOL_OPTIONS="$options" timeout --preserve-status -k 20 -s INT 25 "$1" --remote-control --fake \
        --bind 127.0.0.1 --hide-code --no-announce --no-update-check > "$work/log" 2>&1 || status=$?
    grep -q '^ *Address .*127\.0\.0\.1' "$work/log" || fail "the remote control in the terminal did not serve"
    [ "$status" = 130 ] && grep -q ' stopped$' "$work/log" || fail "a Ctrl-C ended the remote control in the terminal with $status"
}
handler() { XDG_CURRENT_DESKTOP=X-Generic xdg-mime query default x-scheme-handler/hxpad; }

# the .tar.gz, installed for one user and taken away
tar -xzf "$dist/hxpad-desktop-linux-$arch.tar.gz" -C "$hard"
folder="$hard/hxpad-desktop-linux-$arch"
(export HOME="$home"; unset XDG_DATA_HOME; sh "$folder/install.sh") || fail "install.sh"
entry="$home/.local/share/applications/hxpad.desktop"
desktop-file-validate "$entry" || fail "the menu entry"
[ "$(export HOME="$home"; unset XDG_DATA_HOME; handler)" = hxpad.desktop ] || fail "the link handler of the .tar.gz"
tried "$folder/hxpad/bin/HXpad" "$entry"
screenless "$folder/hxpad/bin/HXpad"
(export HOME="$home"; unset XDG_DATA_HOME; sh "$folder/install.sh" --uninstall)
[ ! -e "$entry" ] || fail "the menu entry was left"

# the .deb, beside the Bridge's
bridge=$(ls "$here"/../../../bridge/build/jpackage/out/*.deb)
sudo apt-get install -y "$bridge" "$dist/hxpad-desktop-linux-$arch.deb"
desktop-file-validate /usr/share/applications/hxpad.desktop || fail "the .deb's menu entry"
[ "$(hxpad --version)" = "$version" ] || fail "the installed program does not say $version"
hxpad --check-libusb || fail "no libusb"
[ "$(export HOME="$home"; unset XDG_DATA_HOME; handler)" = hxpad.desktop ] || fail "the link handler of the .deb"
tried /usr/bin/hxpad /usr/share/applications/hxpad.desktop
screenless /usr/bin/hxpad
sudo apt-get remove -y hxpad
for left in /opt/hxpad /usr/bin/hxpad /usr/share/applications/hxpad.desktop /usr/share/icons/hicolor/512x512/apps/hxpad.png /usr/lib/udev/rules.d/60-hxpad-desktop.rules; do
    [ ! -e "$left" ] && [ ! -L "$left" ] || fail "left after removal: $left"
done
[ -f /etc/udev/rules.d/60-hxpad-bridge.rules ] && [ -x /opt/hxpad-bridge/bin/hxpad-bridge ] || fail "the Bridge lost something"
sudo apt-get remove -y hxpad-bridge
echo "both Linux packages of $version on $arch installed, opened, took a link, served with no screen and were removed"
