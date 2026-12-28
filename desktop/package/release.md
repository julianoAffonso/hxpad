HXpad for computers: the same screens as the Android app, with the HX Stomp on this computer's USB port.

HXpad began on a tablet, made for playing live, and now opens on Mac, Windows and Linux too. With Remote control on, a tablet or phone edits the unit on this computer's cable. Two lines, like guitar and bass, are easier to set up: tap IN, and the app sets the split, the mixer and the pans.

HXpad para computadores: as mesmas telas do app Android, com o HX Stomp no USB deste computador.

O HXpad nasceu no tablet, para tocar ao vivo, e agora abre também no Mac, no Windows e no Linux. Com o Controle remoto ligado, um tablet ou celular edita o aparelho no cabo deste computador. Duas linhas, como guitarra e baixo, ficaram mais fáceis de montar: toque em IN, e o app acerta o split, o mixer e os pans.

| Computer · Computador | File · Arquivo | With a real HX Stomp · Com um HX Stomp de verdade |
|---|---|---|
| Mac, Apple silicon (M1 or newer · M1 ou mais novo) | `hxpad-desktop-mac-arm64.zip` | tried · testado |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` | not tried · não testado |
| Windows 64-bit | `hxpad-desktop-windows-x64.zip` | never tried · nunca testado |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` | never tried · nunca testado |
| Debian, Ubuntu (64-bit ARM · ARM de 64 bits) | `hxpad-desktop-linux-arm64.deb` | never tried · nunca testado |
| Other Linux · Outros Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` | never tried · nunca testado |

The programs are not signed, so the computer may ask before opening them. Quit HX Edit, Line 6 Updater and HXpad Bridge first: only one program at a time can use the HX Stomp. Use it at your own risk; HXpad is not made or endorsed by Line 6.

- **Mac:** unzip, move HXpad to Applications and open it. When macOS blocks it, close the warning, then System Settings → Privacy & Security → **Open Anyway**.
- **Windows:** unzip and open `HXpad\HXpad.exe`. Without Line 6's driver it offers Prepare Windows (not tried on a PC yet).
- **`.deb`:** `sudo apt install ./hxpad-desktop-linux-x64.deb` (or the `arm64` file). It brings what it needs and adds HXpad to the menu. It only tells of a new version, which you install the same way.
- **`.tar.gz`:** install your system's libusb 1.0, run `sh install.sh` in the unpacked folder (menu entry, no sudo), then the command it shows, so that your user may open the unit.
- **Linux with no screen:** `hxpad --remote-control` runs only the remote control, in the terminal, with the pairing code there (not tried with a unit yet).

Os programas não são assinados, por isso o computador pode perguntar antes de abrir. Feche antes o HX Edit, o Line 6 Updater e o HXpad Bridge: só um programa por vez usa o HX Stomp. O uso é por sua conta e risco; o HXpad não é feito nem aprovado pela Line 6.

- **Mac:** descompacte, leve o HXpad para Aplicativos e abra. Quando o macOS bloquear, feche o aviso e vá em Ajustes do Sistema → Privacidade e Segurança → **Abrir Mesmo Assim**.
- **Windows:** descompacte e abra `HXpad\HXpad.exe`. Sem o driver da Line 6 ele oferece Preparar o Windows (ainda não testado num PC).
- **`.deb`:** `sudo apt install ./hxpad-desktop-linux-x64.deb` (ou o arquivo `arm64`). Ele traz o que precisa e põe o HXpad no menu. Da versão nova ele só avisa, e você instala do mesmo jeito.
- **`.tar.gz`:** instale a libusb 1.0 do sistema, rode `sh install.sh` na pasta descompactada (atalho no menu, sem sudo) e depois o comando que ele mostrar, para o seu usuário poder abrir o aparelho.
- **Linux sem tela:** `hxpad --remote-control` roda só o controle remoto, no terminal, com o código de pareamento ali (ainda não testado com um aparelho).

How to use it · Como usar: [Help](https://hxpad.app.br/help/#computer) · [Ajuda](https://hxpad.app.br/ajuda/#computer).

Version @VERSION@, from commit @COMMIT@.
