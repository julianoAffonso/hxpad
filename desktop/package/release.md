HXpad for computers: the same screens as the Android app, with the HX Stomp on this computer's USB port.

HXpad para computadores: as mesmas telas do app Android, com o HX Stomp no USB deste computador.

| Computer · Computador | File · Arquivo |
|---|---|
| Mac, Apple silicon (M1 or newer · M1 ou mais novo) | `hxpad-desktop-mac-arm64.zip` |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` |
| Linux 64-bit (PC) | `hxpad-desktop-linux-x64.tar.gz` |
| Linux 64-bit (ARM) | `hxpad-desktop-linux-arm64.tar.gz` |
| Windows 64-bit, not tried on a PC with a unit · não testado num PC com um aparelho | `hxpad-desktop-windows-x64.zip` |

On Windows, unzip and open `HXpad\HXpad.exe`; without Line 6's driver it offers Prepare Windows.

No Windows, descompacte e abra `HXpad\HXpad.exe`; sem o driver da Line 6 ele oferece Preparar o Windows.

On Linux it needs the system's libusb (`libusb-1.0-0`); the file `60-hxpad-bridge.rules` in the package, copied to `/etc/udev/rules.d/`, lets your user open the unit. The programs are not signed, so the computer asks before opening them. From then on the program says when a newer version is out.

No Linux ele precisa do libusb do sistema (`libusb-1.0-0`); o arquivo `60-hxpad-bridge.rules` do pacote, copiado para `/etc/udev/rules.d/`, deixa o seu usuário abrir o aparelho. Os programas não são assinados, por isso o computador pergunta antes de abrir. Depois disso o programa avisa quando sai uma versão mais nova.

Version @VERSION@, from commit @COMMIT@.
