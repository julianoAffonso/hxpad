#!/bin/sh
# HXpad from the .tar.gz, for one user, without sudo: an entry in the menu, which is also what hands a hxpad: link (TONE3000's
# sign-in, a bridge's) to the program. The program stays in the folder it was unpacked in, where it goes on updating itself.
#
#   sh install.sh               add the entry (again after moving the folder)
#   sh install.sh --uninstall   take it away
#   sh install.sh --entry PROGRAM ICON   print the entry, and nothing else (deb.sh)
#
# Everything is inside main(), called on the last line: a script cut in half runs nothing.
main() {
    set -eu
    lang=en
    case "${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}" in pt*) lang=pt ;; esac
    case "${1:-}" in
    --entry) entry_of "$2" "$3"; return 0 ;;
    '' | --uninstall) ;;
    *) die "usage: sh install.sh [--uninstall]" "uso: sh install.sh [--uninstall]" ;;
    esac
    here=$(cd "$(dirname "$0")" && pwd -P)
    program=$here/hxpad/bin/HXpad
    [ -n "${HOME:-}" ] && [ -d "$HOME" ] || die "HOME is not set to a folder" "HOME não aponta para uma pasta"
    case "${XDG_DATA_HOME:-}" in /*) data=$XDG_DATA_HOME ;; *) data=$HOME/.local/share ;; esac
    apps=$data/applications
    entry=$apps/hxpad.desktop

    if [ "${1:-}" = --uninstall ]; then
        if [ -f "$entry" ] && ours; then
            rm -f "$entry"; refresh
            say "removed $entry" "apagado $entry"
        fi
        say "The program is this folder: delete it to remove it. Your settings stay in $data/hxpad." \
            "O programa é esta pasta: apague-a para removê-lo. Os ajustes ficam em $data/hxpad."
        return 0
    fi

    [ "$(id -u)" != 0 ] || die "run it as your own user, without sudo" "rode com o seu usuário, sem sudo"
    case "$here" in *"
"*) die "the folder's name has a line break" "o nome da pasta tem uma quebra de linha" ;; esac
    [ -x "$program" ] || die "$program is not here: run install.sh from the unpacked package" "$program não está aqui: rode o install.sh de dentro do pacote"
    version=$("$program" --version) || die "the program does not run on this computer" "o programa não roda neste computador"
    if [ -e "$entry" ] && ! ours; then die "$entry exists and was not made by this script" "$entry já existe e não foi criado por este script"; fi
    mkdir -p "$apps"
    entry_of "$program" "$here/hxpad.png" > "$entry"
    refresh
    say "HXpad $version is in the menu" "HXpad $version está no menu"
    needs
}

say() { if [ "$lang" = pt ]; then printf '%s\n' "$2"; else printf '%s\n' "$1"; fi; }
die() { say "install: $1" "instalar: $2" >&2; exit 1; }
mark="# written by HXpad's install.sh"
ours() { grep -qxF "$mark" "$entry" 2>/dev/null; }
refresh() { if command -v update-desktop-database >/dev/null 2>&1; then update-desktop-database -q "$apps" 2>/dev/null || true; fi; }

# a path as a value of a menu entry: a backslash is written twice
value() { printf '%s' "$1" | sed 's/\\/\\\\/g'; }
# and as the program of its Exec line: in quotes, with what quotes do not cover written as such, and % doubled
quoted() { printf '"%s"' "$(value "$(printf '%s' "$1" | sed 's/[\\"`$]/\\&/g; s/%/%%/g')")"; }

entry_of() {
    printf '%s\n' '[Desktop Entry]' "$mark" 'Type=Application' 'Name=HXpad' 'Comment=Editor for the HX Stomp' 'Comment[pt_BR]=Editor do HX Stomp' \
        "Exec=$(quoted "$1") %u" "TryExec=$(value "$1")" "Icon=$(value "$2")" 'Terminal=false' 'Categories=AudioVideo;Audio;' \
        'MimeType=x-scheme-handler/hxpad;' 'StartupWMClass=br-app-hxpad-desktop-MainKt'
}

# what the computer may still need, which only an administrator can do: it is said, not done
needs() {
    if ! { ldconfig -p 2>/dev/null || /sbin/ldconfig -p 2>/dev/null; } | grep -q 'libusb-1\.0'; then
        echo
        say "libusb is missing. Install it, for example:  sudo apt install libusb-1.0-0" "Falta a libusb. Instale, por exemplo:  sudo apt install libusb-1.0-0"
    fi
    # what draws the window asks for it on ARM only (a Raspberry Pi), and does not start without it
    if [ "$(uname -m)" = aarch64 ] && ! { ldconfig -p 2>/dev/null || /sbin/ldconfig -p 2>/dev/null; } | grep -q 'libEGL\.so\.1'; then
        echo
        say "libEGL is missing. Install it, for example:  sudo apt install libegl1" "Falta a libEGL. Instale, por exemplo:  sudo apt install libegl1"
    fi
    if [ ! -f /etc/udev/rules.d/60-hxpad-bridge.rules ] && [ ! -f /usr/lib/udev/rules.d/60-hxpad-desktop.rules ]; then
        echo
        say "So that your user may open the HX Stomp, run once, then unplug it and plug it in again:" \
            "Para o seu usuário poder abrir o HX Stomp, rode uma vez, depois desligue e ligue o cabo:"
        # in quotes the shell takes as they are: a folder may have any name
        from=$(printf '%s' "$here/60-hxpad-bridge.rules" | sed "s/'/'\\\\''/g")
        printf '  %s\n' "sudo cp '$from' /etc/udev/rules.d/ && sudo udevadm control --reload && sudo udevadm trigger"
    fi
}

main "$@"
