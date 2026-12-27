#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
The help: docs/ajuda/ (Portuguese) and docs/help/ (English), one page each, made from the texts below, from the app's own
screens as HelpPictures.kt draws them, the computer version's as desktop's HelpScreens.kt does and the Bridge's window and icons as its PicturesTest.kt draws them
(tools/screenshots.sh runs them all). Every screen of the app is there on a tablet and on a phone, and the reader switches
between the two. Needs a Mac (sips makes the JPEGs).
    tools/help_pages.py [folder with pt-BR/ and en/]      (default: app/build/outputs/pictures/help)

In a text: "### " opens a small subtitle, lines starting with "- " make a list, "! " makes a warning, the rest are paragraphs;
**bold**, `code` and [text](#topic or https://…) work in all of them.
"""
import html
import re
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
CAPS = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "app/build/outputs/pictures/help"
OUT = {"pt-BR": ROOT / "docs/ajuda", "en": ROOT / "docs/help"}
REPO = "https://github.com/julianoAffonso/hxpad"
BRIDGE = f"{REPO}/releases/download/bridge/hxpad-bridge-"      # the names bridge-packages.yml publishes
PC_CAPS = CAPS if len(sys.argv) > 1 else ROOT / "desktop/build/outputs/pictures/help"
BRIDGE_CAPS = ROOT / "bridge/build/pictures"                    # where :bridge:test draws the window and the icons
INSTALL = "curl -fsSL https://hxpad.app.br/bridge.sh | sh"


def fig(name, pt, en):
    """A screen: its name in HelpPictures.kt, and its caption."""
    return f"tablet_{name}", f"phone_{name}", pt, en


def window(state, pt, en):
    """The Bridge's window in one of the states PicturesTest.kt draws, and its caption: a computer's, so there is only one."""
    return "window", state, pt, en


def pc(name, pt, en):
    """A screen of the computer's version: its name in HelpScreens.kt, and its caption."""
    return "pc", name, pt, en


# the four icons of the bar, in the order they are shown
ICONS = ("icons", (("ready", "Pronta", "Ready"), ("connected", "Um aparelho conectado", "A device connected"),
                   ("no_unit", "Sem HX Stomp", "No HX Stomp"), ("problem", "Um problema", "A problem")),
         "O ícone da ponte, como aparece no Windows e no Linux", "The bridge's icon, as Windows and Linux show it")


def topic(tid, pt, en, text_pt, text_en, *figs):
    return {"id": tid, "pt": pt, "en": en, "text_pt": text_pt, "text_en": text_en, "figs": figs}


def section(sid, pt, en, text_pt, text_en, figs=(), subs=()):
    return {**topic(sid, pt, en, text_pt, text_en, *figs), "subs": subs}


SECTIONS = [
    section("warning", "Antes de tudo", "Before anything else", [
        "! O HXpad é um projeto independente, sem vínculo, aprovação ou suporte da Line 6 ou da Yamaha Guitar Group. Line 6, Helix, HX Stomp e HX Edit são marcas registradas da Yamaha Guitar Group, Inc.",
        "! Instalar firmware sempre traz risco. Mesmo testado num HX Stomp de verdade, algo pode dar errado e o aparelho pode parar de funcionar. Faça um backup antes e não desligue nada durante a gravação. **O uso é por sua conta e risco. A responsabilidade por qualquer dano ao aparelho ou perda de dados é de quem usa.**",
        "Para editar presets você não precisa instalar firmware nenhum, porque o HXpad funciona com o firmware original da Line 6.",
        "Antes de mexer pela primeira vez, [faça um backup](#backup) e guarde uma cópia fora do aparelho em que o fez: tablet, celular ou computador.",
    ], [
        "! HXpad is an independent project, not affiliated with, endorsed by or supported by Line 6 or Yamaha Guitar Group. Line 6, Helix, HX Stomp and HX Edit are trademarks of Yamaha Guitar Group, Inc.",
        "! Installing firmware always carries a risk. It has been tested on a real HX Stomp, but something can still go wrong and the unit may stop working. Make a backup first, and don't turn anything off during the install. **You use it at your own risk, and you are responsible for any damage to the unit or loss of data.**",
        "You don't need to install any firmware to edit presets. HXpad works with Line 6's original firmware.",
        "Before your first edit, [make a backup](#backup) and keep a copy somewhere other than the tablet, phone or computer you made it on.",
    ]),
    section("start", "Começar", "Getting started", [
        "Você precisa de um HX Stomp com o firmware 3.80 e um cabo USB de dados. Alguns cabos só carregam, e com eles o aparelho não aparece.",
        "O HXpad roda num tablet ou celular com Android 9 ou mais novo e porta USB que aceite acessórios (USB host), ou [no computador](#computer). Também dá para montar o [roteamento](#routing) das duas linhas numa tela só.",
    ], [
        "You need an HX Stomp on firmware 3.80 and a USB data cable. Charge-only cables won't work.",
        "HXpad runs on a tablet or phone with Android 9 or newer and a USB port that supports accessories (USB host), or [on a computer](#computer). You can also set up the [routing](#routing) of the two lines on one screen.",
    ], subs=[
        topic("whole", "O que dá para fazer aqui", "What you can do here", [
            "O HXpad faz o trabalho de dois programas: o HX Edit, que edita os presets, e o Line 6 Updater, que instala o firmware. No Android e no computador as telas são as mesmas.",
            "- **Roteamento:** [duas linhas, dois instrumentos ou dois amps](#routing), escolhidos numa tela.",
            "- **Presets e cadeia:** todos os modelos e botões, os dois caminhos, footswitches, controladores, snapshots, Command Center e [desfazer passo a passo](#undo).",
            "- **Arquivos do HX Edit:** presets, backups e [setlists](#setlists).",
            "- **O aparelho todo:** configurações globais, EQ global, IRs, [backup](#backup) e restauração.",
            "- **Firmware:** [instalar um arquivo `.hxf`](#install-firmware) pelo cabo ou pela ponte.",
            "O setlist, a restauração dele inteiro e os IRs já foram testados num HX Stomp de verdade. Falta testar a troca de arquivos com o HX Edit.",
            f"Ainda falta ler os favoritos e padrões que o HX Edit guarda no aparelho. A [comparação completa]({REPO}/blob/main/docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad), em inglês, mostra item por item.",
        ], [
            "HXpad does the work of two programs: HX Edit, which edits the presets, and Line 6 Updater, which installs the firmware. The screens are the same on Android and on a computer.",
            "- **Routing:** [two lines, two instruments or two amps](#routing), chosen on one screen.",
            "- **Presets and chain:** every model and knob, both paths, footswitches, controllers, snapshots, Command Center and [step-by-step undo](#undo).",
            "- **HX Edit's files:** presets, backups and [setlists](#setlists).",
            "- **The whole unit:** Global Settings, Global EQ, IRs, [backup](#backup) and restore.",
            "- **Firmware:** [install an `.hxf` file](#install-firmware) over the cable or through the bridge.",
            "Setlists, restoring a whole one, and the IR tools have been tried on a real HX Stomp. Exchanging files with HX Edit has not been tried yet.",
            f"Still missing: reading the favourites and defaults HX Edit keeps on the unit. The [full comparison]({REPO}/blob/main/docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad) goes item by item.",
        ]),
        topic("install-app", "Instalar no Android", "Installing on Android", [
            f"O HXpad é gratuito e fica no GitHub. No tablet ou celular, baixe o `hxpad.apk` da [versão mais nova]({REPO}/releases/latest) e abra o arquivo. Para Mac, Windows e Linux, veja [Baixar e abrir](#computer-install).",
            "Na primeira vez o Android pede para permitir instalar apps dessa fonte (o navegador ou o app de arquivos). Permita, volte e toque em Instalar.",
            "Depois disso, o app avisa quando sai uma versão nova. Você também pode procurar em Sobre → Procurar atualização. Durante um backup, uma restauração ou a gravação de um firmware, o aviso espera o trabalho terminar.",
            "Num Samsung, o Bloqueador automático pode impedir a instalação. Desligue-o nas configurações do Android, instale e, se quiser, ligue de novo depois.",
        ], [
            f"HXpad is a free download from GitHub. On the tablet or phone, download `hxpad.apk` from the [latest version]({REPO}/releases/latest) and open the file. For Mac, Windows and Linux, see [Getting it and opening it](#computer-install).",
            "The first time, Android asks for permission to install apps from that source (the browser or the files app). Allow it, go back and tap Install.",
            "After that, the app tells you when a new version is out. You can also look in About → Check for updates. During a backup, a restore or a firmware install, the notice waits for the work to finish.",
            "On a Samsung, Auto Blocker may stop the install. Turn it off in Android's settings, install, and turn it back on afterwards if you like.",
        ]),
        topic("connect", "Conectar pelo cabo", "Connecting by cable", [
            "- Ligue o HX Stomp na fonte dele e espere terminar de iniciar.",
            "- Ligue o cabo USB do HX Stomp no tablet ou celular.",
            "- Quando o Android perguntar, permita que o HXpad use o HX Stomp.",
            "O preset atual aparece na tela. Se nada acontecer, toque em Tentar de novo ou veja [Quando algo não funciona](#problems).",
            "Se a porta USB estiver ocupada ou o HX Stomp estiver longe, você pode [conectar pela rede](#bridge) usando um computador. Para editar no próprio computador, veja [No computador](#computer).",
        ], [
            "- Plug the HX Stomp into its own power supply and wait for it to start.",
            "- Connect it to the tablet or phone with the USB cable.",
            "- When Android asks, let HXpad use the HX Stomp.",
            "The current preset appears on the screen. If nothing happens, tap Try again or see [When something does not work](#problems).",
            "If the USB port is taken or the HX Stomp is across the room, you can [connect over the network](#bridge) through a computer. To edit on the computer itself, see [On a computer](#computer).",
        ], fig("connect", "A primeira tela, sem o HX Stomp ligado", "The first screen, with no HX Stomp connected")),
        topic("demo", "Experimentar sem HX Stomp conectado", "Trying it without an HX Stomp connected", [
            "Na primeira tela, toque em **Experimentar sem HX Stomp conectado**. O app abre com um HX Stomp de mentira, que existe só dentro dele: nada sai pelo cabo nem pela rede, e nenhum aparelho corre risco.",
            "- Um preset de exemplo vem aberto. Os outros estão vazios, para você montar o seu.",
            "- Trocar blocos, mexer nos valores, footswitches, snapshots, copiar, colar e salvar funcionam como no aparelho.",
            "- Não há som. O DSP mostrado é a soma do custo dos blocos, e pode diferir um pouco do que um HX Stomp conta.",
            "- Instalar firmware fica desligado, e o que você mudar se perde ao sair.",
            "Uma faixa no alto lembra que é uma demonstração. Toque em **Sair** nela para voltar à primeira tela e conectar um HX Stomp de verdade.",
        ], [
            "On the first screen, tap **Try without an HX Stomp connected**. The app opens with a made-up HX Stomp that exists only inside it: nothing goes out by cable or network, and no unit is at risk.",
            "- A sample preset comes open. The others are empty, for you to build your own.",
            "- Changing blocks, turning values, footswitches, snapshots, copy, paste and save work as they do with a unit.",
            "- There is no sound. The DSP shown is the sum of the blocks' costs, and may differ a little from what an HX Stomp counts.",
            "- Installing firmware is off, and what you change is lost when you leave.",
            "A bar at the top says it is a demonstration. Tap **Leave** on it to go back to the first screen and connect a real HX Stomp.",
        ]),
        topic("screen", "A tela principal", "The main screen", [
            "A barra de cima mostra o preset, com setas para o anterior e o próximo, o volume, os níveis de entrada e saída e o DSP previsto. Nela também ficam [Desfazer e Refazer](#undo), Salvar e o menu ⋮. Os snapshots vêm logo abaixo.",
            "No meio está a cadeia de sinal, de IN a OUT. Toque em um bloco e os controles dele aparecem na parte de baixo.",
            "Toque no nome do preset para ver [a lista](#preset-list), ou segure o nome para renomear. Em telas largas, a barra também mostra o [andamento](#tempo).",
            "Tudo o que você muda vai na hora para o HX Stomp, mas só fica guardado quando você [salva](#save).",
        ], [
            "The top bar shows the preset, with arrows for the previous and next ones, the volume, the input and output levels and the counted DSP. [Undo and Redo](#undo), Save and the ⋮ menu are there too. The snapshots sit just below it.",
            "The signal chain runs across the middle, from IN to OUT. Tap a block and its controls appear at the bottom.",
            "Tap the preset's name for [the list](#preset-list), or hold the name to rename it. On wide screens the bar also shows the [tempo](#tempo).",
            "You hear every change on the HX Stomp immediately, but nothing is kept until you [save](#save).",
        ], fig("editor", "O preset aberto, com um amp escolhido", "An open preset with an amp selected"), fig("menu", "O menu ⋮", "The ⋮ menu")),
    ]),
    section("routing", "Roteamento: duas linhas, dois instrumentos", "Routing: two lines, two instruments", [
        "O HX Stomp tem duas linhas de efeitos, A (a de cima) e B (a de baixo). Na tela **Roteamento** você escolhe quantas usar, o que entra em cada uma e por onde cada uma sai, com o caminho desenhado em cima. Você não precisa acertar Split, Mixer, pans e blocos um por um.",
        "- [Dois instrumentos](#routing-two) ao mesmo tempo, como guitarra e baixo, cada um com a sua cadeia.",
        "- [Uma guitarra em dois amps](#routing-amps), um de cada lado.",
        "- Uma cadeia [saindo pelo Send](#routing-send), separada da outra.",
        "### Como abrir",
        "Toque em **IN** e depois em **Roteamento**. Com o preset vazio, é o primeiro botão. Se ele não aparecer, está no **⋯**. Ele também está no menu ⋮ e nos controles de OUT, do Split e do Mixer.",
        "### Na tela",
        "- **O formato**, em cima: **Uma linha**, **Divide e junta**, **Um entra, dois saem**, **Dois entram, um sai** ou **Duas separadas**. Com um HXtra que tenha More Blocks, uma linha pode ter 8 ou 16 lugares para blocos.",
        "- **O desenho:** o caminho do som com os blocos do seu preset, da entrada até a saída.",
        "- **Entrada** e **Saída:** as conexões do HX Stomp, com as que estão em uso acesas. A linha A é laranja, a B é azul, e o branco vale para as duas. No celular em pé são duas abas.",
        "- Toque numa conexão para ligar ou desligar aquele lado, e no nome do par, como **Main**, para usar os dois. Uma conexão sempre fica ligada.",
        "- A frase embaixo diz por onde cada linha entra e sai. Uma escolha apagada não vale para o preset como ele está: toque nela e a frase diz o motivo.",
        "Cada toque vai na hora para o HX Stomp. Só com a linha de baixo vazia a escolha de duas linhas espera o primeiro bloco dela. [Desfazer](#undo) traz de volta, e para guardar é preciso [salvar](#save).",
        "### O que saber antes",
        "- As duas linhas dividem o DSP e o limite de blocos do preset. Dois amps com cab gastam bastante.",
        "- Algumas escolhas pedem um bloco, como [ouvir um lado só](#routing-side) ou levar o som de um lado ao outro. O HXpad põe o bloco, mostra ele tracejado no desenho e diz quanto DSP gasta. Quando não faz mais falta, ele sai.",
        "- Um bloco Send só entra se você acender o Send na saída de uma linha que precisa dele.",
        "- O HX Stomp não deixa a linha B ter um bloco de entrada próprio. Para o B entrar por outro conector, o HXpad põe um bloco **Return** no começo dela.",
        "- Se o preset usa um [split](#two-paths) Crossover, A/B ou Dynamic, ele fica como está quando você troca as saídas. Se uma escolha pede um split Y, a tela pergunta antes.",
        "- Se o preset foi roteado de outro jeito, a tela diz **Personalizado, fica como está**, com o motivo, e não troca as entradas e saídas dele.",
        "- Testado num HX Stomp de verdade, com o firmware original da Line 6 e com o HXtra, medindo o som pelo USB. Nem todas as combinações foram medidas. Falta o som que entra pelo Return e os splits A/B e Dynamic.",
    ], [
        "The HX Stomp has two lines of effects, A (the upper one) and B (the lower one). On the **Routing** screen you choose how many to use, what goes into each and where each goes out, with the path drawn above. You don't have to set the Split, the Mixer, the pans and the blocks one by one.",
        "- [Two instruments](#routing-two) at once, such as guitar and bass, each with its own chain.",
        "- [One guitar into two amps](#routing-amps), one on each side.",
        "- A chain that [goes out by the Send](#routing-send), apart from the other.",
        "### How to open it",
        "Tap **IN** and then **Routing**. With an empty preset it is the first button. If you don't see it, it is under **⋯**. It is also in the ⋮ menu and on the OUT, Split and Mixer controls.",
        "### On the screen",
        "- **The shape**, at the top: **One line**, **Split and join**, **One in, two out**, **Two in, one out** or **Two apart**. With an HXtra that has More Blocks, one line can have 8 or 16 places for blocks.",
        "- **The drawing:** the way the sound goes through your preset's own blocks, from the input to the output.",
        "- **In** and **Out:** the jacks of the HX Stomp, lit where they are in use. Line A is orange, line B is blue, and white stands for both. On a phone held upright they are two tabs.",
        "- Tap a jack to turn that side on or off, and the name of the pair, such as **Main**, to use both. One jack always stays on.",
        "- The sentence below says where each line comes in and goes out. A greyed choice does not work with the preset as it is: tap it and the sentence says why.",
        "Each tap goes to the HX Stomp at once. Only with the lower line empty does the choice of two lines wait for its first block. [Undo](#undo) brings it back, and you have to [save](#save) to keep it.",
        "### Good to know",
        "- The two lines share the preset's DSP and block limit. Two amps with cabs take a lot of it.",
        "- Some choices need a block, such as [listening to one side only](#routing-side) or taking the sound from one side to the other. HXpad puts it in, draws it with a dashed outline and says how much DSP it takes. When it is no longer needed, it is taken out.",
        "- A Send block is put in only if you light the Send as the output of a line that needs one.",
        "- The HX Stomp does not let line B have an input block of its own. For B to come in by another jack, HXpad puts a **Return** block first on it.",
        "- If the preset has a Crossover, A/B or Dynamic [split](#two-paths), it stays as it is when you change the outputs. If a choice needs a Y split, the screen asks first.",
        "- If the preset is routed some other way, the screen says **Custom, left as it is**, with the reason, and does not change its inputs and outputs.",
        "- Tried on a real HX Stomp, with Line 6's own firmware and with HXtra, the sound measured over USB. Not every combination was measured. The sound coming in by the Return and the A/B and Dynamic splits are still missing.",
    ], figs=[fig("routing_in", "O botão Roteamento nos controles do IN", "The Routing button on the IN controls")], subs=[
        topic("routing-two", "Dois instrumentos: guitarra e baixo", "Two instruments: guitar and bass", [
            "Vale também para duas guitarras.",
            "- Ligue a guitarra na entrada **L/MONO** e o baixo na **R**.",
            "- Abra o Roteamento e escolha **Duas separadas**, para um canal na mesa para cada um, ou **Dois entram, um sai**, para os dois misturados.",
            "- Se a linha de baixo ainda está vazia, feche a tela e ponha o primeiro bloco nela (no celular em pé, toque antes em **+ Caminho B**).",
            "- Monte a guitarra na linha de cima e o baixo na de baixo.",
            "- Abra o Roteamento de novo e confira: em **Entrada**, o A no L e o B no R. Em **Saída**, também. Para mandar o baixo [pelo Send](#routing-send), acenda o Send na linha B.",
            "- Salve o preset.",
            "Com duas separadas, ligue um cabo em cada saída. Na mesa, deixe o pan dos dois canais no centro.",
            "### Com o baixo no Return",
            "Se a guitarra usa as duas entradas principais, o baixo pode entrar pelo Return. Em **Entrada**, na linha B, toque no **L** ou no **R** do Return. O HXpad põe um bloco Return no começo da linha, que ocupa um lugar do preset e um pouco de DSP, e a tela mostra quanto. Se o baixo soar fraco ou distorcido, confira o nível do Send/Return nas [configurações globais](#settings). O som que entra pelo Return ainda não foi medido.",
        ], [
            "The same works for two guitars.",
            "- Plug the guitar into the **L/MONO** input and the bass into **R**.",
            "- Open Routing and choose **Two apart**, to give each one a channel on the desk, or **Two in, one out**, to mix them.",
            "- If the lower line is still empty, close the screen and put its first block there (on a phone held upright, tap **+ Path B** first).",
            "- Build the guitar on the upper line and the bass on the lower one.",
            "- Open Routing again and check it: under **In**, A on L and B on R. Under **Out**, the same. To send the bass [out by the Send](#routing-send), light the Send on line B.",
            "- Save the preset.",
            "With two apart, plug one cable into each output. At the mixing desk, leave the pan of both channels in the middle.",
            "### With the bass in the Return",
            "If the guitar uses both main inputs, the bass can come in by the Return. Under **In**, on line B, tap the **L** or the **R** of the Return. HXpad puts a Return block first on the line, which takes one place in the preset and a little DSP, and the screen shows how much. If the bass sounds weak or distorted, check the Send/Return level in [Global Settings](#settings). The sound coming in by the Return has not been measured.",
        ], fig("routing_two", "Guitarra na linha A e baixo na B, um em cada saída", "Guitar on line A and bass on line B, one in each output"),
           pc("routing_two", "A mesma tela no computador", "The same screen on a computer"),
           fig("routing_return", "O B entrando pelo Return, com o bloco tracejado", "B coming in by the Return, its block dashed")),
        topic("routing-side", "Ouvir um lado só da entrada", "Listening to one side of the input", [
            "Serve para deixar dois instrumentos ligados o tempo todo e trocar de um para o outro só mudando de preset.",
            "- Ligue um instrumento na entrada **L/MONO** e o outro na **R**.",
            "- No preset do primeiro, abra o Roteamento. Em **Entrada**, no par Main, toque no **R** para apagar e deixar só o **L**.",
            "- No preset do segundo, deixe só o **R**.",
            "- Salve os dois presets.",
            "Para isso o HXpad põe um bloco **Pan** no começo, e o que não foi escolhido não passa. Se o seu preset já começa com um Pan todo para um lado, é ele que a tela lê e muda.",
            "Se a linha só tem efeitos estéreo e sai pelos dois lados, o som ficaria só no lado por onde entrou. O HXpad põe então também um bloco **Gain** mono, que leva o som aos dois. Se não houver lugar ou DSP para ele, a tela avisa.",
            "Vale para uma linha e para duas linhas que recebem o mesmo sinal.",
        ], [
            "This lets two instruments stay plugged in, so that you go from one to the other by changing presets.",
            "- Plug one instrument into the **L/MONO** input and the other into **R**.",
            "- In the first one's preset, open Routing. Under **In**, on the Main pair, tap **R** to turn it off and leave only **L**.",
            "- In the second one's preset, leave only **R**.",
            "- Save both presets.",
            "For this HXpad puts a **Pan** block at the start, and the side you did not choose does not get through. If your preset already starts with a Pan turned all the way to one side, that is the one the screen reads and changes.",
            "If the line has only stereo effects and goes out on both sides, the sound would stay on the side it came in by. HXpad then puts in a mono **Gain** block too, which takes it to both. If there is no place or DSP for it, the screen says so.",
            "It works for one line and for two lines that get the same signal.",
        ], fig("routing_side", "Só o R, com o bloco Pan que o HXpad pôs", "Only R, with the Pan block HXpad put in")),
        topic("routing-amps", "Uma guitarra em dois amps", "One guitar into two amps", [
            "- Ligue a guitarra em **L/MONO**.",
            "- Abra o Roteamento e escolha **Um entra, dois saem**: a linha A sai só no L e a B só no R.",
            "- Ponha um amp em cada linha, com ou sem [cab](#amp-cab). Os dois ficam depois do Split: se um deles ficou antes, arraste o Split para antes dele.",
            "- Ligue um cabo em cada saída. Na mesa, deixe o pan dos dois canais no centro.",
            "- Salve o preset.",
            "Para ouvir os dois amps nos dois lados, escolha **Divide e junta**.",
            "Um bloco que fica antes do Split, como um drive, vale para os dois amps. Os blocos de cada linha valem só para o amp dela.",
            "Com a guitarra só na entrada L, a linha de baixo precisa de um bloco mono, como um amp. Só com efeitos estéreo nela, o lado R pode ficar mudo.",
        ], [
            "- Plug the guitar into **L/MONO**.",
            "- Open Routing and choose **One in, two out**: line A goes out on L only and line B on R only.",
            "- Put an amp on each line, with or without a [cab](#amp-cab). Both go after the Split: if one is before it, drag the Split in front of it.",
            "- Plug one cable into each output. At the mixing desk, leave the pan of both channels in the middle.",
            "- Save the preset.",
            "To hear both amps on both sides, choose **Split and join**.",
            "A block before the Split, such as a drive, is shared by both amps. The blocks on each line go only to that line's amp.",
            "With the guitar in the L input only, the lower line needs a mono block, such as an amp. With only stereo effects on it, the R side may stay silent.",
        ], fig("routing_amps", "Um amp em cada linha, um de cada lado", "An amp on each line, one on each side")),
        topic("routing-send", "Uma cadeia saindo pelo Send", "A chain out by the Send", [
            "- Abra o Roteamento, escolha **Um entra, dois saem** e ponha pelo menos um bloco na linha de baixo.",
            "- Em **Saída**, na linha B, toque no nome **Send**. A linha A sai pelas saídas principais e a B pelo Send, sem passar pelo Mixer.",
            "- Para usar um lado só, toque no **L** ou no **R** do Send.",
            "A linha A, ou uma linha só, também pode sair pelo Send. Para isso o HXpad põe um bloco Send no fim dela, que não deixa nada passar para o Main.",
            "A cadeia passa a terminar em **OUT** e **SEND**. Essa saída não tem controle de nível nem de pan. Para voltar, toque em **SEND** e escolha **Juntos**. Se você tirar o último bloco da linha B, a saída pelo Send é desfeita.",
            "### Gravar A e B em faixas separadas",
            "Com o HX Stomp ligado ao computador pelo cabo USB, o que sai pelo Main também chega em USB 1/2, e o que sai pelo Send, em USB 3/4. Mande a linha A para o Main e a B para o Send. No programa de gravação, grave o par 1/2 numa faixa e o par 3/4 em outra.",
            "### Os fones",
            "O que os fones tocam, as saídas principais ou o Send, é o ajuste Phones Monitor das [configurações globais](#settings). A frase da tela diz como está.",
        ], [
            "- Open Routing, choose **One in, two out** and put at least one block on the lower line.",
            "- Under **Out**, on line B, tap the name **Send**. Line A goes out by the main outputs and B by the Send, without passing through the Mixer.",
            "- To use one side only, tap the **L** or the **R** of the Send.",
            "Line A, or a single line, can go out by the Send too. For that HXpad puts a Send block at its end, which lets nothing through to the Main.",
            "The chain then ends in **OUT** and **SEND**. That output has no level or pan control. To go back, tap **SEND** and choose **Together**. If you take the last block off line B, the Send output is undone.",
            "### Recording A and B on separate tracks",
            "With the HX Stomp plugged into a computer by the USB cable, what goes out by the Main also arrives on USB 1/2, and what goes out by the Send on USB 3/4. Send line A to the Main and B to the Send. In the recording program, record the pair 1/2 on one track and the pair 3/4 on another.",
            "### The headphones",
            "What the headphones play, the main outputs or the Send, is the Phones Monitor setting in [Global Settings](#settings). The sentence on the screen says how it is set.",
        ], fig("routing_send", "B pelo Send, no Roteamento", "B by the Send, on the Routing screen"),
           fig("own_send", "A cadeia terminando em SEND", "The chain ending in SEND"),
           pc("own_send", "No computador, a cadeia terminando em SEND", "On a computer, the chain ending in SEND")),
        topic("routing-one", "Voltar a uma linha", "Back to one line", [
            "Tire os blocos da linha de baixo, ou use [Desfazer](#undo). Com a linha vazia, o formato volta a **Uma linha**.",
            "Com uma linha só, a entrada pode ser Main, Return ou USB 5/6, e a saída Main ou Send, sempre com os dois lados ou um só.",
        ], [
            "Take the blocks off the lower line, or use [Undo](#undo). With the line empty, the shape goes back to **One line**.",
            "With one line, the input can be Main, Return or USB 5/6, and the output Main or Send, each with both sides or one only.",
        ]),
    ]),
    section("computer", "No computador", "On a computer", [
        "O HXpad também roda no Mac, no Linux e no Windows, com as mesmas telas do tablet. Onde esta ajuda diz tocar, no computador é clicar. Onde diz segurar, clique e mantenha o botão do mouse apertado. A tecla Esc volta uma tela.",
        "As versões para Windows, Linux e Mac Intel foram montadas, mas nunca testadas com um HX Stomp. Nenhum dos programas é assinado, e o computador pode avisar na primeira vez.",
        "- **Testado num Mac com Apple silicon e um HX Stomp de verdade:** o cabo, editar e salvar, o [roteamento](#routing), o controle remoto com um tablet Android, a conexão pela rede com o programa Bridge e uma instalação de firmware.",
        "- **Ainda não testado também:** o MIDI Aprender com um pedal de verdade, o TONE3000 com uma conta, experimentar um firmware sem instalar e a conexão entre dois computadores com o controle remoto do HXpad.",
    ], [
        "HXpad also runs on a Mac, on Linux and on Windows, with the same screens as on a tablet. Where this help says tap, on a computer you click. Where it says hold, click and keep the mouse button down. The Esc key goes back one screen.",
        "The Windows, Linux and Intel Mac versions have been built but never tried with an HX Stomp. None of the programs is signed, so the computer may warn you the first time.",
        "- **Tried on a Mac with Apple silicon and a real HX Stomp:** the cable, editing and saving, [routing](#routing), remote control with an Android tablet, connecting over the network through the Bridge program, and one firmware install.",
        "- **Also not tried yet:** MIDI Learn with a real pedal, TONE3000 with an account, trying a firmware without installing it, and connecting two computers through HXpad's remote control.",
    ], figs=[pc("editor", "O HXpad no computador, com um amp escolhido", "HXpad on a computer, with an amp selected")], subs=[
        topic("computer-install", "Baixar e abrir", "Getting it and opening it", [
            f"Baixe o do seu computador na [página da versão de computador]({REPO}/releases/tag/desktop). Não precisa instalar Java.",
            "### Mac",
            "- Descompacte o arquivo e leve o **HXpad** para Aplicativos.",
            "- O programa não é assinado pela Apple, então o macOS bloqueia na primeira vez. Feche o aviso, vá em Ajustes do Sistema → Privacidade e Segurança, role até Segurança e clique em **Abrir Mesmo Assim**.",
            "- Desde o macOS 15, clicar com o botão direito e escolher Abrir já não libera o programa. No macOS 14 ou mais antigo ainda funciona.",
            "- Se o macOS perguntar sobre a rede local ou sobre aceitar conexões, permita.",
            "### Windows (ainda não testado num computador de verdade)",
            "- Descompacte o arquivo numa pasta sua e abra `HXpad\\HXpad.exe`.",
            "- O Windows pode avisar que o editor é desconhecido. Se o firewall perguntar, permita redes privadas.",
            "- Se o computador nunca teve o driver da Line 6, o HXpad oferece **Preparar o Windows**: ele dá à interface de controle do HX Stomp o driver WinUSB que o próprio Windows já tem, e pede um administrador uma vez. Para desfazer, rode `HXpad.exe --undo-windows`.",
            "### Linux (ainda não testado com um HX Stomp)",
            "**Debian, Ubuntu e Raspberry Pi OS de 64 bits:** baixe o `.deb` e abra, ou rode `sudo apt install ./hxpad-desktop-linux-x64.deb` (no Raspberry Pi, o arquivo `arm64`). Ele instala o que falta, põe o HXpad no menu e libera o HX Stomp para o seu usuário. Se o aparelho já estava ligado, tire o cabo USB e ligue de novo. Para remover: `sudo apt remove hxpad`.",
            "**Outros Linux:**",
            "- Descompacte o `.tar.gz` numa pasta sua e instale a libusb 1.0 da sua distribuição.",
            "- Nessa pasta, rode `sh install.sh`, sem sudo: ele põe o HXpad no menu. Para tirar, `sh install.sh --uninstall`.",
            "- Copie o arquivo `60-hxpad-bridge.rules` para `/etc/udev/rules.d/`, rode `sudo udevadm control --reload && sudo udevadm trigger`, depois tire o HX Stomp do USB e ligue de novo. O `install.sh` mostra o comando pronto.",
        ], [
            f"Download the one for your computer from the [computer version's page]({REPO}/releases/tag/desktop). You don't need to install Java.",
            "### Mac",
            "- Unzip the file and move **HXpad** to Applications.",
            "- The program isn't signed by Apple, so macOS blocks it the first time. Close the warning, go to System Settings → Privacy & Security, scroll down to Security and click **Open Anyway**.",
            "- Since macOS 15, right-clicking and choosing Open no longer lets the program through. On macOS 14 and older it still does.",
            "- If macOS asks about the local network or about accepting connections, allow it.",
            "### Windows (not tried on a real computer yet)",
            "- Unzip the file into a folder of yours and open `HXpad\\HXpad.exe`.",
            "- Windows may warn you about an unknown publisher. If the firewall asks, allow private networks.",
            "- If the computer never had Line 6's driver, HXpad offers **Prepare Windows**: it gives the HX Stomp's control interface the WinUSB driver that Windows already has, and asks for an administrator once. To take it back, run `HXpad.exe --undo-windows`.",
            "### Linux (not tried with an HX Stomp yet)",
            "**Debian, Ubuntu and 64-bit Raspberry Pi OS:** download the `.deb` and open it, or run `sudo apt install ./hxpad-desktop-linux-x64.deb` (on a Raspberry Pi, the `arm64` file). It installs what is missing, puts HXpad in the menu and lets your user open the HX Stomp. If the unit was already plugged in, unplug its USB cable and plug it back in. To remove it: `sudo apt remove hxpad`.",
            "**Other Linux:**",
            "- Unpack the `.tar.gz` into a folder of yours and install your distribution's libusb 1.0.",
            "- In that folder, run `sh install.sh`, without sudo: it puts HXpad in the menu. To take it out, `sh install.sh --uninstall`.",
            "- Copy the file `60-hxpad-bridge.rules` to `/etc/udev/rules.d/`, run `sudo udevadm control --reload && sudo udevadm trigger`, then unplug the HX Stomp's USB cable and plug it back in. `install.sh` shows the command.",
        ]),
        topic("computer-cable", "O cabo e um editor por vez", "The cable, and one editor at a time", [
            "- Ligue o HX Stomp na fonte dele e espere terminar de iniciar.",
            "- Ligue o cabo USB de dados do HX Stomp no computador e abra o HXpad.",
            "! O HX Stomp atende um programa por vez. Feche o HX Edit, o Line 6 Updater e o HXpad Bridge antes de usar o HXpad. Para usar um deles depois, feche o HXpad.",
            "Durante um backup, uma restauração ou a gravação de um firmware, o HXpad não fecha, e no Mac e no Windows ele não deixa o computador dormir sozinho (no Linux ele pede isso ao sistema, o que ainda não foi testado). Não feche a tampa do notebook.",
        ], [
            "- Plug the HX Stomp into its own power supply and wait for it to start.",
            "- Connect it to the computer with a USB data cable and open HXpad.",
            "! The HX Stomp talks to one program at a time. Quit HX Edit, Line 6 Updater and HXpad Bridge before you use HXpad. To use one of them afterwards, quit HXpad.",
            "During a backup, a restore or a firmware install HXpad does not close, and on a Mac or Windows it keeps the computer from going to sleep by itself (on Linux it asks the system for that, which has not been tried). Don't close a laptop's lid.",
        ]),
        topic("computer-network", "Conectar pela rede a partir do computador", "Connecting over the network from a computer", [
            "Para editar um HX Stomp que está ligado em outro computador, deixe este sem HX Stomp no USB. No outro computador, o [HXpad Bridge](#bridge) está aberto, ou o HXpad está com o [Controle remoto](#computer-remote) ligado. Os dois precisam estar na mesma rede.",
            "- Na primeira tela, clique em **Conectar pela rede**.",
            "- Clique no outro computador na lista, ou digite o endereço dele.",
            "- Digite o código de pareamento que ele mostra e clique em **Conectar**. O computador não lê QR code.",
            "No Linux, a lista precisa do programa `avahi-browse`. Sem ele, digite o endereço.",
        ], [
            "To edit an HX Stomp that is plugged into another computer, have no HX Stomp on this one's USB. The other computer has [HXpad Bridge](#bridge) open, or HXpad with its [remote control](#computer-remote) on. Both are on the same network.",
            "- On the first screen, click **Connect over the network**.",
            "- Click the other computer in the list, or type its address.",
            "- Type the pairing code it shows and click **Connect**. A computer does not read QR codes.",
            "On Linux, the list needs the `avahi-browse` program. Without it, type the address.",
        ], pc("network", "Outro computador na lista. O nome e o endereço são inventados", "Another computer in the list. The name and address are made up")),
        topic("computer-remote", "Controle remoto", "Remote control", [
            "Com o Controle remoto, você edita pelo celular ou tablet o HX Stomp que está no cabo deste computador. No mesmo computador, ele substitui o programa [HXpad Bridge](#bridge), que continua existindo para quem não quer o editor no computador. Use um ou outro, nunca os dois ao mesmo tempo.",
            "- Abra o menu ⋮ → **Controle remoto** e ligue **Permitir controle remoto**. O mesmo botão está na primeira tela e em Sobre.",
            "- No celular ou tablet, na mesma rede e sem nada no USB, toque em **Conectar pela rede** e em **Ler QR code**, e aponte para o QR code na tela do computador. Lá, o app chama isso de ponte.",
            "- Enquanto o celular ou tablet usa o HX Stomp, o HXpad no computador mostra quem está com ele. **Retomar o HX Stomp** pega de volta. Ele também volta sozinho quando o aparelho sai.",
            "O HXpad precisa ficar aberto e o computador ligado, sem dormir. Fechar a janela não encerra o controle remoto: veja [O ícone e fechar a janela](#computer-tray). Ligado, ele continua ligado na próxima vez que você abrir o programa. Enquanto o computador faz um backup, uma restauração ou uma instalação, o celular ou tablet é recusado.",
            "O código de pareamento é o mesmo do HXpad Bridge desse computador, então um celular ou tablet já pareado continua pareado. **Novo código** troca o código, e todos precisam parear de novo.",
            "! Quem tem o código pode mudar tudo no seu HX Stomp. Não publique fotos dessa janela.",
        ], [
            "With Remote control, you edit from a phone or tablet the HX Stomp on this computer's cable. On the same computer it replaces the [HXpad Bridge](#bridge) program, which goes on existing for those who don't want the editor on the computer. Use one or the other, never both at once.",
            "- Open the ⋮ menu → **Remote control** and turn on **Allow remote control**. The same button is on the first screen and in About.",
            "- On the phone or tablet, on the same network and with nothing on its USB, tap **Connect over the network** and then **Scan QR code**, and point it at the QR code on the computer's screen. The app calls this a bridge there.",
            "- While the phone or tablet uses the HX Stomp, HXpad on the computer shows who has it. **Take back the HX Stomp** takes it back. It also comes back by itself when the device leaves.",
            "HXpad has to stay open and the computer on and awake. Closing the window does not end remote control: see [The icon and closing the window](#computer-tray). Once on, it stays on the next time you open the program. While the computer is doing a backup, a restore or an install, the phone or tablet is refused.",
            "The pairing code is the same as that computer's HXpad Bridge uses, so a phone or tablet already paired stays paired. **New code** changes it, and every device has to pair again.",
            "! Anyone with the code can change everything on your HX Stomp. Don't post pictures of this window.",
        ], pc("menu", "Controle remoto no menu ⋮", "Remote control in the ⋮ menu"),
           pc("remote", "A janela do controle remoto. O código e o endereço desta figura são inventados", "The remote control window. The code and address in this picture are made up"),
           pc("away", "Enquanto um tablet usa o HX Stomp", "While a tablet is using the HX Stomp")),
        topic("computer-tray", "O ícone e fechar a janela", "The icon and closing the window", [
            "Com o controle remoto ligado, o HXpad põe um ícone na barra de menus do Mac, ou perto do relógio no Windows e no Linux. Fechar a janela deixa o HXpad funcionando atrás desse ícone, e na primeira vez ele avisa.",
            "- **Menu do ícone:** no Mac, clique nele. No Windows e no Linux, clique com o botão direito; um clique comum abre a janela.",
            "- **O que tem:** o estado, quem está conectado, **Abrir o HXpad**, **Controle remoto** (desmarque para desligar), **Retomar o HX Stomp** quando outro aparelho está com ele, e **Sair**.",
            "- **Desenho:** blocos cheios, há um aparelho conectado. Riscado, sem HX Stomp. Sinal de alerta, um problema.",
            "Com o controle remoto desligado, ou num Linux sem lugar para o ícone, fechar a janela fecha o HXpad. Durante um backup, uma restauração ou a gravação de um firmware, ele não fecha.",
        ], [
            "With remote control on, HXpad puts an icon in the menu bar on a Mac, or by the clock on Windows and Linux. Closing the window leaves HXpad running behind that icon, and it tells you so the first time.",
            "- **The icon's menu:** on a Mac, click it. On Windows and Linux, right-click it; a plain click opens the window.",
            "- **What it has:** the state, who is connected, **Open HXpad**, **Remote control** (untick it to turn it off), **Take back the HX Stomp** while another device has it, and **Quit**.",
            "- **Its shape:** filled blocks, a device is connected. Struck through, no HX Stomp. A warning sign, a problem.",
            "With remote control off, or on a Linux with no place for the icon, closing the window quits HXpad. During a backup, a restore or a firmware install it does not close.",
        ], pc("bar", "O ícone na barra de menus do Mac: aguardando, com um aparelho conectado, sem HX Stomp e com um problema", "The icon in the Mac's menu bar: waiting, a device connected, no HX Stomp, and a problem")),
        topic("computer-differences", "O que muda no computador", "What differs on a computer", [
            "### A janela",
            "A janela volta na próxima vez com o mesmo tamanho, na tela em que estava, também se ocupava a tela inteira.",
            "### MIDI Aprender",
            "Ligue o pedal ou a interface MIDI no computador por USB. Um pedal Bluetooth é pareado antes nos ajustes do computador (no Mac, em Configuração de Áudio e MIDI; no Windows o HXpad não enxerga um pedal Bluetooth). Depois use **Aprender** como em [Mudar um valor com o pedal](#controllers). No Linux, só por USB. Isso ainda não foi testado com um pedal de verdade.",
            "### Atualização",
            "O HXpad procura versão nova ao abrir, quando você volta para a janela e em Sobre → Procurar atualização. Ele baixa, confere o arquivo e, quando você clica em **Instalar**, fecha e abre de novo na versão nova. Se o programa está numa pasta em que você não pode escrever, ou foi instalado pelo `.deb`, ele abre a página para você baixar. No Linux, a atualização ainda não foi testada num computador de verdade.",
            "### Barras IN e OUT",
            "Com o firmware original, as barras IN e OUT ficam paradas no computador, porque o HXpad não escuta o áudio do aparelho.",
        ], [
            "### The window",
            "The window comes back the next time with the same size, on the screen it was on, also if it filled that screen.",
            "### MIDI Learn",
            "Plug the MIDI pedal or interface into the computer by USB. A Bluetooth pedal is paired in the computer's settings first (on a Mac, in Audio MIDI Setup; on Windows HXpad does not see a Bluetooth pedal). Then use **Learn** as in [Controlling a value with a pedal](#controllers). On Linux, by USB only. This has not been tried with a real pedal yet.",
            "### Updates",
            "HXpad looks for a new version when it opens, when you come back to its window, and in About → Check for updates. It downloads it, checks the file and, when you click **Install**, closes and opens again in the new version. If the program is in a folder you can't write to, or was installed from the `.deb`, it opens the page for you to download it. Updating has not been tried on a real Linux computer.",
            "### IN and OUT bars",
            "On the original firmware the IN and OUT bars don't move on a computer, because HXpad does not listen to the unit's audio.",
        ]),
    ]),
    section("blocks", "Blocos e controles", "Blocks and controls", [], [], subs=[
        topic("values", "Mexer nos controles", "Turning the controls", [
            "Os controles começam travados, para o dedo que rola a tela não mudar o som. **Toque no cadeado para destravar.**",
            "- **Girar:** arraste o botão para cima ou para baixo, ou em volta dele.",
            "- **Digitar o valor:** segure o botão, ou toque duas vezes nele (no computador, clique duas vezes). A janela mostra também o valor padrão.",
            "- **Ligar e desligar o bloco:** a chave ao lado do cadeado.",
            "No celular em pé, o desenho pequeno no alto mostra a cadeia inteira. Deslize a cadeia para os lados, ou toque no desenho para ir a outro ponto.",
            "No celular em pé, a seta antes do nome do bloco dá a tela inteira aos controles.",
        ], [
            "The controls start locked, so you don't change the sound by accident while scrolling. **Tap the padlock to unlock them.**",
            "- **Turn:** drag the knob up or down, or around it.",
            "- **Type the value:** hold the knob, or tap it twice (on a computer, double-click). The window also shows the default value.",
            "- **Turn the block on and off:** the switch next to the padlock.",
            "On a phone held upright, the small drawing at the top shows the whole chain. Slide the chain sideways, or tap the drawing to go to another part of it.",
            "On a phone held upright, tap the arrow before the block's name to give the controls the whole screen.",
        ]),
        topic("add-block", "Adicionar, trocar e remover", "Adding, changing and removing", [
            "- **Adicionar:** toque em uma posição livre da cadeia e escolha o modelo.",
            "- **Trocar o modelo:** escolha o bloco e toque em Modelo.",
            "- **Mover:** toque em Mover e depois em uma posição livre, ou segure o bloco e arraste.",
            "- **Remover:** toque em Remover e confirme.",
            "- **Limpar tudo:** menu ⋮ → **Limpar todos os blocos…** tira todos de uma vez, depois de perguntar. [Desfazer](#undo) traz de volta.",
            "A lista de modelos mostra quanto DSP cada um gasta. Toque na estrela para guardar os que você mais usa em Favoritos, no topo da lista.",
        ], [
            "- **Add:** tap a free position on the chain and pick the model.",
            "- **Change the model:** select the block and tap Model.",
            "- **Move:** tap Move and then a free position, or hold the block and drag it.",
            "- **Remove:** tap Remove and confirm.",
            "- **Clear everything:** menu ⋮ → **Clear all blocks…** takes them all out at once, after asking. [Undo](#undo) brings them back.",
            "The list shows how much DSP each model takes. Tap the star on the ones you use most and they'll be in Favourites, at the top.",
        ], fig("models", "A lista de modelos, com os favoritos", "The model list, showing favourites"), pc("models", "No computador, a lista ocupa colunas lado a lado", "On a computer the list fills columns side by side"), fig("clear_blocks", "Antes de limpar todos os blocos", "Before clearing all blocks")),
        topic("undo", "Desfazer e refazer", "Undo and redo", [
            "As duas setas curvas na barra de cima desfazem e refazem uma mudança de cada vez, como um botão girado, um bloco posto ou tirado, uma atribuição ou um comando.",
            "- Dá para voltar até 50 passos no preset em uso. Girar um botão conta como um passo só.",
            "- O que você muda no próprio aparelho também entra, e o app avisa quando você desfaz uma dessas mudanças.",
            "- Trocar de snapshot não é um passo. Ao carregar outro preset, a contagem começa de novo. Abrir um arquivo conta como um passo.",
            "- Desfazer não grava nada. Para guardar o resultado, [salve](#save).",
            "Para voltar de uma vez à versão salva, use [Descartar alterações](#save).",
        ], [
            "The two curved arrows in the top bar undo and redo one change at a time, such as a knob turned, a block added or removed, an assignment or a command.",
            "- You can go back up to 50 steps in the preset you're on. Turning a knob counts as one step.",
            "- What you change on the unit itself counts too, and the app tells you when you undo one of those changes.",
            "- Switching snapshots isn't a step. Loading another preset starts the count again. Opening a file counts as one step.",
            "- Undo saves nothing. To keep the result, [save](#save).",
            "To go straight back to the saved version, use [Discard changes](#save).",
        ]),
        topic("copy-block", "Copiar um bloco e guardar um padrão", "Copying a block and keeping a default", [
            "- **Copiar um bloco para outro lugar ou outro preset:** escolha o bloco e toque em **Copiar**. Abra o preset de destino, se for outro, e toque em uma posição livre. O modelo, os valores e as atribuições vão juntos. Para substituir um bloco, abra o ⋯ dele.",
            "- **Usar estes valores como padrão**, no ⋯ do bloco, faz o modelo já entrar com eles na próxima vez que você o adicionar.",
            "Se o footswitch ou o pedal da cópia já estiver em uso no preset, o bloco é colado mesmo assim e o app diz o que ficou de fora.",
        ], [
            "- **Copy a block to another place or preset:** select the block and tap **Copy**. Open the other preset if that is where it goes, and tap a free position. The model, the values and the assignments go along. To replace a block, open its ⋯.",
            "- **Save these values as my default**, in the block's ⋯, applies them whenever you add that model again.",
            "If the preset already uses the copied block's footswitch or pedal, the block is still pasted and the app tells you what was left out.",
        ], fig("block_menu", "O menu ⋯ de um bloco", "A block's ⋯ menu")),
        topic("amp-cab", "Amp com cab", "Amp with cab", [
            "Num amp ou num cab, **+ Cab** junta um cab no mesmo bloco. Toque no botão com o nome da outra metade para alternar entre os controles do amp e os do cab. **Cab…** troca ou remove o cab.",
            "Um bloco de cab pode ter **dois cabs**: num cab, toque em **+ Cab** e escolha o segundo. Cada um fica com o seu Pan e Delay. O som de dois cabs juntos não foi medido.",
        ], [
            "On an amp or cab, **+ Cab** adds a cab to the same block. Tap the button with the other half's name to switch between the amp's controls and the cab's. **Cab…** changes or removes the cab.",
            "A cab block can hold **two cabs**: on a cab, tap **+ Cab** and pick the second one. Each gets its own Pan and Delay. How two cabs sound together was not measured.",
        ], fig("two_cabs", "Um bloco com dois cabs", "A block with two cabs")),
        topic("two-paths", "Split, Mixer e caminho B à mão", "Split, Mixer and path B by hand", [
            "Para escolher entradas e saídas, comece pelo [Roteamento](#routing). Aqui ficam os controles de cada parte.",
            "Ponha um bloco na linha de baixo para abrir o caminho B (no celular, toque antes em + Caminho B). O sinal se divide no **Split** e volta a se juntar no **Mixer** (no celular, **S** e **M**). Toque em um deles para ver os controles. Para mudar a posição, arraste-o pela cadeia, ou toque em **Mover** e depois em um dos pontos que acendem. Os blocos do caminho B que estiverem na frente são empurrados junto.",
            "- **Levar para outro preset:** abra a entrada, o split, o mixer ou a saída e toque em **Copiar**. Dá para copiar os quatro. Depois abra o outro preset e toque no botão **Colar** que aparece abaixo da cadeia. A posição do split e do mixer continua a do outro preset, que precisa ter um bloco no caminho B para recebê-los.",
            "Toque em **IN** para o gate da entrada e a origem do sinal, e em **OUT** para o nível e o pan da saída. No Mixer, e no Split em telas largas, quatro botões trocam as saídas: **Juntos**, **A no L, B no R**, **A no R, B no L** e **B pelo Send**.",
            "### Os modos do split",
            "Toque no Split e depois em **Modo** para escolher. A lista diz o que cada um faz.",
            "- **Y:** o sinal inteiro vai para A e para B. Balance A e Balance B escolhem o lado que cada um recebe: esquerdo, direito ou os dois.",
            "- **A/B:** reparte o sinal entre A e B. Route To diz quanto vai para cada um.",
            "- **Crossover:** separa o som por frequência, com os agudos para A e os graves para B. Reverse troca os dois.",
            "- **Dynamic:** separa o som pela força com que você toca, forte para um caminho e fraco para o outro. Reverse troca os dois.",
            "### Linhas em paralelo ou em série",
            "Com um firmware HXtra que tenha More Blocks, a saída tem também o botão **Linhas**. Em paralelo, o sinal se divide no split e se junta no mixer. Em série, a linha de baixo toca depois da de cima, numa cadeia só. Se o mixer estiver no meio da cadeia, há uma terceira opção: em série só depois do mixer.",
            "Com blocos na linha de baixo, o aparelho pode recusar a mudança, e o preset continua como estava. Nesse caso, mude no próprio aparelho: selecione o bloco Output e gire o Lower Knob (botão de baixo), para a direita em série, para a esquerda em paralelo.",
        ], [
            "To choose inputs and outputs, start with [Routing](#routing). Here are the controls of each part.",
            "Put a block on the lower line to open path B (on a phone, tap + Path B first). The signal parts at the **Split** and joins again at the **Mixer** (on a phone, **S** and **M**). Tap either one to see its controls. To move it, drag it along the chain, or tap **Move** and then one of the points that light up. Blocks of path B in its way are pushed along.",
            "- **Take them to another preset:** open the input, the split, the mixer or the output and tap **Copy**. You can copy all four. Then open the other preset and tap the **Paste** button that shows under the chain. The split and the mixer keep their place in that preset, which needs a block on path B to take them.",
            "Tap **IN** for the input gate and source, and **OUT** for the output level and pan. On the Mixer, and on the Split on wide screens, four buttons change the outputs: **Together**, **A left, B right**, **A right, B left** and **B by the Send**.",
            "### The split modes",
            "Tap the Split and then **Mode** to choose. The list says what each one does.",
            "- **Y:** the whole signal goes to A and to B. Balance A and Balance B choose the side each one gets: left, right or both.",
            "- **A/B:** shares the signal between A and B. Route To says how much goes to each one.",
            "- **Crossover:** parts the sound by frequency, the highs to A and the lows to B. Reverse swaps them.",
            "- **Dynamic:** parts the sound by how hard you play, loud to one path and soft to the other. Reverse swaps them.",
            "### Rows in parallel or in series",
            "With an HXtra firmware that has More Blocks, the output also has a **Rows** button. In parallel, the signal divides at the split and comes together at the mixer. In series, the lower row plays after the upper one, as a single chain. If the mixer is in the middle of the chain there is a third choice: in series only after the mixer.",
            "With blocks on the lower row the unit may refuse the change, and the preset stays as it was. Then make it on the unit: select the Output block and turn the Lower Knob, right for series, left for parallel.",
        ], fig("two_paths", "Um preset com dois caminhos", "A preset with two paths"), fig("split_modes", "Os modos do split", "The split modes"),
           fig("path_b", "As saídas, um toque cada, no Mixer", "The outputs, one tap each, on the Mixer")),
        topic("dsp", "DSP e volume", "DSP and volume", [
            "**Previsto** é quanto DSP o HX Stomp calcula que o preset gasta, e é o que ele usa para decidir se cabe mais um bloco. Com firmware customizado, **medido** mostra o gasto real.",
            "Toque em **VOL** para o volume geral e para escolher o que o botão VOLUME do aparelho controla.",
            "As barras IN e OUT mostram os níveis. O firmware original não informa isso. No Android, toque nas barras: o app explica, mede pelo áudio USB e o Android pede acesso ao microfone. Nada é gravado. Com o firmware original, elas ficam paradas pela ponte e [no computador](#computer-differences).",
        ], [
            "**Counted** is the HX Stomp's own estimate of the DSP a preset needs. It uses that figure to decide whether another block fits. With customised firmware, **measured** shows the actual load.",
            "Tap **VOL** for the overall volume and to choose what the unit's VOLUME knob controls.",
            "The IN and OUT bars show the levels. The original firmware doesn't report them. On Android, tap the bars: the app explains, reads the levels from the USB audio, and Android asks for microphone access. Nothing is recorded. On the original firmware they don't move through the bridge or [on a computer](#computer-differences).",
        ]),
    ]),
    section("play", "Tocar: footswitches, pedais e snapshots", "Playing: footswitches, pedals and snapshots", [], [], subs=[
        topic("footswitch", "Ligar um bloco com o pé", "Turning a block on with your foot", [
            "Escolha o bloco e toque em **FS –**. Escolha de FS1 a FS5 e confirme com OK; o FS4 e o FS5 são externos. **Momentâneo** deixa o bloco ligado só enquanto você pisa.",
            "Na mesma janela você define o nome do footswitch no aparelho e a cor do LED. Eles valem para tudo o que esse footswitch controla no preset. Em **Automática**, a cor é a da categoria do bloco.",
            "### Ao segurar um footswitch",
            "Só com HXtra. Na mesma janela, toque em **Ao segurar um footswitch** e escolha qual deles, segurado, liga e desliga o bloco. A seta **›** abre o footswitch inteiro, com o que ele faz **Ao pisar** e **Ao segurar**. Segurando, ele pode não fazer nada, usar uma função do aparelho, ligar e desligar um bloco ou enviar um comando. O que vale para todos os presets o app avisa e pergunta antes de mudar.",
        ], [
            "Select the block and tap **FS –**. Pick FS1 to FS5 and tap OK; FS4 and FS5 are external. **Momentary** keeps the block on only while you hold the switch down.",
            "The same window sets the footswitch's name on the unit and the colour of its LED. They apply to everything that footswitch controls in the preset. With **Automatic**, the colour is the block's category's.",
            "### Holding a footswitch",
            "With HXtra only. In the same window, tap **When a footswitch is held** and pick the one that, held, turns the block on and off. The **›** arrow opens the whole footswitch, with what it does when **Pressed** and when **Held**. Held, it can do nothing, do a function of the unit, turn a block on and off or send a command. When a change applies to every preset, the app says so and asks first.",
        ], fig("footswitch", "Escolhendo o footswitch de um bloco", "Choosing a block's footswitch")),
        topic("controllers", "Mudar um valor com o pedal", "Controlling a value with a pedal", [
            "Toque no valor de um controle e depois em **Controlar com footswitch ou pedal**. Tocar no **nome** do controle abre a mesma janela. Funciona nos blocos, na entrada, no split, no mixer e na saída. Escolha o que mexe no valor:",
            "- **EXP 1 ou EXP 2:** o pedal de expressão varia o valor entre o mínimo e o máximo que você escolher.",
            "- **FS1 a FS5:** o footswitch alterna entre dois valores. O nome e a cor do LED ficam na mesma janela.",
            "- **Ao segurar um footswitch:** com firmware customizado, o valor passa de um limite ao outro cada vez que você segura o footswitch escolhido.",
            "- **Snapshots:** cada snapshot guarda o próprio valor.",
            "- **MIDI CC:** o valor segue o número de CC que você digitar. Para não ter que descobrir o número, ligue o pedal MIDI no tablet ou celular, por USB (direto ou por uma interface MIDI) ou Bluetooth, toque em **Aprender** e mexa o pedal. O app só descobre o número: para controlar o som, o pedal precisa estar ligado ao MIDI do HX Stomp. No computador, veja [O que muda no computador](#computer-differences).",
            "Confirme com OK. Para tirar o controle, escolha **Nada**.",
        ], [
            "Tap a control's value and then **Control with a footswitch or pedal**. Tapping the control's **name** opens the same window. It works on blocks, the input, the split, the mixer and the output. Choose what moves the value:",
            "- **EXP 1 or EXP 2:** the expression pedal moves the value between the minimum and the maximum you choose.",
            "- **FS1 to FS5:** the footswitch switches between two values. Its name and LED colour are in the same window.",
            "- **When a footswitch is held:** with customised firmware, the value goes from one end to the other each time you hold the footswitch you pick.",
            "- **Snapshots:** each snapshot keeps its own value.",
            "- **MIDI CC:** the value follows the CC number you type. To save finding the number out, connect the MIDI pedal to the tablet or phone, by USB (directly or through a MIDI interface) or Bluetooth, tap **Learn** and move the pedal. The app only finds the number out: to control the sound, the pedal has to be connected to the HX Stomp's MIDI. On a computer, see [What differs on a computer](#computer-differences).",
            "Confirm with OK. To take the control away, choose **Nothing**.",
        ], fig("control", "O Drive no pedal de expressão", "Drive on the expression pedal"), fig("midi_learn", "Aprendendo o número de CC de um pedal MIDI", "Learning a MIDI pedal's CC number")),
        topic("snapshots", "Snapshots", "Snapshots", [
            "Toque em um snapshot para ir a ele. Toque de novo no que já está escolhido para renomear, copiar ou mudar a cor. Para colar, vá a outro snapshot, toque nele de novo e escolha a opção **Substituir por**, que traz o nome do snapshot copiado. Colar vale dentro do mesmo grupo de três: 1 a 3, 4 a 6 ou 7 a 9.",
            "A câmera na barra de cima esconde e mostra a linha dos snapshots. Numa tela estreita, essa opção fica no menu ⋮. O app lembra como você deixou. Quando os snapshots não cabem na largura da tela, a linha rola sozinha até o que está tocando sempre que ele muda.",
            "Num HXtra com More Snapshots, os snapshots 4 a 6 aparecem na mesma linha. Num HXtra com nove snapshots, os 7 a 9 também aparecem. Todos são editados do mesmo jeito: knobs, ligar e desligar blocos, pôr e tirar blocos, nome, desfazer, e salvar grava todos. A cor do LED do 4 em diante aparece quando o firmware informa as cores (a partir da versão do HXtra que traz essa função); nos outros ela fica só no 1, 2 e 3. Desfazer uma mudança feita em outro snapshot leva você de volta a ele quando os dois são de grupos diferentes (1 a 3, 4 a 6, 7 a 9).",
            "### Deixar um bloco de fora",
            "Cada snapshot lembra quais blocos estão ligados. Para um bloco não entrar nisso, escolha-o, toque em ⋯ e em **Snapshots: não ligar/desligar**. Trocar de snapshot deixa de ligar e desligar esse bloco.",
            "Na hora da escolha, todos os snapshots passam a guardar o bloco ligado ou desligado como ele está agora. Para voltar atrás, toque em **Snapshots: voltar a ligar/desligar**. Salve o preset para guardar.",
        ], [
            "Tap a snapshot to switch to it. Tap it again to rename it, copy it or change its colour. To paste, go to another snapshot, tap it again and choose the **Paste** option that names the copied snapshot. Pasting works within the same group of three: 1 to 3, 4 to 6 or 7 to 9.",
            "The camera in the top bar hides and shows the snapshots' line. On a narrow screen, this is in the ⋮ menu. The app remembers how you left it. When the snapshots don't fit the screen's width, the line rolls by itself to the one playing each time it changes.",
            "On an HXtra with More Snapshots, snapshots 4 to 6 are on the same line. On an HXtra with nine snapshots, 7 to 9 are there too. All of them are edited the same way: knobs, blocks on and off, blocks added and removed, the name, undo, and a save keeps them all. The LED colour from 4 up is offered when the firmware reports the colours (from the HXtra version that brings it); on the others it stays with 1, 2 and 3. Undoing a change made in another snapshot takes you back to it when the two are in different groups (1 to 3, 4 to 6, 7 to 9).",
            "### Leaving a block out",
            "Each snapshot remembers which blocks are on. To keep a block out of this, select it, tap ⋯ and then **Snapshots: leave its on/off alone**. Switching snapshots no longer turns that block on or off.",
            "When you choose this, every snapshot takes the block's on or off as it is at that moment. To go back, tap **Snapshots: turn it on/off again**. Save the preset to keep it.",
        ], fig("snapshot", "O menu de um snapshot", "A snapshot's menu")),
        topic("tempo", "Andamento", "Tempo", [
            "Menu ⋮ → Andamento e tap, ou toque no BPM da barra quando ele aparece. Toque em TAP no ritmo da música, ou toque no número para digitar. O andamento é salvo com o preset, a não ser que o aparelho esteja configurado para usar o mesmo em todos.",
        ], [
            "Menu ⋮ → Tempo and tap, or tap the BPM in the bar when it is there. Tap TAP in time with the music, or tap the number to type a tempo. The tempo is saved with the preset, unless the unit is set to use the same one for all of them.",
        ], fig("tempo", "A janela do andamento", "The tempo window")),
        topic("commands", "Command Center", "Command Center", [
            "Menu ⋮ → Command Center. O HX Stomp pode mandar comandos MIDI, teclas para o computador ou comandos para ele mesmo:",
            "- **ao carregar o preset:** os seis raios (Instant 1 a 6);",
            "- **ao pisar em um footswitch;**",
            "- **ao mover um pedal de expressão** (o pedal só envia CC).",
            "Toque em um raio, footswitch ou pedal, escolha o que enviar e os valores, e toque em Aplicar. O quadro “O que será enviado” mostra o comando por extenso e o conector por onde ele sai. Os comandos fazem parte do preset, então salve para guardar. Em **Exibição** você escolhe entre o desenho do aparelho e uma lista.",
            "### Copiar e limpar comandos",
            "- **Copiar comando** e **Colar comando**, no comando aberto, levam um comando para outro raio, footswitch ou pedal, até em outro preset. Onde aquele tipo não vale, o botão fica apagado.",
            "- No **⋮** do Command Center ficam **Copiar todos os comandos**, **Colar todos os comandos** e **Limpar todos os comandos…**. Limpar pergunta antes, e [Desfazer](#undo) traz de volta.",
            "- Os valores que cada snapshot guarda para um comando não vão junto na cópia.",
        ], [
            "Menu ⋮ → Command Center. The HX Stomp can send MIDI commands, keys to a computer, or commands to itself:",
            "- **when the preset loads:** the six bolts (Instant 1 to 6);",
            "- **when you press a footswitch;**",
            "- **when you move an expression pedal** (a pedal only sends CC).",
            "Tap a bolt, a footswitch or a pedal, choose what to send and its values, and tap Apply. “What will be sent” spells out the command and the jack it goes through. Commands are part of the preset, so save it to keep them. **View** switches between a drawing of the unit and a list.",
            "### Copying and clearing commands",
            "- **Copy command** and **Paste command**, inside an open command, take it to another bolt, footswitch or pedal, even in another preset. Where that kind isn't allowed, the button is greyed out.",
            "- The Command Center's **⋮** has **Copy all commands**, **Paste all commands** and **Clear all commands…**. Clearing asks first, and [Undo](#undo) brings them back.",
            "- A copy doesn't carry the values each snapshot keeps for a command.",
        ], fig("commands", "O Command Center", "The Command Center"), fig("command", "Um comando aberto", "An open command"), fig("commands_menu", "Todos os comandos de uma vez", "All the commands at once")),
    ]),
    section("presets", "Presets", "Presets", [], [], subs=[
        topic("preset-list", "A lista", "The list", [
            "Toque no nome do preset para abrir a lista e escolha qual carregar. Se o atual tiver alterações, o app pergunta se você quer salvar.",
            "Segure um preset da lista para copiar, mover, renomear, exportar ou apagar (no computador, clique e segure).",
        ], [
            "Tap the preset's name to open the list, then tap a preset to load it. If the current one has unsaved changes, the app asks if you want to save them.",
            "Hold a preset in the list to copy, move, rename, export or delete it (on a computer, click and hold).",
        ], fig("presets", "A lista de presets", "The list of presets"), fig("preset_menu", "Segurando um preset", "Holding a preset")),
        topic("save", "Salvar e descartar", "Saving and discarding", [
            "- **Salvar** (o disquete) abre uma janela com o nome e a posição. O preset que estiver nessa posição será substituído, e o app avisa qual é.",
            "- **Salvar como…**, no menu ⋮, abre a mesma janela, para guardar em outra posição.",
            "- **Descartar alterações…**, no menu ⋮, joga fora tudo o que não foi salvo e volta à última versão salva. Para voltar um passo de cada vez, use [Desfazer](#undo).",
        ], [
            "- **Save** (the floppy disk) opens a window with the name and the position. Whatever preset is in that position will be replaced, and the app tells you which one.",
            "- **Save as…**, in the ⋮ menu, opens the same window, for saving to another position.",
            "- **Discard changes…**, in the ⋮ menu, throws away everything unsaved and goes back to the last saved version. To go back one step at a time, use [Undo](#undo).",
        ], fig("save_as", "Salvar no aparelho", "Saving to the unit")),
        topic("move-preset", "Copiar, mudar de lugar e apagar", "Copying, moving and deleting", [
            "**Copiar:** segure um preset → Copiar. Depois segure a posição de destino → Colar. O preset que estava lá é substituído, e não dá para desfazer.",
            "**Mover:** segure um preset → Mover para outra posição… e toque no destino. Com **Mover para cá**, os presets do caminho andam uma posição. Com **Trocar de lugar**, só os dois mudam. Nenhum preset é apagado. Se um deles tem snapshots que o firmware do aparelho não guarda, o app pergunta antes.",
            "**Apagar:** segure um preset → Apagar…. A posição vira um “New Preset” vazio, e não dá para desfazer. Os outros presets ficam onde estão.",
            "Se o cabo cair no meio de uma mudança, reconecte e toque em Terminar. O HXpad guarda uma cópia dos presets. Com **Agora não**, a cópia continua guardada e o app pergunta de novo na próxima conexão.",
        ], [
            "**Copy:** hold a preset → Copy. Then hold the destination → Paste. This replaces the preset that was there and can't be undone.",
            "**Move:** hold a preset → Move to another position… and tap where it goes. **Move here** shifts the presets in between by one position. **Swap places** only affects the two. No preset is erased. If one of them has snapshots the unit's firmware doesn't keep, the app asks first.",
            "**Delete:** hold a preset → Delete…. The position becomes an empty “New Preset”, and this can't be undone. The other presets stay where they are.",
            "If the cable comes out during a move, reconnect and tap Finish. HXpad keeps a copy of the presets. With **Not now** the copy is kept and the app asks again the next time you connect.",
        ], fig("preset_move", "Mover ou trocar de lugar", "Move here or swap places")),
        topic("files", "Arquivos e HX Edit", "Files and HX Edit", [
            "- **Exportar para arquivo** guarda o preset em `.hxp`, no formato do próprio aparelho.",
            "- **Exportar para o HX Edit** guarda em `.hlx`. Esse formato só tem os snapshots 1 a 3: se o preset tiver do 4 em diante, o app avisa que eles não vão junto. As duas linhas em série também não vão: no arquivo elas ficam em paralelo, e o app avisa.",
            "- **Menu ⋮ → Abrir arquivo…** abre um preset (`.hxp`, `.hlx`), um backup do HXpad (`.zip`) ou do HX Edit (`.hxb`), e [setlists e bundles](#setlists) do HX Edit (`.hls`, `.hlb`).",
            "Um preset avulso abre no lugar do que você está editando, mas nada é gravado. Ouça e, se gostar, salve. Se alguma coisa do arquivo não couber no HX Stomp, o app lista o que ficou de fora. Os snapshots do 4 em diante passam a ser os do arquivo, ou nenhum.",
        ], [
            "- **Export to a file** saves the preset as `.hxp`, the unit's own format.",
            "- **Export for HX Edit** saves it as `.hlx`. That format only has snapshots 1 to 3: if the preset has any from 4 up, the app says they are not included. Rows in series don't go either: in the file they are in parallel, and the app says so.",
            "- **Menu ⋮ → Open a file…** opens a preset (`.hxp`, `.hlx`), a backup from HXpad (`.zip`) or HX Edit (`.hxb`), and HX Edit's [setlists and bundles](#setlists) (`.hls`, `.hlb`).",
            "A single preset opens in place of the one you're editing, but isn't saved, so you can listen before deciding. If something in the file isn't supported on the HX Stomp, the app lists what was left out. The snapshots from 4 up become the ones in the file, or none.",
        ]),
        topic("setlists", "Setlists do HX Edit", "HX Edit's setlists", [
            "- **Abrir:** menu ⋮ → Abrir arquivo… e escolha o `.hls` ou o `.hlb`. O app mostra os presets do arquivo.",
            "- **Um preset só:** toque nele para abrir e ouvir. Ele só fica guardado se você salvar.",
            "- **Restaurar tudo…:** grava no aparelho os presets que estiverem diferentes, por cima dos que estão nessas posições. O app relê cada um depois de gravar e avisa se algum não ficou. [Faça um backup](#backup) antes.",
            "- Num bundle com mais de um setlist com presets, dá para pegar só um preset por vez.",
            "- **Exportar:** menu ⋮ → **Exportar a setlist (.hls)…** grava os presets do aparelho num arquivo. Se algum preset não fosse voltar igual, nada é gravado e o app diz quais são. **Exportar como bundle (.hlb)…** faz o mesmo, no formato de bundle.",
            "A troca desses arquivos com o HX Edit ainda não foi testada.",
        ], [
            "- **Open:** menu ⋮ → Open a file… and pick the `.hls` or `.hlb`. You'll see the presets in the file.",
            "- **A single preset:** tap it to open and listen. It isn't kept unless you save it.",
            "- **Restore everything…:** writes the presets that differ to the unit, over the ones in those positions. The app reads each one back after saving it and tells you if one was not kept. [Make a backup](#backup) first.",
            "- From a bundle with presets in more than one setlist, you can only take one preset at a time.",
            "- **Export:** menu ⋮ → **Export the setlist (.hls)…** saves the unit's presets to a file. If any preset wouldn't come back the same, nothing is written and the app says which. **Export as a bundle (.hlb)…** does the same in the bundle format.",
            "Exchanging these files with HX Edit hasn't been tried yet.",
        ], fig("setlist_restore", "Antes de restaurar um setlist", "Before restoring a setlist")),
    ]),
    section("backup", "Backup e restauração", "Backup and restore", [
        "**Menu ⋮ → Fazer backup do aparelho** guarda num só arquivo todos os presets, os IRs e as configurações globais. No Android, ele pode ficar na memória do tablet ou celular, no Google Drive ou em outro app de arquivos. No computador, você escolhe a pasta. Não desconecte o cabo até terminar.",
        "! Guarde uma cópia em outro lugar também. Se você perder o tablet, o celular ou o computador, perde o backup que só estava nele.",
    ], [
        "**Menu ⋮ → Back up the unit** saves all your presets, IRs and Global Settings in a single file. On Android you can put it on the tablet or phone, on Google Drive or in another files app. On a computer you choose the folder. Don't unplug the cable until it finishes.",
        "! Keep a copy somewhere else too. If the tablet, phone or computer is lost, a backup stored only there goes with it.",
    ], subs=[
        topic("restore", "Restaurar", "Restoring", [
            "Menu ⋮ → Abrir arquivo… e escolha o backup. O app mostra os presets que estão nele.",
            "- **Um preset só:** toque nele para abrir e ouvir. Ele só fica guardado se você salvar.",
            "- **Restaurar tudo…:** grava tudo o que estiver diferente do aparelho e substitui os presets e IRs dessas posições. Cada preset é relido depois de gravado, e o app avisa se algum não ficou.",
            "Restaurar não apaga nada: presets e IRs em posições que o backup deixou vazias continuam lá. O nível do botão VOLUME também não muda.",
            "O backup do HX Edit (`.hxb`) restaura os presets e as configurações globais, menos o Global EQ e o nível do VOLUME. Ele não traz os IRs.",
        ], [
            "Menu ⋮ → Open a file… and pick the backup. You'll see a list of its presets.",
            "- **A single preset:** tap it to open and listen. It isn't kept unless you save it.",
            "- **Restore everything…:** writes everything that differs from the unit, replacing the presets and IRs in those positions. Each preset is read back after it is saved, and the app tells you if one was not kept.",
            "Restoring erases nothing: presets and IRs in positions the backup left empty stay. The VOLUME knob's level does not change either.",
            "An HX Edit backup (`.hxb`) restores the presets and the Global Settings, except the Global EQ and the VOLUME level. The IRs don't come with it.",
        ], fig("restore", "A confirmação antes de restaurar tudo", "Confirming before restoring everything")),
    ]),
    section("irs", "IRs e TONE3000", "IRs and TONE3000", [
        "Adicione um bloco de IR e toque no nome do IR para abrir a lista do aparelho.",
        "- **Importar arquivo .wav:** escolha um ou vários arquivos. Cada um vai para o primeiro slot livre, de 128, e o bloco passa a usar o primeiro deles.",
        "- **Toque em ⋮ ao lado de um IR** para renomear, remover, **Exportar para um arquivo .wav** ou **Copiar ou mover para outro slot…**. Se o slot de destino já tiver um IR, o app avisa que ele será substituído.",
        "- **Aba TONE3000:** busque e baixe IRs feitos por outros músicos. Precisa de internet e de uma conta gratuita lá. Toque em Entrar no TONE3000 com um código e abra tone3000.com/activate num celular ou computador. O site primeiro pede para você entrar na conta, e pode mandar um código por e-mail só para isso. Depois ele pede o código que está na tela do app. Em **Escolher no site do TONE3000**, o site abre por cima do app (no computador, no navegador), e o tone que você escolher lá volta para o HXpad.",
        "! Os presets chamam um IR pelo número do slot. Se você mover ou remover um IR, eles não o acompanham, e o bloco pode tocar outro IR ou ficar sem som.",
        "Capturas NAM (`.nam`) só funcionam com [firmware customizado](#hxtra), no bloco NAM A2 Lite. No controle **Model** dele você abre a mesma lista, importa o arquivo ou baixa do TONE3000. Só servem capturas A2 do tamanho Lite, a 48 kHz, e cada uma ocupa um slot de IR.",
    ], [
        "Add an IR block and tap the IR's name to open the unit's list.",
        "- **Import a .wav file:** pick one or several files. Each goes into the first free slot out of 128, and the block switches to the first of them.",
        "- **Tap ⋮ next to an IR** to rename it, remove it, **Export to a .wav file** or **Copy or move to another slot…**. If that slot already holds an IR, the app tells you it will be replaced.",
        "- **TONE3000 tab:** search and download IRs made by other musicians. It needs the internet and a free account there. Tap Sign in to TONE3000 with a code and open tone3000.com/activate on a phone or computer. The site first asks you to sign in, and may e-mail you a code just for that. Then it asks for the code on the app's screen. With **Choose on TONE3000's site**, the site opens over the app (on a computer, in the browser), and the tone you choose there comes back to HXpad.",
        "! Presets call an IR by its slot number. If you move or remove one, they don't follow it, and the block may play another IR or make no sound.",
        "NAM captures (`.nam`) only work with [customised firmware](#hxtra), in the NAM A2 Lite block. Its **Model** control opens the same list, where you import the file or download from TONE3000. Only A2 captures of the Lite size at 48 kHz play, and each takes an IR slot.",
    ], figs=[fig("irs", "A lista de IRs", "The IR list"), fig("tones", "A aba TONE3000", "The TONE3000 tab"), fig("ir_actions", "As opções de um IR", "An IR's options")]),
    section("settings", "Configurações globais", "Global Settings", [
        "Menu ⋮ → Configurações globais. Elas valem para todos os presets, e **cada mudança já fica gravada**, sem passar por Salvar.",
        "As páginas são as mesmas do menu do aparelho, com entradas e saídas, preferências, MIDI e andamento, footswitches, pedais de expressão, telas e o EQ global. A busca no topo procura em todas elas.",
        "Um ajuste que o app não pode mudar aparece apagado: mude no próprio aparelho.",
        "Se o som mudou em todos os presets de uma vez, confira aqui o nível das entradas e saídas e o EQ global.",
    ], [
        "Menu ⋮ → Global Settings. They apply to every preset, and **changes are stored as you make them**, without tapping Save.",
        "The pages match the unit's own menu, with inputs and outputs, preferences, MIDI and tempo, footswitches, expression pedals, displays and the Global EQ. The search at the top looks through all of them.",
        "A setting the app cannot change is greyed out: change it on the unit.",
        "If every preset suddenly sounds different, check the input and output levels and the Global EQ.",
    ], figs=[fig("settings", "Entradas e saídas", "Inputs and outputs"), fig("settings_eq", "O EQ global", "The Global EQ")]),
    section("bridge", "Conectar pela rede: o Bridge", "Over the network: the Bridge", [
        "O HX Stomp não tem Wi-Fi. O HXpad Bridge (a ponte) é um programa para o computador. Você liga o HX Stomp no USB do computador, e o app fala com ele pela rede de casa.",
        "**Ele existe essencialmente para o desenvolvimento do app, mas pode ser usado de forma prática.** Para tocar, prefira o cabo direto no tablet ou celular.",
        "Se o computador já tem o HXpad, o [Controle remoto](#computer-remote) faz o mesmo sem o programa Bridge.",
        "Uma ponte sem fio pequena, com um ESP32 no lugar do computador, está nos planos, mas ainda não existe.",
    ], [
        "The HX Stomp has no Wi-Fi. HXpad Bridge is a program for your computer. You plug the HX Stomp into the computer's USB port, and the app talks to it over your home network.",
        "**It was made mainly for developing the app, but you can use it day to day.** For playing, we still recommend plugging the cable straight into the tablet or phone.",
        "If the computer already has HXpad, its [remote control](#computer-remote) does the same without the Bridge program.",
        "A small wireless bridge based on an ESP32, with no computer needed, is planned but doesn't exist yet.",
    ], figs=[window("ready", "A janela da ponte, pronta para o app. O código e o endereço desta figura são inventados",
                    "The bridge's window, ready for the app. The code and address in this picture are made up")], subs=[
        topic("bridge-tested", "Em que sistemas funciona", "Which systems it works on", [
            "- **Mac com Apple silicon:** testado num Mac de verdade, com um HX Stomp. Um tablet Android leu o QR code com a câmera e editou pelo Wi-Fi.",
            "- **Mac Intel:** ainda não testado.",
            "- **Linux e Windows:** o programa só foi aberto nas máquinas de teste do GitHub. Nenhuma pessoa usou ainda.",
            "- No **Windows**, ainda não testado: com o driver da Line 6 instalado, a ponte pode conseguir abrir o aparelho sem trocar nada, com o HX Edit fechado. Não use o Zadig nesse caso: pode quebrar o que já funciona. Sem esse driver, o menu do ícone oferece **Preparar o Windows**.",
            f"Os detalhes de cada sistema estão no [guia do Bridge]({REPO}/blob/main/docs/BRIDGE.pt-BR.md).",
        ], [
            "- **Mac with Apple silicon:** tried on a real Mac with an HX Stomp. An Android tablet read the QR code with its camera and edited over Wi-Fi.",
            "- **Intel Mac:** not tested yet.",
            "- **Linux and Windows:** the program has only been started on GitHub's test machines. No person has used it yet.",
            "- On **Windows**, not tried yet: with Line 6's driver installed, the bridge may open the unit with no change, once HX Edit is closed. Don't use Zadig there: it may break what already works. Without that driver, the icon's menu offers **Prepare Windows**.",
            f"The [Bridge guide]({REPO}/blob/main/docs/BRIDGE.md) covers each system in detail.",
        ]),
        topic("bridge-install", "Instalar no computador", "Installing it on the computer", [
            f"Baixe o do seu computador: [Mac com Apple silicon]({BRIDGE}mac-arm64.zip), [Mac Intel]({BRIDGE}mac-x64.zip), [Windows]({BRIDGE}windows-x64.zip), [Debian ou Ubuntu]({BRIDGE}linux-x64.deb), [Raspberry Pi de 64 bits]({BRIDGE}linux-arm64.deb). Os outros arquivos estão na [página do Bridge]({REPO}/releases/tag/bridge). Não precisa instalar Java.",
            "### Mac",
            "- Descompacte o arquivo e abra o **HXpad Bridge**. Se quiser, antes leve-o para Aplicativos.",
            "- O programa não é assinado, então o macOS bloqueia na primeira vez. Feche o aviso, vá em Ajustes do Sistema → Privacidade e Segurança, role até Segurança e clique em **Abrir Mesmo Assim**.",
            "- Desde o macOS 15, clicar com o botão direito e escolher Abrir já não libera o programa. No macOS 14 ou mais antigo ainda funciona.",
            "- Se o macOS perguntar sobre a rede local ou sobre aceitar conexões, permita.",
            "### Windows",
            "- Descompacte o arquivo e abra `hxpad-bridge\\hxpad-bridge.exe`.",
            "- O Windows pode avisar que o editor é desconhecido. Se o firewall perguntar, permita redes privadas.",
            "- Se o computador nunca teve o driver da Line 6, escolha **Preparar o Windows** no menu do ícone. Ele dá à interface de controle do HX Stomp o driver WinUSB que o próprio Windows já tem, e pede um administrador uma vez. Ainda não testado num PC com Windows.",
            "### Linux",
            "- Instale o pacote `.deb` e abra **HXpad Bridge** no menu de aplicativos.",
            "- Depois de instalar, tire o HX Stomp do USB e ligue de novo.",
            "Feche o HX Edit, o Line 6 Updater e o HXpad do computador antes de usar, porque o aparelho só fala com um programa por vez.",
        ], [
            f"Download the one for your computer: [Mac with Apple silicon]({BRIDGE}mac-arm64.zip), [Intel Mac]({BRIDGE}mac-x64.zip), [Windows]({BRIDGE}windows-x64.zip), [Debian or Ubuntu]({BRIDGE}linux-x64.deb), [64-bit Raspberry Pi]({BRIDGE}linux-arm64.deb). The other files are on the [Bridge page]({REPO}/releases/tag/bridge). You don't need to install Java.",
            "### Mac",
            "- Unzip the file and open **HXpad Bridge**. You can move it to Applications first if you like.",
            "- The program isn't signed, so macOS blocks it the first time. Close the warning, go to System Settings → Privacy & Security, scroll down to Security and click **Open Anyway**.",
            "- Since macOS 15, right-clicking and choosing Open no longer lets the program through. On macOS 14 and older it still does.",
            "- If macOS asks about the local network or about accepting connections, allow it.",
            "### Windows",
            "- Unzip the file and open `hxpad-bridge\\hxpad-bridge.exe`.",
            "- Windows may warn you about an unknown publisher. If the firewall asks, allow private networks.",
            "- If the computer never had Line 6's driver, choose **Prepare Windows** in the icon's menu. It gives the HX Stomp's control interface the WinUSB driver that Windows already has, and asks for an administrator once. Not tried on a Windows PC yet.",
            "### Linux",
            "- Install the `.deb` package and open **HXpad Bridge** from the applications menu.",
            "- After installing, unplug the HX Stomp's USB cable and plug it back in.",
            "Quit HX Edit, Line 6 Updater and HXpad on the computer before you use it, because the unit can only talk to one program at a time.",
        ]),
        topic("bridge-command", "Instalar pelo terminal (Mac e Linux)", "Installing from a terminal (Mac and Linux)", [
            "Um comando baixa a versão certa para o seu computador, confere o arquivo e instala na sua pasta, sem pedir senha de administrador:",
            f"`{INSTALL}`",
            "No fim ele mostra como abrir a ponte. No Linux, mostra também o que ainda falta fazer como administrador para o computador abrir o HX Stomp.",
            "Para remover, feche a ponte e rode:",
            f"`{INSTALL} -s -- --uninstall`",
            f"O código de pareamento fica guardado no computador. Quem quiser pode [ler o script]({REPO}/blob/main/docs/bridge.sh) antes de rodar.",
        ], [
            "One command downloads the right version for your computer, checks the file and installs it in your home folder, without asking for an administrator password:",
            f"`{INSTALL}`",
            "When it finishes it tells you how to open the bridge. On Linux it also lists what an administrator still has to do so the computer can open the HX Stomp.",
            "To remove it, quit the bridge and run:",
            f"`{INSTALL} -s -- --uninstall`",
            f"The pairing code stays on the computer. You can [read the script]({REPO}/blob/main/docs/bridge.sh) before you run it.",
        ]),
        topic("bridge-program", "O ícone e a janela", "The icon and the window", [
            "A ponte fica na barra de menus do Mac, ou perto do relógio no Windows e no Linux. O desenho do ícone mostra como ela está. No Mac ele tem uma cor só, e você reconhece pela forma.",
            "A janela abre quando você abre o programa. **Fechar a janela deixa a ponte funcionando.**",
            "- **Abrir o menu:** no Mac, clique no ícone. No Windows e no Linux, clique com o botão direito. Um clique comum abre a janela.",
            "- **O que o menu tem:** o estado, quem está conectado, Desconectar, Mostrar código, Abrir junto com o computador, Novo código e Sair.",
            "- **Mostrar código** traz a janela de volta.",
            "- **Desconectar** tira o tablet ou celular que está usando a ponte.",
            "- **Abrir junto com o computador** faz a ponte iniciar sozinha, só com o ícone. No Mac, leve o programa para Aplicativos antes.",
            "- **Novo código** troca o código de pareamento. Todos os tablets e celulares pareados precisam parear de novo.",
            "- **Sair** fecha a ponte, e o app perde o HX Stomp.",
            "No Windows, um ícone novo fica escondido atrás da setinha **^**, perto do relógio. Arraste-o para fora para deixar sempre à vista.",
            "No Linux com GNOME, muitas vezes não há lugar para o ícone. A ponte vira uma janela comum: deixe-a aberta, mesmo minimizada. Se você fechar, ela pergunta antes de parar.",
        ], [
            "The bridge sits in the menu bar on a Mac, or by the clock on Windows and Linux. The shape in the icon tells you how it is doing. On a Mac the icon has a single colour, so go by the shape.",
            "The window opens when you start the program. **Closing the window leaves the bridge running.**",
            "- **Open the menu:** on a Mac, click the icon. On Windows and Linux, right-click it. A plain click opens the window.",
            "- **What the menu has:** the state, who is connected, Disconnect, Show code, Start with the computer, New code and Quit.",
            "- **Show code** brings the window back.",
            "- **Disconnect** sends away the tablet or phone that is using the bridge.",
            "- **Start with the computer** starts the bridge by itself, with only the icon. On a Mac, move the program to Applications first.",
            "- **New code** changes the pairing code. Every paired tablet and phone has to pair again.",
            "- **Quit** closes the bridge, and the app loses the HX Stomp.",
            "Windows hides a new icon behind the **^** arrow by the clock. Drag it out to keep it in sight.",
            "Linux with GNOME often has no place for the icon. The bridge is then an ordinary window, so keep it open, minimised if you like. If you close it, it asks before it stops.",
        ], ICONS, window("connected", "Com um tablet conectado", "With a tablet connected")),
        topic("bridge-update", "Atualizar a ponte", "Updating the bridge", [
            "Quando sai uma versão nova da ponte, a janela mostra **Atualizar** no alto, e o menu do ícone também. O app também avisa, ao conectar, quando a ponte em uso está antiga ou não funciona com ele. O aviso só aparece quando a própria ponte mudou: uma versão nova só do app não pede nada no computador.",
            "- **Mac e Linux, instalada pelo comando do terminal:** toque em **Atualizar** no app, ou clique em **Atualizar** na janela da ponte. O computador baixa a versão nova, confere o arquivo e abre a ponte de novo. O app perde o HX Stomp por um momento e conecta outra vez sozinho.",
            "- **Windows:** o botão baixa a versão nova, confere o arquivo, troca a pasta do programa e abre de novo (ainda não testado num PC com Windows). Se não puder, abre esta página.",
            "- **Pacote .deb ou programa em outra pasta:** a atualização é feita no computador, e o botão abre esta página. Feche a ponte, baixe a versão nova em [Instalar no computador](#bridge-install) e ponha no lugar da antiga.",
            "- **Versão antiga, que ainda não tem o botão:** no Mac e no Linux, rode o comando do terminal, feche a ponte e abra de novo. Nos outros casos, baixe a versão nova.",
            f"`{INSTALL}`",
            "O código de pareamento continua o mesmo, e nada muda no HX Stomp. A ponte não atualiza durante a instalação de um firmware.",
            "Para saber da versão nova, a ponte consulta o GitHub ao abrir e uma vez por dia. Ela não envia nada seu. Para desligar a consulta, abra a ponte com `--no-update-check`: ela também deixa de se atualizar pelo app.",
        ], [
            "When a new version of the bridge is out, its window shows **Update** at the top, and so does the icon's menu. The app also tells you, as it connects, when the bridge in use is an old one or does not work with it. You only see this when the bridge itself has changed: a new version of the app alone asks for nothing on the computer.",
            "- **Mac and Linux, installed with the terminal command:** tap **Update** in the app, or click **Update** in the bridge's window. The computer downloads the new version, checks the file and opens the bridge again. The app loses the HX Stomp for a moment and connects again by itself.",
            "- **Windows:** the button downloads the new version, checks the file, replaces the program's folder and opens it again (not tried on a Windows PC yet). When it can't, it opens this page.",
            "- **The .deb package, or a program kept in another folder:** the update is done on the computer, and the button opens this page. Quit the bridge, download the new version from [Installing it on the computer](#bridge-install) and put it in place of the old one.",
            "- **An old version that has no such button yet:** on Mac and Linux, run the terminal command, quit the bridge and open it again. Otherwise, download the new version.",
            f"`{INSTALL}`",
            "The pairing code stays the same, and nothing changes on the HX Stomp. The bridge does not update while a firmware is being installed.",
            "To know about a new version, the bridge asks GitHub when it opens and once a day. It sends nothing of yours. To turn that off, start the bridge with `--no-update-check`: it then does not update from the app either.",
        ]),
        topic("bridge-pair", "Parear o app", "Pairing the app", [
            "- Deixe o tablet ou celular no mesmo Wi-Fi do computador, sem nada no USB dele.",
            "- Na primeira tela, toque em **Conectar pela rede**.",
            "- Toque na ponte que aparecer na lista, ou em **Ler QR code**. A câmera abre.",
            "- Aponte a câmera para o QR code na janela da ponte, na tela do computador.",
            "- Se você começou pela lista, o app já conecta. Pelo botão, ele mostra o endereço da ponte: confira e toque em **Conectar**.",
            "O Android pede a câmera só nesse momento. A imagem é lida no próprio tablet ou celular e não sai dele.",
            "Para digitar em vez de ler, toque em **Cancelar** na tela da câmera e preencha o código de pareamento, e o endereço se ele não estiver lá.",
            "Você só faz isso uma vez. Depois é só tocar na ponte salva. Se o Android fechar o app em segundo plano, ele volta a se conectar à mesma ponte quando você retorna. Ela atende um tablet ou celular por vez, e para liberar você vai em Sobre → Desconectar.",
            "! Quem tem o código pode mudar tudo no seu HX Stomp. Não publique fotos da janela da ponte. Se o código vazar, escolha **Novo código** na ponte.",
        ], [
            "- Put the tablet or phone on the same Wi-Fi as the computer, with nothing plugged into its USB port.",
            "- On the first screen, tap **Connect over the network**.",
            "- Tap the bridge when it shows up in the list, or tap **Scan QR code**. The camera opens.",
            "- Point it at the QR code in the bridge's window on the computer screen.",
            "- If you started from the list, the app connects straight away. From the button, it shows the bridge's address: check it and tap **Connect**.",
            "Android asks for the camera only at this point. The picture is read on the tablet or phone and never leaves it.",
            "To type instead of scanning, tap **Cancel** on the camera screen and fill in the pairing code, and the address if it isn't there.",
            "You only do this once. After that, tap the saved bridge. If Android closes the app in the background, it connects to the same bridge again when you return. It serves one tablet or phone at a time, and About → Disconnect frees it.",
            "! Anyone with the code can change everything on your HX Stomp, so don't post pictures of the bridge's window. If the code leaks, choose **New code** on the bridge.",
        ], fig("network", "Conectar pela rede", "Connecting over the network")),
        topic("bridge-terminal", "Usar no terminal", "Using it in a terminal", [
            "Num computador sem tela, a ponte roda no terminal sozinha. Com tela, acrescente `--terminal` para ficar sem ícone e sem janela:",
            "- `hxpad-bridge --terminal` mostra o endereço, o código e o QR code, e conta o que acontece. Ctrl+C para a ponte.",
            "- `hxpad-bridge code` mostra o código outra vez.",
            "O comando `hxpad-bridge` vem da instalação pelo terminal ou do pacote `.deb`. No Windows, use o `hxpad-bridge-cli.exe`, na mesma pasta do programa.",
        ], [
            "On a computer with no screen, the bridge runs in the terminal by itself. With a screen, add `--terminal` to leave out the icon and the window:",
            "- `hxpad-bridge --terminal` shows the address, the code and the QR code, and reports what happens. Ctrl+C stops the bridge.",
            "- `hxpad-bridge code` shows the code again.",
            "The `hxpad-bridge` command comes with the terminal install or the `.deb` package. On Windows, use `hxpad-bridge-cli.exe`, in the same folder as the program.",
        ]),
        topic("bridge-problems", "Se a ponte não conectar", "If the bridge does not connect", [
            "Quando algo está errado, a janela diz o que é e o ícone muda.",
            "- **Nenhuma ponte respondeu:** confira se o programa está aberto no computador e se os dois estão no mesmo Wi-Fi. Redes de convidados costumam impedir que um aparelho veja o outro, e o firewall do computador pode bloquear a conexão.",
            "- **A ponte não aparece na lista:** leia o QR code ou digite o endereço. No Windows, permita a ponte no firewall em redes privadas.",
            "- **O app diz que a ponte é antiga demais, ou que o app é antigo demais:** os dois precisam se entender para conectar. Atualize o que ele indicar: [Atualizar a ponte](#bridge-update), ou o app em Sobre → Procurar atualização.",
            "- **A ponte não encontrou o HX Stomp:** veja se ele está ligado e no USB do computador, e feche o HX Edit, o Line 6 Updater e o HXpad do computador.",
            "- **A ponte já está em uso:** no outro aparelho, Sobre → Desconectar.",
            "- **A conexão cai de vez em quando:** o HX Stomp encerra a conexão depois de uns quatro segundos sem resposta do app. Chegue mais perto do roteador.",
        ], [
            "When something is wrong, the window says what it is and the icon changes.",
            "- **No bridge answered:** check that the program is running on the computer and that both are on the same Wi-Fi. Guest networks often keep devices from seeing each other, and the computer's firewall may be blocking the connection.",
            "- **The bridge isn't in the list:** scan the QR code or type the address. On Windows, let the bridge through the firewall on private networks.",
            "- **The app says the bridge is too old, or that the app is too old:** the two have to understand each other to connect. Update the one it names: [Updating the bridge](#bridge-update), or the app in About → Check for updates.",
            "- **The bridge did not find the HX Stomp:** make sure it is on and plugged into the computer, and quit HX Edit, Line 6 Updater and HXpad on the computer.",
            "- **The bridge is already in use:** on the other device, About → Disconnect.",
            "- **The connection drops now and then:** the HX Stomp hangs up after about four seconds without hearing from the app. Move closer to the router.",
        ], window("busy", "Outro programa está com o HX Stomp (janela no Windows)", "Another program has the HX Stomp (the window on Windows)")),
    ]),
    section("firmware", "Firmware", "Firmware", [
        "O HXpad foi feito para o firmware **3.80 do HX Stomp**. Em Sobre você vê o que o seu aparelho roda. Em outra versão ou modelo, o app avisa, mostra os presets e não grava nada que não reconheça.",
        "O app foi testado com o firmware original rodando na memória temporária do HX Stomp. Com ele instalado, o teste ainda não foi feito.",
        "HX Stomp XL, HX Effects e Helix não foram testados.",
    ], [
        "HXpad was made for firmware **3.80 on the HX Stomp**. You can see what your unit runs in About. On any other version or model, the app warns you, shows the presets and won't write anything it doesn't recognise.",
        "The app has been tested with the original firmware running from the HX Stomp's temporary memory. It hasn't been tested with that firmware installed yet.",
        "HX Stomp XL, HX Effects and Helix have not been tested.",
    ], subs=[
        topic("install-firmware", "Instalar um firmware", "Installing a firmware", [
            "! Só faça isto se precisar, e por sua conta e risco. Antes, leia [Antes de tudo](#warning) e faça um [backup](#backup).",
            "- Ligue o HX Stomp na fonte dele, numa tomada confiável. Se a energia estiver instável, deixe para outro dia.",
            "- Em Sobre → Instalar firmware, toque em Escolher e pegue o arquivo `.hxf`.",
            "- **Conferir** percorre todo o processo sem gravar nada. Quando terminar, desligue e ligue o HX Stomp.",
            "- **Instalar** grava o firmware e leva vários minutos. É normal o aparelho reiniciar sozinho.",
            "- Não desligue nada nem tire o cabo até o app dizer que terminou.",
            "Pela ponte, o arquivo vai inteiro para o computador antes de começar, e a gravação continua mesmo se o Wi-Fi cair. Já instalamos um firmware assim. Com o cabo direto no tablet ou celular, o app trabalha com uma cópia própria do arquivo, que ele apaga no final: deixe uns 50 MB livres. Essa forma ainda não foi testada. No computador com o cabo, já instalamos um firmware uma vez, num Mac.",
        ], [
            "! Only do this if you need to, and at your own risk. First read [Before anything else](#warning) and make a [backup](#backup).",
            "- Plug the HX Stomp into its own power supply, on a reliable outlet. If your power has been flickering, leave it for another day.",
            "- In About → Install firmware, tap Choose and pick the `.hxf` file.",
            "- **Check** runs through the whole process without writing anything. Turn the HX Stomp off and on afterwards.",
            "- **Install** writes the firmware and takes several minutes. The unit will restart by itself, which is normal.",
            "- Don't turn anything off or unplug the cable until the app says it has finished.",
            "Through the bridge, the whole file is copied to the computer before it starts, so the install carries on even if the Wi-Fi drops. We have installed firmware this way. With the cable plugged straight into the tablet or phone, the app works from its own copy of the file and deletes it at the end, so keep about 50 MB free. This way hasn't been tested yet. From a computer over the cable, we have installed firmware once, on a Mac.",
        ], fig("install", "Antes de instalar", "Before installing"), fig("installing", "Durante a gravação", "During the install")),
        topic("recover", "Se a instalação parar no meio", "If the install stops halfway", [
            "- Desligue o HX Stomp.",
            "- Ligue segurando **PAGE >**. Ele entra no modo de atualização.",
            "- Instale de novo.",
            "O HXpad nunca grava o bootloader, que é o que faz esse modo funcionar. Por isso a recuperação deve ser possível, mas não há garantia.",
        ], [
            "- Turn the HX Stomp off.",
            "- Hold **PAGE >** while you turn it on. It starts in update mode.",
            "- Install again.",
            "HXpad never writes to the bootloader, which is what makes update mode work. That should let you recover, but there is no guarantee.",
        ]),
        topic("hxtra", "O que muda com o HXtra", "What HXtra adds", [
            "O [HXtra](https://github.com/wisemandenny/hxtra) é um firmware customizado feito por outro projeto. Quando o app o encontra, mostra também:",
            "- até 16 blocos por preset, se a opção More Blocks estiver ligada, e as [duas linhas em série](#two-paths);",
            "- capturas NAM;",
            "- o bloco **Bassist** (em Pitch), que toca uma voz de baixo uma oitava abaixo da guitarra, se o seu HXtra o tiver. Ele ainda é uma proposta para o HXtra;",
            "- funções ao **segurar** um footswitch;",
            "- controles a mais em alguns blocos, o DSP medido e os níveis sem precisar do microfone.",
            "Um preset salvo com os controles a mais do HXtra abre vazio no firmware original. Se você abrir esse preset no HXpad, de um arquivo ou backup, ele carrega sem esses controles. Um preset com o bloco Bassist não é gravado num aparelho cujo firmware não o tenha, e o app avisa.",
        ], [
            "[HXtra](https://github.com/wisemandenny/hxtra) is customised firmware made by another project. On a unit running it, the app also shows:",
            "- up to 16 blocks per preset, if the More Blocks option is on, and the [two rows in series](#two-paths);",
            "- NAM captures;",
            "- the **Bassist** block (under Pitch), which plays a bass voice an octave below the guitar, if your HXtra build has it. It is still a proposal for HXtra;",
            "- functions for when you **hold** a footswitch;",
            "- extra controls on some blocks, the measured DSP, and levels that don't need microphone access.",
            "A preset saved with HXtra's extra controls comes up empty on the original firmware. If you open it in HXpad from a file or backup, it loads without those controls. A preset with the Bassist block is not written to a unit whose firmware does not have it, and the app tells you.",
        ], fig("more_blocks", "Um preset com 12 blocos", "A preset with 12 blocks"), fig("bassist", "O bloco Bassist e os cinco controles dele", "The Bassist block and its five controls"), fig("hold", "O que acontece ao segurar o FS1", "What holding FS1 does")),
        topic("firmware-names", "Nomes de outro firmware", "Names from another firmware", [
            "O HXpad conhece os blocos, os knobs e os ajustes do firmware da Line 6 e das funções do HXtra. Se o seu aparelho roda uma versão com algo só dela, esse algo aparece como número: **Valor 5** no lugar do nome, com os botões **−** e **+** para mexer a partir de onde está.",
            "Os nomes estão no arquivo de firmware que você instalou. Para o app passar a usá-los:",
            "- Abra o menu ⋮ e toque em **Nomes do arquivo de firmware**. Num bloco com valores sem nome, o mesmo atalho está nas ações do bloco.",
            "- Toque em **Escolher o arquivo de firmware** e aponte o arquivo `.hxf`, o mesmo que você deu ao atualizador.",
            "- Em poucos segundos a tela diz quantos modelos e ajustes leu, e os nomes já valem.",
            "Se a tela disser que o arquivo **está guardado, mas não em uso**, a mesma tela diz o motivo. Se ele não é do firmware que o seu aparelho roda, escolha o arquivo certo. Se o aparelho roda o firmware original da Line 6, ou o arquivo só tem os nomes dele, não há nada a fazer: esses nomes o app já tem. Seus presets não perdem nada por causa de um arquivo errado.",
            "Um ajuste que só a sua versão tem aparece em Configurações globais para você ver. Para mudar, use o próprio aparelho.",
            "O arquivo fica no seu aparelho: nada é enviado e nada muda no HX Stomp. Se você [instalou o firmware pelo HXpad](#install-firmware), o app já leu os nomes sozinho. Para voltar ao que era, abra a mesma tela e toque em **Usar os nomes do próprio HXpad**.",
            "Serve para o HX Stomp com firmware 3.80 e versões feitas a partir dele. Um arquivo de outro aparelho não é usado, e a tela avisa.",
        ], [
            "HXpad knows the blocks, knobs and settings of Line 6's firmware and of HXtra's features. If your unit runs a build with something of its own, that shows as a number: **Value 5** where the name would be, with **−** and **+** to move it from where it is.",
            "The names are in the firmware file you installed. For the app to use them:",
            "- Open the ⋮ menu and tap **Names from firmware file**. On a block with unnamed values, the same shortcut is among the block's actions.",
            "- Tap **Choose the firmware file** and pick the `.hxf` file, the same one you gave the updater.",
            "- In a few seconds the screen says how many models and settings it read, and the names are in use.",
            "If the screen says the file **is kept but not in use**, the same screen says why. If it is not of the firmware your unit runs, choose the right one. If the unit runs Line 6's own firmware, or the file has only that firmware's names, there is nothing to do: the app already has them. Your presets lose nothing over a wrong file.",
            "A setting that only your build has shows in Global Settings for you to see. To change it, use the unit itself.",
            "The file stays on your device: nothing is sent and nothing changes on the HX Stomp. If you [installed the firmware with HXpad](#install-firmware), the app has read the names by itself. To go back, open the same screen and tap **Use HXpad's own names**.",
            "It works for the HX Stomp on firmware 3.80 and builds made from it. A file for another unit is not used, and the screen says so.",
        ]),
        topic("ram-trial", "Experimentar sem instalar", "Trying one without installing", [
            "Sobre → Experimentar um firmware sem instalar é para quem monta o próprio firmware com o projeto HXtra. Ele roda na memória temporária, e o aparelho volta ao firmware instalado quando você desliga e liga. **Presets, IRs e configurações salvos durante o teste se perdem.**",
        ], [
            "About → Try a firmware without installing is for people who build their own firmware with the HXtra project. It runs in temporary memory, and the unit goes back to its installed firmware when you turn it off and on. **Any presets, IRs and settings you save during the trial are lost.**",
        ]),
    ]),
    section("about", "Atualização e privacidade", "Updates and privacy", [
        "Em Sobre ficam a versão do app, o firmware do aparelho e Procurar atualização. Atualizar o app não muda nada no HX Stomp.",
        "O HXpad não tem conta própria, propaganda nem rastreamento. Ele usa a internet só para:",
        "- buscar tones no TONE3000, quando você pede;",
        "- ver no GitHub se há versão nova do app, do programa de computador ou da ponte, e baixá-la quando você pede;",
        "- enviar um relatório curto quando o app falha, com o erro, a hora, o modelo do tablet ou celular, as versões do Android, do app e do firmware e uma imagem pequena da tela do próprio app.",
        "Essa imagem pode mostrar o nome e os valores de um preset. Nenhum preset, IR ou configuração é enviado como arquivo. O relatório passa por errors.hxpad.app.br (Cloudflare) e chega à fila de quem faz o app no ntfy.sh.",
        "A versão de computador envia o mesmo relatório quando falha, com o sistema do computador (nome, versão e tipo de processador) no lugar do modelo e uma imagem da janela do próprio HXpad. O nome de usuário, o nome do computador e os caminhos de pastas são tirados do texto.",
    ], [
        "About shows the app's version and the unit's firmware, and has Check for updates. Updating the app doesn't change anything on the HX Stomp.",
        "HXpad has no account of its own, no ads and no tracking. It only uses the internet to:",
        "- search for tones on TONE3000, when you ask;",
        "- check GitHub for a new version of the app, the computer program or the bridge, and download it when you ask;",
        "- send a short report when the app crashes, with the error, the time, the tablet's or phone's model, the versions of Android, the app and the firmware, and a small picture of the app's own screen.",
        "That picture may show a preset's name and values. No preset, IR or setting is ever sent as a file. The report goes through errors.hxpad.app.br (Cloudflare) to the maker's queue on ntfy.sh.",
        "The computer version sends the same report when it fails, with the computer's system (name, version and processor type) in place of the model, and a picture of HXpad's own window. Your user name, the computer's name and folder paths are taken out of the text.",
    ], figs=[fig("about", "A tela Sobre", "The About screen")]),
    section("problems", "Quando algo não funciona", "When something does not work", [
        "- **O HX Stomp não aparece:** use um cabo de dados, ligado direto, sem hub, e confira se o HX Stomp terminou de iniciar. Alguns celulares não têm USB host.",
        "- **O app pede permissão e nada acontece:** tire o cabo, ligue de novo e permita.",
        "- **No computador, o HX Stomp não abre:** feche o HX Edit, o Line 6 Updater e o HXpad Bridge. No Linux, veja as regras em [Baixar e abrir](#computer-install).",
        "- **Um lado sai mudo com duas linhas:** veja o cabo de cada saída e o que o [Roteamento](#routing) diz. Com a guitarra só na entrada L, ponha um bloco mono, como um amp, na linha de baixo.",
        "- **A janela sumiu e o programa continua aberto:** com o [controle remoto](#computer-tray) ligado, abra pelo ícone.",
        "- **O botão não gira:** os controles estão travados. Toque no cadeado.",
        "- **Não consigo adicionar um bloco:** o DSP acabou, ou o preset já está com o máximo de blocos (8 no firmware original).",
        "- **O aparelho não aceitou a mudança:** pode acontecer com dois blocos na mesma coluna ou com as duas linhas em série. Mova um deles para uma coluna livre e tente de novo. Nas versões mais antigas do HXtra acontece mais, também ao desfazer.",
        "- **As mudanças sumiram:** fora as configurações globais, elas só ficam guardadas quando você salva.",
        "- **As barras IN e OUT estão paradas:** toque nelas. No firmware original elas precisam do acesso ao microfone e do cabo direto.",
        "- **A ponte não conecta:** veja [Se a ponte não conectar](#bridge-problems).",
        f"Se nada disso resolver, [abra uma issue]({REPO}/issues/new/choose), em português ou inglês, com a versão do app, o firmware e o que você fez antes do problema.",
    ], [
        "- **The HX Stomp doesn't show up:** use a data cable, plug it in directly rather than through a hub, and make sure the HX Stomp has finished starting. Some phones don't support USB host.",
        "- **The app asks for permission and nothing happens:** unplug the cable, plug it in again and allow it.",
        "- **On a computer, the HX Stomp does not open:** quit HX Edit, Line 6 Updater and HXpad Bridge. On Linux, see the rules in [Getting it and opening it](#computer-install).",
        "- **One side is silent with two lines:** check the cable on each output and what [Routing](#routing) says. With the guitar in the L input only, put a mono block, such as an amp, on the lower line.",
        "- **The window is gone and the program is still running:** with [remote control](#computer-tray) on, open it from the icon.",
        "- **A knob does not turn:** the controls are locked. Tap the padlock.",
        "- **I can't add a block:** the preset is out of DSP, or already has the maximum number of blocks (8 on the original firmware).",
        "- **The unit didn't accept the change:** this can happen with two blocks in the same column or with the two lines in series. Move one of the blocks to a free column and try again. Older versions of HXtra do it more often, with undo too.",
        "- **My changes are gone:** apart from the Global Settings, changes are only kept when you save.",
        "- **The IN and OUT bars don't move:** tap them. On the original firmware they need microphone access and a direct cable connection.",
        "- **The bridge does not connect:** see [If the bridge does not connect](#bridge-problems).",
        f"If none of this helps, [open an issue]({REPO}/issues/new/choose), in English or Portuguese, with the app's version, the firmware and what you were doing when it happened.",
    ]),
]


UI = {
    "pt-BR": {"title": "Ajuda do HXpad", "lead": "Como usar cada parte do app.", "contents": "Nesta página",
              "tablet": "Tablet", "phone": "Celular", "other": "English", "other_href": "../help/", "lang": "pt-BR",
              "also": 'Também de quem fez o HXpad: <a href="https://stagebook.app.br/">Stagebook</a>, letras, cifras e setlists no palco. Grátis, para Android.',
              "home": "HXpad — página inicial", "repo": "Código do HXpad no GitHub",
              "search": "Buscar na ajuda", "none": "Nada encontrado."},
    "en": {"title": "HXpad help", "lead": "How to use each part of the app.", "contents": "On this page",
           "tablet": "Tablet", "phone": "Phone", "other": "Português", "other_href": "../ajuda/", "lang": "en",
           "also": 'Also from the maker of HXpad: <a href="https://stagebook.app.br/">Stagebook</a>, lyrics, chords and setlists on stage. Free, for Android.',
           "home": "HXpad — home page", "repo": "HXpad source code on GitHub",
           "search": "Search the help", "none": "Nothing found."},
}

CSS = """
:root { --bg:#141218; --surface:#1D1B20; --raised:#2B2930; --fg:#E6E0E9; --muted:#AEA9B4; --accent:#D0BCFF; --on-accent:#381E72; --warn:#FFB74D;
        --line:#36343B; color-scheme: dark; }
* { box-sizing: border-box; }
body { margin:0; background:var(--bg); color:var(--fg); font:16px/1.6 system-ui, -apple-system, "Segoe UI", Roboto, sans-serif; }
header { padding: 32px max(16px, env(safe-area-inset-left, 0px)) 8px; max-width: 1180px; margin: 0 auto; display:flex; gap:20px; align-items:center; flex-wrap:wrap; }
header img { width:72px; height:72px; border-radius:18px; display:block; }
header a.home { border-radius:18px; } header a.home:focus-visible { outline: 2px solid var(--accent); outline-offset: 3px; }
h1 { margin:0; font-size: 30px; } .lead { margin:4px 0 0; color:var(--muted); }
.repo { margin-left:auto; color:var(--accent); } .repo + .lang { margin-left:0; }
.lang { margin-left:auto; color:var(--accent); }
.wrap { max-width:1180px; margin:0 auto; padding: 0 max(16px, env(safe-area-inset-right, 0px)) 64px max(16px, env(safe-area-inset-left, 0px));
        display:grid; grid-template-columns: 220px 1fr; gap: 32px; }
nav.toc { position: sticky; top: 16px; align-self:start; background:var(--surface); border-radius:20px; padding:16px; max-height: calc(100vh - 32px); overflow-y:auto; }
.also { color:var(--muted); margin:32px 0 0; }
nav.toc b { display:block; color:var(--muted); font-size:12px; text-transform:uppercase; letter-spacing:.06em; margin-bottom:8px; }
nav.toc a { display:block; color:var(--fg); text-decoration:none; padding:4px 8px; border-radius:10px; }
nav.toc a:hover { background:var(--raised); }
nav.toc a.sub { padding-left:20px; font-size:14px; color:var(--muted); }
section { padding-top: 32px; min-width: 0; }
section + section { border-top: 1px solid var(--line); margin-top: 32px; }
[id] { scroll-margin-top: 16px; }
section a { color: var(--accent); }
h2 { font-size: 24px; margin: 0 0 8px; color: var(--accent); text-wrap: balance; }
h3 { font-size: 19px; margin: 28px 0 4px; }
h4 { font-size: 16px; margin: 20px 0 4px; color: var(--muted); }
.warn { border:1px solid color-mix(in srgb, var(--warn) 45%, transparent); background:color-mix(in srgb, var(--warn) 9%, transparent); border-radius:16px; padding:12px 16px; margin:12px 0; max-width:74ch; }
.warn p { margin:0; } .warn p + p { margin-top:10px; }
section ul { margin: 4px 0 12px; padding-left: 20px; }
section li { margin-bottom: 4px; }
p { max-width: 70ch; } code { background:var(--raised); padding:1px 6px; border-radius:6px; font-size: 14px; } code.whole { white-space:nowrap; }
/* two lying captures per row on a tablet; a standing one (phone) keeps its own width, no empty frame around it */
.figs { display:flex; flex-wrap:wrap; gap: 20px; margin: 16px 0 8px; align-items:flex-start; }
figure { margin:0; background:var(--surface); border-radius:20px; padding:12px; flex: 1 1 360px; min-width:0; max-width:min(100%, 560px); }
figure.tall { flex: 0 1 auto; }
figure img { width:100%; height:auto; border-radius:12px; display:block; }
figure.tall img { height: 440px; width:auto; max-width:100%; }
.icons ul { list-style:none; margin:0; padding:8px 0; display:grid; grid-template-columns:repeat(4, 1fr); gap:8px; text-align:center; font-size:14px; }
.icons li { margin:0; } figure.icons img { width:56px; margin:0 auto 6px; }
figcaption { color:var(--muted); font-size:14px; margin-top:8px; display:flex; gap:8px; align-items:center; flex-wrap:wrap; }
.switch { margin-left:auto; display:flex; background:var(--raised); border-radius:999px; padding:2px; }
.switch button { border:0; background:none; color:var(--fg); font: 600 12px system-ui, sans-serif; padding:4px 10px; border-radius:999px; cursor:pointer; }
.switch button[aria-pressed=true] { background:var(--accent); color:var(--on-accent); }
/* the search: the results take the place of the contents while there is something typed */
nav.toc input { width:100%; margin: 0 0 10px; padding: 8px 12px; border-radius: 999px; border:1px solid var(--line); background:var(--raised);
                color:var(--fg); font: inherit; font-size:15px; }
nav.toc input:focus-visible { outline: 2px solid var(--accent); outline-offset: 1px; }
nav.toc.searching #links { display:none; }
#res { display:none; } nav.toc.searching #res { display:block; }
#res a { padding: 6px 8px; } #res a small { display:block; color:var(--muted); font-size:12px; }
#res a span { display:block; font-size:14px; overflow-wrap:anywhere; }
#res p { color:var(--muted); margin:4px 8px; font-size:14px; }
mark { background: var(--accent); color: var(--on-accent); border-radius: 4px; padding: 0 2px; }
.hit { outline: 2px solid var(--accent); outline-offset: 4px; border-radius: 6px; }
/* standing tablet or phone: the contents become a compact strip of links instead of a tall list */
@media (max-width: 800px) { .wrap { grid-template-columns: 1fr; } nav.toc { position: static; padding: 12px; }
  nav.toc { max-height: none; }
  nav.toc a, nav.toc a.sub { display:inline-block; background:var(--raised); margin: 0 4px 6px 0; padding: 4px 12px; border-radius: 999px; font-size: 14px; }
  nav.toc a.sub { display:none; } }
"""

JS = r"""
document.querySelectorAll('figure[data-tablet][data-phone]').forEach(f => {
  const img = f.querySelector('img');
  f.querySelectorAll('.switch button').forEach(b => b.onclick = () => {
    const phone = b.dataset.d === 'phone';
    img.src = phone ? f.dataset.phone : f.dataset.tablet;
    f.classList.toggle('tall', phone);
    f.querySelectorAll('.switch button').forEach(x => x.setAttribute('aria-pressed', String(x === b)));
  });
});

// search: every heading, paragraph, list item and caption of the page, matched without accents or case; all the words
// must be in it. A result jumps to its place (and lights it for a moment); the contents come back when the box empties
(() => {
  const q = document.getElementById('q'), res = document.getElementById('res'), nav = q.closest('nav');
  const norm = s => s.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase();
  const items = []; let head = '';
  document.querySelectorAll('main h2, main h3, main h4, main p, main li, main figcaption').forEach(el => {
    const isHead = /^H/.test(el.tagName), text = el.textContent.replace(/\s+/g, ' ').trim();
    if (!text) return;
    if (isHead) head = text;
    items.push({ el, text, n: norm(text), head: isHead ? '' : head, isHead });
  });
  const close = () => { q.value = ''; nav.classList.remove('searching'); res.replaceChildren(); };
  const show = el => { close(); el.scrollIntoView({ block: 'center' }); el.classList.add('hit'); setTimeout(() => el.classList.remove('hit'), 2200); };
  const snippet = (it, words) => {
    const out = document.createElement('span');
    const same = it.n.length === it.text.length;
    const at = Math.max(0, Math.min(...words.map(w => it.n.indexOf(w)).filter(i => i >= 0)));
    const from = same ? Math.max(0, at - 40) : 0;
    const piece = it.text.slice(from, from + 150), n = norm(piece);
    const marks = [];
    words.forEach(w => { for (let i = n.indexOf(w); i >= 0; i = n.indexOf(w, i + w.length)) marks.push([i, i + w.length]); });
    marks.sort((a, b) => a[0] - b[0]);
    let pos = 0;
    if (from > 0) out.append('… ');
    marks.forEach(([a, b]) => { if (a < pos) return; out.append(piece.slice(pos, a)); const m = document.createElement('mark'); m.textContent = piece.slice(a, b); out.append(m); pos = b; });
    out.append(piece.slice(pos) + (from + 150 < it.text.length ? ' …' : ''));
    return out;
  };
  const run = () => {
    const words = norm(q.value).split(/\s+/).filter(w => w.length > 1);
    res.replaceChildren();
    nav.classList.toggle('searching', q.value.trim().length > 0);
    if (!words.length) return;
    const hits = items.filter(it => words.every(w => it.n.includes(w))).sort((a, b) => b.isHead - a.isHead).slice(0, 40);
    if (!hits.length) { const p = document.createElement('p'); p.textContent = q.dataset.none; res.append(p); return; }
    hits.forEach(it => {
      const a = document.createElement('a'); a.href = '#';
      if (it.head) { const h = document.createElement('small'); h.textContent = it.head; a.append(h); }
      a.append(snippet(it, words));
      a.onclick = e => { e.preventDefault(); show(it.el); };
      res.append(a);
    });
  };
  q.addEventListener('input', run);
  q.addEventListener('keydown', e => { if (e.key === 'Escape') close(); });
  document.addEventListener('keydown', e => { if (e.key === '/' && !/INPUT|TEXTAREA/.test(document.activeElement.tagName)) { e.preventDefault(); q.focus(); } });
})();
"""


def md(text):
    """**bold**, `code` and [text](https://link or #topic) (the only marks the texts use)."""
    out = html.escape(text)
    out = re.sub(r"\*\*(.+?)\*\*", r"<b>\1</b>", out)
    out = re.sub(r"\[([^\[\]]+?)\]\(((?:https://|#)[^)\s]+)\)", r'<a href="\2">\1</a>', out)
    # a short name stays whole: a line would otherwise break at its hyphens ("--" / "terminal")
    return re.sub(r"`(.+?)`", lambda m: f'<code class="whole">{m[1]}</code>' if len(m[1]) <= 30 else f"<code>{m[1]}</code>", out)


def blocks(lines):
    """A text's lines: "### " is a small subtitle, lines in a row starting with "- " are a list, with "! " a warning, the rest are paragraphs."""
    out, items, warned = [], [], []
    for line in lines + [""]:
        if line.startswith("! "):
            if items:      # a warning after a list comes after it
                out.append(f"<ul>{''.join(items)}</ul>")
                items = []
            warned.append(f"<p>{md(line[2:])}</p>")
            continue
        if warned:
            out.append(f'<div class="warn" role="note">{"".join(warned)}</div>')
            warned = []
        if line.startswith("- "):
            items.append(f"<li>{md(line[2:])}</li>")
            continue
        if items:
            out.append(f"<ul>{''.join(items)}</ul>")
            items = []
        if line.startswith("### "):
            out.append(f"<h4>{md(line[4:])}</h4>")
        elif line:
            out.append(f"<p>{md(line)}</p>")
    return "".join(out)


def picture(lang, name, img_dir):
    """Copies a capture into the help as a JPEG no larger than 1400 px (light pages); returns its file name."""
    src = next(((PC_CAPS if name.startswith("pc_") else CAPS) / lang).rglob(f"{name}.png"), None)
    if src is None:
        raise SystemExit(f"no such capture: {lang}/{name}.png (run tools/screenshots.sh)")
    dst = img_dir / f"{name}.jpg"
    size = ["-Z", "1400"] if max(pixels(src)) > 1400 else []      # sips would make a smaller one larger
    subprocess.run(["sips", *size, "-s", "format", "jpeg", "-s", "formatOptions", "82", str(src), "--out", str(dst)],
                   check=True, capture_output=True)
    return dst.name


def computer(lang, state, img_dir):
    """The Bridge's window, dark as the page is, in the page's language."""
    src = BRIDGE_CAPS / f"window-{state}-{lang[:2]}-dark.png"
    if not src.exists():
        raise SystemExit(f"no such capture: {src.name} (run tools/screenshots.sh)")
    dst = img_dir / f"window_{state.replace('-', '_')}.jpg"
    size = ["-Z", "1400"] if max(pixels(src)) > 1400 else []
    subprocess.run(["sips", *size, "-s", "format", "jpeg", "-s", "formatOptions", "85", str(src), "--out", str(dst)],
                   check=True, capture_output=True)
    return dst.name


def icon(mark, img_dir):
    """One icon of the bar, a PNG for its see-through corners."""
    src = BRIDGE_CAPS / f"tray-{mark}-128.png"
    if not src.exists():
        raise SystemExit(f"no such capture: {src.name} (run tools/screenshots.sh)")
    shutil.copyfile(src, img_dir / f"icon_{mark}.png")
    return f"icon_{mark}.png"


def pixels(path):
    out = subprocess.run(["sips", "-g", "pixelWidth", "-g", "pixelHeight", str(path)], check=True, capture_output=True, text=True).stdout
    return tuple(int(re.search(rf"{k}: (\d+)", out).group(1)) for k in ("pixelWidth", "pixelHeight"))


def figures(part, ui, key, lang, img_dir):
    """The captures of a section or topic, right under its text."""
    figs = []
    for tablet, phone, cap_pt, cap_en in part["figs"]:
        cap = html.escape(cap_pt if key == "pt" else cap_en)
        # "pc": the computer's own, with no tablet and phone to switch between (tools/help_check.py knows the mark)
        if tablet == "window":
            figs.append(f'<figure class="pc"><img src="img/{computer(lang, phone, img_dir)}" alt="{cap}" loading="lazy"><figcaption>{cap}</figcaption></figure>')
            continue
        if tablet == "pc":
            figs.append(f'<figure class="pc"><img src="img/{picture(lang, "pc_" + phone, img_dir)}" alt="{cap}" loading="lazy"><figcaption>{cap}</figcaption></figure>')
            continue
        if tablet == "icons":
            items = "".join(f'<li><img src="img/{icon(mark, img_dir)}" alt="">{html.escape(pt if key == "pt" else en)}</li>' for mark, pt, en in phone)
            figs.append(f'<figure class="pc icons"><ul>{items}</ul><figcaption>{cap}</figcaption></figure>')
            continue
        t_img = f"img/{picture(lang, tablet, img_dir)}" if tablet else None
        p_img = f"img/{picture(lang, phone, img_dir)}" if phone else None
        first = t_img or p_img
        switch = ""
        attrs = ""
        if t_img and p_img:
            attrs = f' data-tablet="{t_img}" data-phone="{p_img}"'
            switch = (f'<span class="switch"><button data-d="tablet" aria-pressed="true">{ui["tablet"]}</button>'
                      f'<button data-d="phone" aria-pressed="false">{ui["phone"]}</button></span>')
        figs.append(f'<figure{attrs}><img src="{first}" alt="{cap}" loading="lazy"><figcaption>{cap}{switch}</figcaption></figure>')
    return f'<div class="figs">{"".join(figs)}</div>' if figs else ""


def build(lang):
    ui, out = UI[lang], OUT[lang]
    key = "pt" if lang == "pt-BR" else "en"
    if out.exists(): shutil.rmtree(out)
    img_dir = out / "img"
    img_dir.mkdir(parents=True)
    toc, body = [], []
    for s in SECTIONS:
        toc.append(f'<a href="#{s["id"]}">{html.escape(s[key])}</a>')
        subs = s.get("subs", [])
        toc += [f'<a class="sub" href="#{t["id"]}">{html.escape(t[key])}</a>' for t in subs]
        topics = "".join(
            f'<h3 id="{t["id"]}">{html.escape(t[key])}</h3>{blocks(t["text_" + key])}{figures(t, ui, key, lang, img_dir)}'
            for t in subs
        )
        body.append(f'<section id="{s["id"]}"><h2>{html.escape(s[key])}</h2>{blocks(s["text_" + key])}{figures(s, ui, key, lang, img_dir)}{topics}</section>')
    page = f"""<!doctype html>
<html lang="{ui['lang']}">
<head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<title>{ui['title']}</title><link rel="icon" href="../logo.svg"><style>{CSS}</style></head>
<body>
<header><a class="home" href="../" aria-label="{ui['home']}"><img src="../logo.svg" alt=""></a><div><h1>{ui['title']}</h1><p class="lead">{ui['lead']}</p></div>
<a class="repo" href="{REPO}" aria-label="{ui['repo']}">GitHub</a><a class="lang" href="{ui['other_href']}">{ui['other']}</a></header>
<div class="wrap"><nav class="toc"><input id="q" type="search" placeholder="{ui['search']}" aria-label="{ui['search']}" data-none="{ui['none']}" autocomplete="off"><div id="res" role="region" aria-live="polite"></div><div id="links"><b>{ui['contents']}</b>{''.join(toc)}</div></nav><main>{''.join(body)}<p class="also">{ui['also']}</p></main></div>
<script>{JS}</script>
</body></html>
"""
    (out / "index.html").write_text(page, encoding="utf-8")
    size = sum(f.stat().st_size for f in img_dir.iterdir()) / 1e6
    print(f"{lang}: {out.relative_to(ROOT)}/index.html, {len(list(img_dir.iterdir()))} imagens ({size:.1f} MB)")


if __name__ == "__main__":
    for lang in OUT:
        build(lang)
