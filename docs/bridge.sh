#!/bin/sh
# HXpad Bridge became Remote control in HXpad for computers: https://hxpad.app.br/download/
# This still installs its last version, updates an older one and removes it.
#
# HXpad Bridge for macOS and Linux, installed from a terminal, under your home folder, without sudo.
#
#   curl -fsSL https://hxpad.app.br/bridge.sh | sh                       install or update
#   curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall     remove
#
# It downloads the package of your system from the "bridge" release of github.com/julianoAffonso/hxpad and checks it against
# the SHA-256 sums published there. Windows has its own package on that page.
#
# Everything is inside main(), called on the last line: a download cut in half runs nothing.
# HXPAD_BRIDGE_URL names another place to download from (the tests use it).

main() {
    set -eu
    base=${HXPAD_BRIDGE_URL:-https://github.com/julianoAffonso/hxpad/releases/download/bridge}
    lang=en
    case "${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}" in pt*) lang=pt ;; esac

    action=install
    for arg in "$@"; do
        case "$arg" in
        --uninstall) action=uninstall ;;
        --help | -h) say "usage: sh bridge.sh [--uninstall]" "uso: sh bridge.sh [--uninstall]"; return 0 ;;
        *) die "unknown option: $arg" "opção desconhecida: $arg" ;;
        esac
    done

    [ -n "${HOME:-}" ] && [ -d "$HOME" ] || die "HOME is not set to a folder" "HOME não aponta para uma pasta"
    case "$(uname -s)" in
    Darwin) os=mac ;;
    Linux) os=linux ;;
    *) die "this script is for macOS and Linux; Windows has its own package on the Bridge page" "este script é para macOS e Linux; o Windows tem pacote próprio na página da ponte" ;;
    esac

    data=${XDG_DATA_HOME:-$HOME/.local/share}
    command=$HOME/.local/bin/hxpad-bridge
    if [ "$os" = mac ]; then
        dest="$HOME/Applications/HXpad Bridge.app"
        program="$dest/Contents/MacOS/HXpad Bridge"
        autostart="$HOME/Library/LaunchAgents/br.app.hxpad.bridge.plist"
    else
        dest=$data/hxpad-bridge
        program=$dest/bin/hxpad-bridge
        autostart=${XDG_CONFIG_HOME:-$HOME/.config}/autostart/hxpad-bridge.desktop
    fi
    entry=$data/applications/hxpad-bridge.desktop

    tidy
    if [ "$action" = uninstall ]; then uninstall; else install_bridge; fi
}

say() { if [ "$lang" = pt ]; then printf '%s\n' "$2"; else printf '%s\n' "$1"; fi; }
die() { say "bridge: $1" "ponte: $2" >&2; exit 1; }

# whether a command of ours is at the place of the command: nothing of anybody else's is replaced or removed
ours() { [ -f "$command" ] && grep -q '^# hxpad-bridge, installed by bridge.sh$' "$command" 2>/dev/null; }

# whether the folder at the place of the program is this program, whole or cut in half: the same rule
program_there() {
    for f in Contents/app/bridge.jar "Contents/app/HXpad Bridge.cfg" "Contents/MacOS/HXpad Bridge" bin/hxpad-bridge lib/app/bridge.jar lib/app/hxpad-bridge.cfg; do
        if [ -f "$dest/$f" ]; then return 0; fi
    done
    return 1
}

# The new copy is made whole in a folder beside the program's place, so that taking the place is a rename. This says that such a
# folder is ours; the line after it is the process that made it.
made="hxpad-bridge, being installed by bridge.sh"

# what a run that was killed left behind: the program an install had set aside goes back to its place when that is empty, and
# what a removal had begun to delete is deleted
tidy() {
    for left in "$(dirname "$dest")"/.hxpad-bridge.*; do
        if [ ! -d "$left" ] || [ -L "$left" ] || [ ! -f "$left/made-by" ]; then continue; fi
        if [ "$(sed -n 1p "$left/made-by")" != "$made" ]; then continue; fi
        pid=$(sed -n 2p "$left/made-by")
        if [ -n "$pid" ] && kill -0 "$pid" 2>/dev/null; then continue; fi       # still at work
        if [ -e "$left/old" ] && [ ! -e "$dest" ]; then mv "$left/old" "$dest" || continue; fi
        rm -rf "${left:?}"
    done
}

