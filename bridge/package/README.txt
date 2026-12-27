HXpad Bridge / Ponte do HXpad
=============================

EN  The bridge lets the HXpad app on a phone or tablet reach an HX Stomp that is plugged into this computer, over your Wi-Fi.
    1. Quit HX Edit and Line 6 Updater, and plug the HX Stomp into this computer.
    2. Open the program next to this file (macOS: HXpad Bridge.app; Windows: hxpad-bridge\hxpad-bridge.exe; Linux:
       hxpad-bridge/bin/hxpad-bridge). It stays in the bar, by the clock, and its window shows a QR code and a pairing code.
    3. In the app, with nothing on the device's USB: "Connect over the network", then "Scan QR code".
    Whoever has the pairing code can change everything on the unit: keep it to yourself.
    Step by step, for each system, and what to do when something does not work: docs/BRIDGE.md in the HXpad repository.
    A new version: the window says so and offers Update.
    Windows, without Line 6's driver: the menu offers Prepare Windows (not tried on a Windows PC yet).
    In a terminal instead: add --terminal (Windows: hxpad-bridge-cli.exe). With no HX Stomp at all: --fake

PT  A ponte deixa o app HXpad, num celular ou tablet, falar com um HX Stomp ligado neste computador, pelo seu Wi-Fi.
    1. Feche o HX Edit e o Line 6 Updater e ligue o HX Stomp neste computador.
    2. Abra o programa ao lado deste arquivo (macOS: HXpad Bridge.app; Windows: hxpad-bridge\hxpad-bridge.exe; Linux:
       hxpad-bridge/bin/hxpad-bridge). Ele fica na barra, perto do relógio, e a janela mostra um QR code e um código de
       pareamento.
    3. No app, sem nada na USB do aparelho: "Conectar pela rede" e depois "Ler QR code".
    Quem tem o código de pareamento muda tudo no aparelho: guarde só pra você.
    Passo a passo de cada sistema e o que fazer quando algo não funciona: docs/BRIDGE.pt-BR.md, no repositório do HXpad.
    Versão nova: a janela avisa e oferece Atualizar.
    Windows sem o driver da Line 6: o menu oferece Preparar o Windows (ainda não testado num PC com Windows).
    No terminal: acrescente --terminal (Windows: hxpad-bridge-cli.exe). Sem HX Stomp nenhum: --fake

Licenses / Licenças: licenses/ (inside the program's app folder / dentro da pasta app do programa).
