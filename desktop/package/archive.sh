#!/bin/sh
# Puts the program Compose made into what people download (a Mac's zip, to open by hand) and what the program updates itself from
# (a tar.gz on both; Windows takes its zip for both), and Linux's .deb (linux/deb.sh). Run after `./gradlew :desktop:createDistributable`.
#   usage: archive.sh mac|linux|windows ARCH        ARCH: arm64 or x64
# The files land in desktop/build/dist, by the names the release "desktop" has them.
set -eu
os=${1:?usage: archive.sh mac|linux ARCH}
arch=${2:?usage: archive.sh mac|linux ARCH}
here=$(cd "$(dirname "$0")" && pwd)
build=$here/../build
name=hxpad-desktop-$os-$arch
rm -rf "${build:?}/stage" "${build:?}/dist"
mkdir -p "$build/stage/$name" "$build/dist"
case "$os" in
mac)
    ditto --norsrc --noextattr --noqtn "$build/compose/binaries/main/app/HXpad.app" "$build/stage/$name/HXpad.app"
    ditto -c -k --norsrc --noextattr --noqtn --keepParent "$build/stage/$name" "$build/dist/$name.zip"
    COPYFILE_DISABLE=1 tar --no-xattrs -C "$build/stage" -czf "$build/dist/$name.tar.gz" "$name"
    ;;
linux)
    cp -R "$build/compose/binaries/main/app/HXpad" "$build/stage/$name/hxpad"
    cp "$here/../../bridge/package/linux/60-hxpad-bridge.rules" "$here/linux/install.sh" "$here/icons/hxpad.png" "$build/stage/$name/"
    tar -C "$build/stage" -czf "$build/dist/$name.tar.gz" "$name"
    sh "$here/linux/deb.sh" "$arch"
    ;;
windows)
    cp -R "$build/compose/binaries/main/app/HXpad" "$build/stage/$name/HXpad"
    (cd "$build/stage" && 7z a -tzip "$build/dist/$name.zip" "$name" > /dev/null)
    ;;
*) echo "unknown system $os" >&2; exit 2 ;;
esac
ls -l "$build/dist"