# how every install ends. One that did not get to its end is undone: the old copy goes back, or nothing is left
settle() {
    code=$?
    trap '' INT TERM HUP
    set +e
    if [ -n "$stage" ]; then
        if [ "$finished" = no ] && [ "$moving" = yes ]; then
            if [ ! -e "$new" ] && [ -e "$dest" ]; then mv "$dest" "$stage/undone"; fi
            if [ -e "$stage/old" ]; then
                if [ -e "$dest" ] || ! mv "$stage/old" "$dest"; then
                    say "bridge: the copy that was there is in $stage/old" "ponte: a cópia que estava lá ficou em $stage/old" >&2
                    stage=
                fi
            elif [ ! -e "$dest" ]; then
                if ours; then rm -f "$command"; fi
                if [ -f "$entry" ] && grep -qF "$dest" "$entry"; then rm -f "$entry"; fi
            fi
        fi
        if [ -n "$stage" ]; then rm -rf "$stage"; fi
    fi
    rm -rf "${tmp:?}"
    exit "$code"
}

uninstall() {
    say "Quit the bridge first, if it is open." "Feche a ponte antes, se estiver aberta."
    if program_there; then
        # out of its place first, in one step, to a folder the next run knows as ours: cut part way, the rest is not in the way of
        # anything, and tidy takes it
        stage=$(mktemp -d "$(dirname "$dest")/.hxpad-bridge.XXXXXX")
        printf '%s\n%s\n' "$made" "$$" > "$stage/made-by"
        mv "$dest" "$stage/removed" || { rm -rf "${stage:?}"; die "could not remove $dest" "não deu para apagar $dest"; }
        rm -rf "${stage:?}/removed"
        rm -rf "${stage:?}"
        say "removed $dest" "apagado $dest"
    fi
    if ours; then rm -f "$command"; say "removed $command" "apagado $command"; fi
    # only what starts or lists this copy: another install (the .deb) may have its own
    for f in "$autostart" "$entry"; do
        if [ -f "$f" ] && grep -qF "$dest" "$f"; then rm -f "$f"; say "removed $f" "apagado $f"; fi
    done
    say "The pairing code stays in ${XDG_CONFIG_HOME:-$HOME/.config}/hxpad: delete that folder to forget it." \
        "O código de pareamento fica em ${XDG_CONFIG_HOME:-$HOME/.config}/hxpad: apague essa pasta para esquecê-lo."
}

