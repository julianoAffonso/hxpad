#!/bin/sh
# Puts the app image jpackage made into the archives people download (a Mac's zip to open by hand and a tar.gz that
# docs/bridge.sh installs from a terminal; Linux's tar.gz serves both). Run after `./gradlew :bridge:jpackageBridge`.
#   usage: archive.sh mac|linux ARCH        ARCH: arm64 or x64
# The file lands in bridge/build/jpackage/dist. (Windows does the same in the workflow, with PowerShell.)
set -eu
os=${1:?usage: archive.sh mac|linux ARCH}
arch=${2:?usage: archive.sh mac|linux ARCH}
here=$(cd "$(dirname "$0")" && pwd)
build=$here/../build/jpackage
version=0.1.$(git -C "$here" rev-list --count HEAD)
name=hxpad-bridge-$version-$os-$arch
rm -rf "$build/stage" "$build/dist"
mkdir -p "$build/stage/$name" "$build/dist"
cp "$here/README.txt" "$build/stage/$name/"
case "$os" in
mac)
    cp -R "$build/out/HXpad Bridge.app" "$build/stage/$name/"
    ditto -c -k --norsrc --noextattr --noqtn --keepParent "$build/stage/$name" "$build/dist/$name.zip"
    COPYFILE_DISABLE=1 tar --no-xattrs -C "$build/stage" -czf "$build/dist/$name.tar.gz" "$name"
    ;;
linux)
    cp -R "$build/out/hxpad-bridge" "$build/stage/$name/"
    cp "$here/linux/60-hxpad-bridge.rules" "$build/stage/$name/"
    tar -C "$build/stage" -czf "$build/dist/$name.tar.gz" "$name"
    ;;
*) echo "unknown system $os" >&2; exit 2 ;;
esac
ls -l "$build/dist"
