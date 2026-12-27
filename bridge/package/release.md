The program for the computer that has the HX Stomp on its USB port. With it open, the [HXpad app](https://hxpad.app.br/) finds the unit over your Wi-Fi.

O programa para o computador que está com o HX Stomp no USB. Com ele aberto, o [app HXpad](https://hxpad.app.br/) encontra o aparelho pelo Wi-Fi.

| Computer · Computador | File · Arquivo | Tried · Testado |
|---|---|---|
| Mac, Apple silicon (M1 or newer · M1 ou mais novo) | `hxpad-bridge-mac-arm64.zip` | with a real HX Stomp · com um HX Stomp de verdade |
| Mac, Intel | `hxpad-bridge-mac-x64.zip` | not with a unit yet · ainda não com um aparelho |
| Windows 64-bit | `hxpad-bridge-windows-x64.zip` | not tried with a unit · não testado com um aparelho. With Line 6's driver installed it may open as is (HX Edit closed; do not use Zadig) · Com o driver da Line 6 instalado, pode abrir sem trocar nada (HX Edit fechado; não use o Zadig) |
| Debian, Ubuntu | `hxpad-bridge-linux-x64.deb` | not with a unit yet · ainda não com um aparelho |
| Raspberry Pi OS 64-bit | `hxpad-bridge-linux-arm64.deb` | not with a unit yet · ainda não com um aparelho |
| Other Linux · Outros Linux | the `.tar.gz` files · os arquivos `.tar.gz` | not with a unit yet · ainda não com um aparelho |

On macOS and Linux, one command in a terminal installs it under your home folder, with no sudo · No macOS e no Linux, um comando no terminal instala na sua pasta, sem sudo:

    curl -fsSL https://hxpad.app.br/bridge.sh | sh

From this version on, the bridge says when a newer one is out · A partir desta versão, a ponte avisa quando sai uma mais nova.

How to install and pair: [Help](https://hxpad.app.br/help/#bridge). The programs are not signed, so the computer asks before opening them.

Como instalar e parear: [Ajuda](https://hxpad.app.br/ajuda/#bridge). Os programas não são assinados, por isso o computador pergunta antes de abrir.

Version @VERSION@, from commit @COMMIT@.
