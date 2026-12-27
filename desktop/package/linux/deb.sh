#!/bin/sh
# The .deb of HXpad for computers, from the program Compose made: run by archive.sh, on Linux (dpkg-deb). It lives beside the
# hxpad-bridge package: no file of one is a file of the other (the udev rule, the same text, has a name and a place of its own).
#   usage: deb.sh ARCH        ARCH: arm64 or x64
set -eu
arch=${1:?usage: deb.sh ARCH}
case "$arch" in x64) debian=amd64 ;; arm64) debian=arm64 ;; *) echo "unknown processor $arch" >&2; exit 2 ;; esac
here=$(cd "$(dirname "$0")" && pwd)
build=$here/../../build
app=$build/compose/binaries/main/app/HXpad
version=$(sed -n 's/^java-options=-Dhxpad\.version=//p' "$app/lib/app/HXpad.cfg")
[ -n "$version" ] || { echo "the program says no version" >&2; exit 1; }
root=$build/stage/deb
rm -rf "${root:?}"
mkdir -p "$root/DEBIAN" "$root/opt" "$root/usr/bin" "$root/usr/share/applications" "$root/usr/share/icons/hicolor/512x512/apps" "$root/usr/lib/udev/rules.d"
cp -R "$app" "$root/opt/hxpad"
# the program does not replace a copy the system's packages own (Update.kt)
: > "$root/opt/hxpad/installed-by-deb"
ln -s /opt/hxpad/bin/HXpad "$root/usr/bin/hxpad"
sh "$here/install.sh" --entry /opt/hxpad/bin/HXpad hxpad | grep -v '^# written by' > "$root/usr/share/applications/hxpad.desktop"
cp "$here/../icons/hxpad.png" "$root/usr/share/icons/hicolor/512x512/apps/hxpad.png"
cp "$here/../../../bridge/package/linux/60-hxpad-bridge.rules" "$root/usr/lib/udev/rules.d/60-hxpad-desktop.rules"
cat > "$root/DEBIAN/control" <<CONTROL
Package: hxpad
Version: $version
Architecture: $debian
Maintainer: HXpad <noreply@hxpad.app.br>
Section: sound
Priority: optional
Installed-Size: $(du -sk "$root/opt" | cut -f1)
Depends: libusb-1.0-0, avahi-utils, xdg-utils, zlib1g, libasound2t64 | libasound2, libfontconfig1, libgl1, libegl1, libx11-6, libxext6, libxi6, libxrender1, libxtst6
Homepage: https://hxpad.app.br
Description: Editor for the HX Stomp
 Edits an HX Stomp on this computer's USB port, or on another computer of the network.
CONTROL
# the udev rule is read again, and a unit already plugged in takes it
cat > "$root/DEBIAN/postinst" <<'SCRIPT'
#!/bin/sh
set -e
if [ "$1" = configure ]; then
    getent group plugdev >/dev/null || addgroup --system plugdev || true
    if command -v udevadm >/dev/null 2>&1; then udevadm control --reload || true; udevadm trigger --subsystem-match=usb --attr-match=idVendor=0e41 || true; fi
    if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database -q /usr/share/applications || true; fi
fi
exit 0
SCRIPT
cat > "$root/DEBIAN/postrm" <<'SCRIPT'
#!/bin/sh
set -e
if [ "$1" = remove ] || [ "$1" = purge ]; then
    if command -v udevadm >/dev/null 2>&1; then udevadm control --reload || true; fi
    if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database -q /usr/share/applications || true; fi
fi
exit 0
SCRIPT
chmod -R u+rwX,go+rX,go-w "$root"
chmod 755 "$root/DEBIAN/postinst" "$root/DEBIAN/postrm"
mkdir -p "$build/dist"
dpkg-deb --root-owner-group --build "$root" "$build/dist/hxpad-desktop-linux-$arch.deb"
