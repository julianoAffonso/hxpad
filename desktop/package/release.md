HXpad for computers: the same screens as the Android app, with the HX Stomp on this computer's USB port.

HXpad para computadores: as mesmas telas do app Android, com o HX Stomp no USB deste computador.

| Computer · Computador | File · Arquivo |
|---|---|
| Mac, Apple silicon (M1 or newer · M1 ou mais novo) | `hxpad-desktop-mac-arm64.zip` |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` |
| Raspberry Pi OS 64-bit | `hxpad-desktop-linux-arm64.deb` |
| Other Linux · Outros Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` |
| Windows 64-bit, not tried on a PC with a unit · não testado num PC com um aparelho | `hxpad-desktop-windows-x64.zip` |

On Windows, unzip and open `HXpad\HXpad.exe`; without Line 6's driver it offers Prepare Windows.

No Windows, descompacte e abra `HXpad\HXpad.exe`; sem o driver da Line 6 ele oferece Preparar o Windows.

**Linux has not been tried with an HX Stomp yet.** The `.deb` brings what it needs and adds HXpad to the menu; the program then only tells of a new version, which you install the same way. With a `.tar.gz`, install your system's libusb 1.0, run `sh install.sh` in the unpacked folder (menu entry, no sudo), then the command it shows, so that your user may open the unit; this copy updates itself. The programs are not signed, so the computer may ask before opening them. From then on the program says when a newer version is out.

**O Linux ainda não foi testado com um HX Stomp.** O `.deb` traz o que precisa e põe o HXpad no menu; o programa depois só avisa da versão nova, que você instala do mesmo jeito. Com um `.tar.gz`, instale a libusb 1.0 do sistema, rode `sh install.sh` na pasta descompactada (atalho no menu, sem sudo) e depois o comando que ele mostrar, para o seu usuário poder abrir o aparelho; essa cópia se atualiza sozinha. Os programas não são assinados, por isso o computador pode perguntar antes de abrir. Depois disso o programa avisa quando sai uma versão mais nova.

Version @VERSION@, from commit @COMMIT@.
