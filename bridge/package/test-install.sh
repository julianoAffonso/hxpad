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
        MV_AT="${CUT_AT:-}" MV_DO="${CUT_DO:-}" MV_COUNT="$work/count" RM_CUT="${RM_AT:-}" HXPAD_BRIDGE_URL="${URL_TRIED:-file://$work/release}" sh -s -- "$@" < "${FROM:-$script}" > "$work/out" 2>&1
}

for pair in "Darwin arm64 mac-arm64" "Darwin x86_64 mac-x64" "Linux x86_64 linux-x64" "Linux aarch64 linux-arm64"; do
    # shellcheck disable=SC2086
    set -- $pair
    new_home
    check run "$1" "$2"
    check says "HXpad Bridge 0.1.1 $3"
    check test -x "$home/.local/bin/hxpad-bridge"
    check test "$("$home/.local/bin/hxpad-bridge" --terminal)" = "HXpad Bridge 0.1.1 $3 --terminal"
    check says "https://hxpad.app.br/download/"           # what took its place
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

# an update cut short at any of its moves, by a failure or by a signal, leaves the program that was there; a first install, nothing
cat > "$work/stubs/mv" <<'STUB'
#!/bin/sh
if [ -n "${MV_AT:-}" ]; then
    n=$(($(cat "$MV_COUNT" 2>/dev/null || echo 0) + 1)); echo "$n" > "$MV_COUNT"
    if [ "$n" = "$MV_AT" ]; then [ "$MV_DO" = fail ] || kill -s "$MV_DO" "$PPID"; exit 1; fi
fi
exec /bin/mv "$@"
STUB
chmod 755 "$work/stubs/mv"
leftovers() { find "$home" -name '.hxpad-bridge.*' | grep -q .; }
older() { grep -q '^# older$' "$program"; }
for system in Linux Darwin; do
    if [ $system = Linux ]; then place=.local/share/hxpad-bridge inside=bin/hxpad-bridge moves="1 2 3 4"
    else place="Applications/HXpad Bridge.app" inside="Contents/MacOS/HXpad Bridge" moves="1 2 3"; fi
    for how in fail TERM HUP KILL; do
        for at in $moves; do
            new_home; program="$home/$place/$inside"
            check run $system x86_64
            echo '# older' >> "$program"
            rm -f "$work/count"
            if (CUT_AT=$at CUT_DO=$how; run $system x86_64); then fail "an update cut at move $at ($how) said it was done"; fi
            if [ $how = KILL ]; then
                # nothing could be put back then: the next run does it first, though it gets no further than the download
                check leftovers
                if (URL_TRIED=file://$work/nowhere; run $system x86_64); then fail "installed from nowhere"; fi
                check test -x "$program"
                [ "$at" -gt 2 ] || check older
            else check older; fi
            check test "$("$home/.local/bin/hxpad-bridge")" = "$("$program")"
            if leftovers; then fail "left behind: $system, move $at, $how"; fi
            check run $system x86_64
            if older; then fail "not updated after an update that was cut ($system, $at, $how)"; fi
            if leftovers; then fail "left behind by an update: $system"; fi

            [ $how != KILL ] || continue
            [ "$at" != "${moves##* }" ] || continue         # a first install has one move less
            new_home; rm -f "$work/count"
            if (CUT_AT=$at CUT_DO=$how; run $system x86_64); then fail "an install cut at move $at ($how) said it was done"; fi
            check test -z "$(files)"
        done
    done
done

# what looks like a leftover and was not made by the script is left alone, by an install and by a removal
new_home
mkdir -p "$home/.local/share/.hxpad-bridge.notes/old" "$home/elsewhere/old"
echo mine > "$home/.local/share/.hxpad-bridge.notes/old/x"; echo mine > "$home/elsewhere/old/x"
printf 'hxpad-bridge, being installed by bridge.sh\n1\n' > "$home/elsewhere/made-by"
ln -s "$home/elsewhere" "$home/.local/share/.hxpad-bridge.link"
check run Linux x86_64
check run Linux x86_64 --uninstall
check test "$(cat "$home/.local/share/.hxpad-bridge.notes/old/x" "$home/elsewhere/old/x" | grep -c mine)" = 2

# a copy that an earlier version of the script left cut in half is the bridge too, not somebody else's folder
new_home
mkdir -p "$home/.local/share/hxpad-bridge/lib/app"; : > "$home/.local/share/hxpad-bridge/lib/app/bridge.jar"
check run Linux x86_64
check test -x "$home/.local/share/hxpad-bridge/bin/hxpad-bridge"
rm "$work/stubs/mv"

# a removal killed part way, with the files that tell the program gone and the rest there: the next one ends it, and an install goes on
cat > "$work/stubs/rm" <<'STUB'
#!/bin/sh
if [ -n "${RM_CUT:-}" ]; then
    for last in "$@"; do :; done
    if [ -n "$(find "$last" -name cut-here 2>/dev/null)" ]; then
        find "$last" -type f ! -name cut-here -exec /bin/rm -f {} +
        kill -s "$RM_CUT" "$PPID"; exit 1
    fi
fi
exec /bin/rm "$@"
STUB
chmod 755 "$work/stubs/rm"
for system in Linux Darwin; do
    if [ $system = Linux ]; then program=.local/share/hxpad-bridge; else program="Applications/HXpad Bridge.app"; fi
    for how in KILL TERM; do
        for then in --uninstall ""; do
            new_home
            check run $system x86_64
            : > "$home/$program/cut-here"
            if (RM_AT=$how; run $system x86_64 --uninstall); then fail "a removal that was cut ($system, $how) said it was done"; fi
            # shellcheck disable=SC2086
            check run $system x86_64 $then
            if [ -n "$then" ]; then check test -z "$(files)"; else check test -x "$home/.local/bin/hxpad-bridge"; fi
            if leftovers; then fail "left behind by a removal: $system, $how"; fi
        done
    done
done
rm "$work/stubs/rm"

# an update says that the copy that is open is the old one still; a first install has none
new_home
check run Linux x86_64
if says "quit it and open it again"; then fail "a first install speaks of a bridge that is open"; fi
check run Linux x86_64
check says "quit it and open it again"
(LANG_TRIED=pt_BR.UTF-8; run Darwin arm64; run Darwin arm64) || fail "an update in Portuguese"
check says "feche e abra de novo"
check says "virou o Controle remoto"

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
