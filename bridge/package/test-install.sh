#!/bin/sh
# Tries docs/bridge.sh with made-up packages (the program is a shell script that says a version), in a temporary HOME, for
# macOS and Linux on both processors, whatever computer this runs on. Needs curl; nothing outside the temporary folder is
# touched, and nothing is downloaded from the internet (file:// addresses). Each try has a folder of its own, all inside the
# temporary one, which is removed at the end.
set -eu
here=$(cd "$(dirname "$0")" && pwd)
script=$here/../../docs/bridge.sh
work=$(mktemp -d "${TMPDIR:-/tmp}/hxpad-install-test.XXXXXX")
trap 'rm -rf "${work:?}"' EXIT
checks=0
homes=0

fail() { echo "FAILED: $*" >&2; cat "$work/out" >&2 2>/dev/null || true; exit 1; }
check() { checks=$((checks + 1)); "$@" || fail "$*"; }
says() { grep -qF -- "$1" "$work/out"; }
new_home() { homes=$((homes + 1)); home=$work/home$homes; mkdir -p "$home"; }
files() { find "$home" -type f; }

sha() { if command -v sha256sum >/dev/null 2>&1; then sha256sum "$@"; else shasum -a 256 "$@"; fi; }

# the release: one archive per system and processor, and their sums
mkdir -p "$work/release" "$work/stubs"
for arch in x64 arm64; do
    for os in mac linux; do
        d=$work/build/$os-$arch/hxpad-bridge-0.1.1-$os-$arch
        if [ $os = mac ]; then
            bin="$d/HXpad Bridge.app/Contents/MacOS/HXpad Bridge"
            mkdir -p "$d/HXpad Bridge.app/Contents/app"
            : > "$d/HXpad Bridge.app/Contents/app/bridge.jar"
        else bin=$d/hxpad-bridge/bin/hxpad-bridge; fi
        mkdir -p "$(dirname "$bin")"
        printf '#!/bin/sh\necho "HXpad Bridge 0.1.1 %s-%s $*"\n' $os $arch > "$bin"
        chmod 755 "$bin"
        [ $os = mac ] || echo '# rules' > "$d/60-hxpad-bridge.rules"
        tar -C "$work/build/$os-$arch" -czf "$work/release/hxpad-bridge-$os-$arch.tar.gz" "hxpad-bridge-0.1.1-$os-$arch"
    done
done
(cd "$work/release" && sha hxpad-bridge-* > SHA256SUMS.txt)

# uname and friends answer for the system being tried
cat > "$work/stubs/uname" <<'STUB'
#!/bin/sh
case "$1" in -s) echo "$FAKE_OS" ;; -m) echo "$FAKE_ARCH" ;; esac
STUB
printf '#!/bin/sh\necho 64\n' > "$work/stubs/getconf"
printf '#!/bin/sh\necho "ldd (GNU libc) 2.39"\n' > "$work/stubs/ldd"
printf '#!/bin/sh\necho 0\n' > "$work/stubs/sysctl"
chmod 755 "$work/stubs"/*

# the script, read from the standard input as `curl … | sh` does: system, processor, arguments...
run() {
    system=$1 cpu=$2
    shift 2
    env -i HOME="$home" PATH="$work/stubs:$PATH" TMPDIR="$work" LANG="${LANG_TRIED:-C}" FAKE_OS="$system" FAKE_ARCH="$cpu" \
        HXPAD_BRIDGE_URL="file://$work/release" sh -s -- "$@" < "${FROM:-$script}" > "$work/out" 2>&1
}

for pair in "Darwin arm64 mac-arm64" "Darwin x86_64 mac-x64" "Linux x86_64 linux-x64" "Linux aarch64 linux-arm64"; do
    # shellcheck disable=SC2086
    set -- $pair
    new_home
    check run "$1" "$2"
    check says "HXpad Bridge 0.1.1 $3"
    check test -x "$home/.local/bin/hxpad-bridge"
    check test "$("$home/.local/bin/hxpad-bridge" --terminal)" = "HXpad Bridge 0.1.1 $3 --terminal"
    check run "$1" "$2"                                  # again, over itself
    if [ "$1" = Linux ]; then
        check test -f "$home/.local/share/applications/hxpad-bridge.desktop"
        check test -f "$home/.local/share/hxpad-bridge/60-hxpad-bridge.rules"
        mkdir -p "$home/.config/autostart"
        echo "Exec=$home/.local/share/hxpad-bridge/bin/hxpad-bridge" > "$home/.config/autostart/hxpad-bridge.desktop"
    fi
    mkdir -p "$home/.config/hxpad"; echo kept > "$home/.config/hxpad/bridge-code"
    check run "$1" "$2" --uninstall
    check test "$(files)" = "$home/.config/hxpad/bridge-code"
done

# someone else's command is left alone
new_home
mkdir -p "$home/.local/bin"; echo mine > "$home/.local/bin/hxpad-bridge"
if run Linux x86_64; then fail "another program's file was replaced"; fi
check test "$(cat "$home/.local/bin/hxpad-bridge")" = mine
check run Linux x86_64 --uninstall
check test "$(cat "$home/.local/bin/hxpad-bridge")" = mine

# and someone else's folder where the program would go
new_home
mkdir -p "$home/.local/share/hxpad-bridge"; echo mine > "$home/.local/share/hxpad-bridge/notes"
if run Linux x86_64; then fail "another folder was replaced"; fi
check run Linux x86_64 --uninstall
check test "$(files)" = "$home/.local/share/hxpad-bridge/notes"

# other systems are turned away, in the system's language
new_home
if run Linux armv7l; then fail "a 32-bit processor was taken"; fi
if (LANG_TRIED=pt_BR.UTF-8; run MINGW64_NT x86_64); then fail "Windows was taken"; fi
check says "Windows tem pacote"

# a script cut anywhere before its last line does nothing
new_home
lines=$(wc -l < "$script")
for n in 20 60 110 $((lines - 1)); do
    head -n "$n" "$script" > "$work/cut.sh"
    (FROM=$work/cut.sh; run Linux x86_64) || true    # in a subshell: a POSIX sh keeps what is set before a function
    check test -z "$(files)"
done

# a download that is not what was published installs nothing
new_home
echo more >> "$work/release/hxpad-bridge-linux-x64.tar.gz"
if run Linux x86_64; then fail "a changed package was installed"; fi
check says "SHA-256"
check test -z "$(files)"
echo "docs/bridge.sh: $checks checks passed"