install_bridge() {
    case "$(uname -m)" in
    x86_64 | amd64) arch=x64 ;;
    arm64 | aarch64) arch=arm64 ;;
    *) die "no package for this processor ($(uname -m)): x64 and arm64 only" "não há pacote para este processador ($(uname -m)): só x64 e arm64" ;;
    esac
    # a shell run through Rosetta says x64 on an Apple silicon Mac
    if [ "$os" = mac ] && [ "$(sysctl -n sysctl.proc_translated 2>/dev/null || true)" = 1 ]; then arch=arm64; fi
    if [ "$os" = linux ]; then
        if [ "$(getconf LONG_BIT 2>/dev/null || echo 64)" = 32 ]; then die "this system is 32-bit; the bridge needs a 64-bit one" "este sistema é de 32 bits; a ponte precisa de um de 64"; fi
        if ldd --version 2>&1 | grep -qi musl; then die "the package needs glibc; this system uses musl" "o pacote precisa de glibc; este sistema usa musl"; fi
    fi
    for tool in curl tar awk; do
        command -v "$tool" >/dev/null 2>&1 || die "$tool is missing" "falta o programa $tool"
    done
    if command -v sha256sum >/dev/null 2>&1; then sum="sha256sum"
    elif command -v shasum >/dev/null 2>&1; then sum="shasum -a 256"
    else die "no sha256sum or shasum to check the download" "não há sha256sum nem shasum para conferir o arquivo"; fi
    if [ -e "$command" ] && ! ours; then die "$command exists and was not made by this script" "$command já existe e não foi criado por este script"; fi
    if [ -e "$dest" ] && ! program_there; then die "$dest exists and is not the bridge" "$dest já existe e não é a ponte"; fi

    file=hxpad-bridge-$os-$arch.tar.gz
    tmp=$(mktemp -d "${TMPDIR:-/tmp}/hxpad-bridge.XXXXXX")
    stage='' finished=no moving=no
    trap settle EXIT
    trap 'exit 130' INT TERM HUP

    say "downloading $file" "baixando $file"
    # a connection that stands still is given up: a bridge that updates itself waits for this
    curl -fsSL --connect-timeout 20 --speed-limit 1024 --speed-time 60 --max-time 1800 -o "$tmp/$file" "$base/$file" || die "could not download $base/$file" "não deu para baixar $base/$file"
    curl -fsSL --connect-timeout 20 --speed-limit 1024 --speed-time 60 --max-time 1800 -o "$tmp/SHA256SUMS.txt" "$base/SHA256SUMS.txt" || die "could not download the SHA-256 sums" "não deu para baixar as somas SHA-256"
    want=$(awk -v f="$file" '$2 == f || $2 == "*" f { print $1; exit }' "$tmp/SHA256SUMS.txt")
    [ -n "$want" ] || die "no published sum for $file" "não há soma publicada para $file"
    got=$($sum "$tmp/$file" | awk '{ print $1 }')
    [ "$want" = "$got" ] || die "the download does not match the published SHA-256: nothing was installed" "o arquivo baixado não confere com o SHA-256 publicado: nada foi instalado"

    mkdir -p "$(dirname "$dest")" "$(dirname "$command")"
    stage=$(mktemp -d "$(dirname "$dest")/.hxpad-bridge.XXXXXX")
    printf '%s\n%s\n' "$made" "$$" > "$stage/made-by"
    mkdir "$stage/unpacked"
    tar -xzf "$tmp/$file" -C "$stage/unpacked"
    if [ "$os" = mac ]; then new=$(find "$stage/unpacked" -maxdepth 2 -type d -name 'HXpad Bridge.app' | head -n 1)
    else new=$(find "$stage/unpacked" -maxdepth 2 -type d -name hxpad-bridge | head -n 1); fi
    [ -n "$new" ] || die "the package does not hold the program" "o pacote não traz o programa"
    if [ "$os" = linux ]; then cp "$(dirname "$new")/60-hxpad-bridge.rules" "$new/"; fi
    # tried before it takes the place of what is there
    if [ "$os" = mac ]; then tried="$new/Contents/MacOS/HXpad Bridge"; else tried=$new/bin/hxpad-bridge; fi
    version=$("$tried" --version) || die "the program does not run on this computer" "o programa não roda neste computador"

    moving=yes
    if [ -e "$dest" ]; then mv "$dest" "$stage/old"; fi
    if [ -e "$dest" ]; then die "$dest was put there meanwhile" "$dest foi criado nesse meio-tempo"; fi     # mv would go inside it
    mv "$new" "$dest"
    printf '#!/bin/sh\n# hxpad-bridge, installed by bridge.sh\nexec "%s" "$@"\n' "$program" > "$stage/command"
    chmod 755 "$stage/command"
    mv -f "$stage/command" "$command"
    if [ "$os" = linux ]; then
        mkdir -p "$(dirname "$entry")"
        printf '[Desktop Entry]\nType=Application\nName=HXpad Bridge\nExec="%s"\nIcon=%s\nTerminal=false\nCategories=Audio;AudioVideo;\n' \
            "$program" "$dest/lib/app/linux/hxpad-bridge.png" > "$stage/entry"
        mv -f "$stage/entry" "$entry"
    fi
    finished=yes

    say "installed $version in $dest" "instalado: $version em $dest"
    say "and the command $command" "e o comando $command"
    if [ -e "$stage/old" ]; then
        say "If the bridge is open, it is still the old version: quit it and open it again (not while it installs a firmware)." \
            "Se a ponte estiver aberta, ela ainda é a versão antiga: feche e abra de novo (não durante a instalação de um firmware)."
    fi
    echo
    say "This is the last version of HXpad Bridge. It keeps working, and it became Remote control in HXpad for computers:" \
        "Esta é a última versão do HXpad Bridge. Ela continua funcionando, e virou o Controle remoto do HXpad para computadores:"
    echo "  https://hxpad.app.br/download/"
    echo
    name=hxpad-bridge
    case ":${PATH:-}:" in *":$HOME/.local/bin:"*) ;; *) name=$command ;; esac
    say "To start it:" "Para abrir:"
    if [ "$os" = mac ]; then
        echo "  open \"$dest\""
    else
        echo "  $name"
    fi
    say "In the terminal only:  $name --terminal" "Só no terminal:  $name --terminal"
    say "To remove it:  curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall" \
        "Para remover:  curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall"
    if [ "$os" = linux ]; then linux_needs; fi
}

# what a Linux computer may still need, which only an administrator can do: it is said, not done
linux_needs() {
    if ! { ldconfig -p 2>/dev/null || /sbin/ldconfig -p 2>/dev/null; } | grep -q 'libusb-1\.0'; then
        echo
        say "libusb is missing. Install it, for example:  sudo apt install libusb-1.0-0" "Falta a libusb. Instale, por exemplo:  sudo apt install libusb-1.0-0"
    fi
    if [ ! -f /etc/udev/rules.d/60-hxpad-bridge.rules ]; then
        echo
        say "So that your user may open the HX Stomp, run once, then unplug it and plug it in again:" \
            "Para o seu usuário poder abrir o HX Stomp, rode uma vez, depois desligue e ligue o cabo:"
        echo "  sudo cp \"$dest/60-hxpad-bridge.rules\" /etc/udev/rules.d/ && sudo udevadm control --reload && sudo udevadm trigger"
    fi
    if ! command -v avahi-publish-service >/dev/null 2>&1; then
        echo
        say "For the app to find the bridge by itself:  sudo apt install avahi-utils" "Para o app achar a ponte sozinho:  sudo apt install avahi-utils"
    fi
}

main "$@"
