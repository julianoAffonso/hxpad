#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
The help: docs/ajuda/ (Portuguese) and docs/help/ (English), one page each, made from the texts below, from the app's own
screens as HelpPictures.kt draws them, the computer version's as desktop's HelpScreens.kt does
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
PC_CAPS = CAPS if len(sys.argv) > 1 else ROOT / "desktop/build/outputs/pictures/help"
INSTALL = "curl -fsSL https://hxpad.app.br/bridge.sh | sh"


def fig(name, pt, en):
    """A screen: its name in HelpPictures.kt, and its caption."""
    return f"tablet_{name}", f"phone_{name}", pt, en


def pc(name, pt, en):
    """A screen of the computer's version: its name in HelpScreens.kt, and its caption."""
    return "pc", name, pt, en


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
            "- **Firmware:** [instalar um arquivo `.hxf`](#install-firmware) pelo cabo ou pela rede.",
            "O setlist, a restauração dele inteiro e os IRs já foram testados num HX Stomp de verdade. O HX Edit já abriu um preset do HXpad, e o HXpad já restaurou um backup do HX Edit. O HXpad também abriu um setlist exportado pelo HX Edit; falta o HX Edit abrir um do HXpad.",
            f"Ainda falta ler os favoritos e padrões que o HX Edit guarda no aparelho. A [comparação completa]({REPO}/blob/main/docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad), em inglês, mostra item por item.",
        ], [
            "HXpad does the work of two programs: HX Edit, which edits the presets, and Line 6 Updater, which installs the firmware. The screens are the same on Android and on a computer.",
            "- **Routing:** [two lines, two instruments or two amps](#routing), chosen on one screen.",
            "- **Presets and chain:** every model and knob, both paths, footswitches, controllers, snapshots, Command Center and [step-by-step undo](#undo).",
            "- **HX Edit's files:** presets, backups and [setlists](#setlists).",
            "- **The whole unit:** Global Settings, Global EQ, IRs, [backup](#backup) and restore.",
            "- **Firmware:** [install an `.hxf` file](#install-firmware) over the cable or the network.",
            "Setlists, restoring a whole one, and the IR tools have been tried on a real HX Stomp. HX Edit has opened a preset from HXpad, and HXpad has restored a backup from HX Edit. HXpad has also opened a setlist exported by HX Edit; HX Edit opening one from HXpad is still to be tried.",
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
            "A barra de cima mostra o preset, com setas para o anterior e o próximo, o volume, os níveis de entrada e saída e o DSP do preset. Nela também ficam [Desfazer e Refazer](#undo), Salvar e o menu ⋮. Os snapshots vêm logo abaixo.",
            "O menu ⋮ tem três grupos: **Este preset**, com o que muda o preset aberto; **HX Stomp**, com o que é do aparelho, como configurações globais, arquivos e backup; e **HXpad**, com o que é só do app.",
            "No meio está a cadeia de sinal, de IN a OUT. Toque em um bloco e os controles dele aparecem na parte de baixo.",
            "Toque no nome do preset para ver [a lista](#preset-list), ou segure o nome para renomear. Em telas largas, a barra também mostra o [andamento](#tempo).",
            "Tudo o que você muda vai na hora para o HX Stomp, mas só fica guardado quando você [salva](#save).",
        ], [
            "The top bar shows the preset, with arrows for the previous and next ones, the volume, the input and output levels and the preset's DSP. [Undo and Redo](#undo), Save and the ⋮ menu are there too. The snapshots sit just below it.",
            "The ⋮ menu has three groups: **This preset**, for what changes the open preset; **HX Stomp**, for what belongs to the unit, such as Global Settings, files and backups; and **HXpad**, for what only the app has.",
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
        "- Testado num HX Stomp de verdade, com o firmware original da Line 6 e com o HXtra, medindo o som pelo USB. Nem todas as combinações foram medidas. Os splits A/B e Dynamic só foram medidos no HXtra; o som que entra pelo Return ainda não foi medido.",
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
        "- Tried on a real HX Stomp, with Line 6's own firmware and with HXtra, the sound measured over USB. Not every combination was measured. The A/B and Dynamic splits were measured on HXtra only; the sound coming in by the Return has not been measured.",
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
        "O HXpad também roda no Mac, no Linux e no Windows, com as mesmas telas do tablet. Onde esta ajuda diz tocar, no computador é clicar. Onde diz segurar, clique com o botão direito. O botão direito num bloco abre tudo o que dá para fazer com ele. A tecla Esc volta uma tela; Ctrl+S salva, Ctrl+Z desfaz e Ctrl+Shift+Z refaz (no Mac, Cmd). Deixe o mouse parado sobre um ícone para ver o nome dele.",
        "As versões para Windows, Linux e Mac Intel foram montadas, mas nunca testadas com um HX Stomp. Nenhum dos programas é assinado, e o computador pode avisar na primeira vez.",
        "- **Testado num Mac com Apple silicon e um HX Stomp de verdade:** o cabo, editar e salvar, o [roteamento](#routing), o controle remoto com um tablet Android, a conexão pela rede, uma instalação de firmware e um IR do TONE3000 levado para o aparelho.",
        "- **Ainda não testado também:** o MIDI Aprender com um pedal de verdade, experimentar um firmware sem instalar e a conexão entre dois computadores com o controle remoto do HXpad.",
    ], [
        "HXpad also runs on a Mac, on Linux and on Windows, with the same screens as on a tablet. Where this help says tap, on a computer you click. Where it says hold, right-click. A right click on a block opens everything you can do with it. The Esc key goes back one screen; Ctrl+S saves, Ctrl+Z undoes and Ctrl+Shift+Z redoes (Cmd on a Mac). Rest the mouse on an icon to see its name.",
        "The Windows, Linux and Intel Mac versions have been built but never tried with an HX Stomp. None of the programs is signed, so the computer may warn you the first time.",
        "- **Tried on a Mac with Apple silicon and a real HX Stomp:** the cable, editing and saving, [routing](#routing), remote control with an Android tablet, connecting over the network, one firmware install, and an IR from TONE3000 put into the unit.",
        "- **Also not tried yet:** MIDI Learn with a real pedal, trying a firmware without installing it, and connecting two computers through HXpad's remote control.",
    ], figs=[pc("editor", "O HXpad no computador, com um amp escolhido", "HXpad on a computer, with an amp selected")], subs=[
        topic("computer-install", "Baixar e abrir", "Getting it and opening it", [
            f"Baixe o do seu computador na [página da versão de computador]({REPO}/releases/tag/desktop). Não precisa instalar Java.",
            "### Mac",
            "- Descompacte o arquivo e leve o **HXpad** para Aplicativos.",
            "- O programa não é assinado pela Apple, então o macOS bloqueia na primeira vez. Feche o aviso, vá em Ajustes do Sistema → Privacidade e Segurança, role até Segurança e clique em **Abrir Mesmo Assim**.",
            "- Desde o macOS 15, clicar com o botão direito e escolher Abrir já não libera o programa. No macOS 14 ou mais antigo ainda funciona.",
            "- Se o macOS perguntar sobre a rede local ou sobre aceitar conexões, permita. Se nada responder ao conectar pela rede, confira se o HXpad está ligado em Ajustes do Sistema → Privacidade e Segurança → Rede Local e abra o HXpad de novo.",
            "### Windows (ainda não testado num computador de verdade)",
            "- Descompacte o arquivo numa pasta sua e abra `HXpad\\HXpad.exe`.",
            "- O Windows pode avisar que o editor é desconhecido. Se o firewall perguntar, permita redes privadas.",
            "- Se o computador nunca teve o driver da Line 6, o HXpad oferece **Preparar o Windows**: ele dá à interface de controle do HX Stomp o driver WinUSB que o próprio Windows já tem, e pede um administrador uma vez. Para desfazer, rode `HXpad.exe --undo-windows`.",
            "### Linux (ainda não testado com um HX Stomp)",
            "**Debian e Ubuntu:** baixe o `.deb` e abra, ou rode `sudo apt install ./hxpad-desktop-linux-x64.deb` (num processador ARM de 64 bits, o arquivo `arm64`). Ele instala o que falta, põe o HXpad no menu e libera o HX Stomp para o seu usuário. Se o aparelho já estava ligado, tire o cabo USB e ligue de novo. Para remover: `sudo apt remove hxpad`.",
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
            "- If macOS asks about the local network or about accepting connections, allow it. If nothing answers when you connect over the network, check that HXpad is on in System Settings → Privacy & Security → Local Network, and open HXpad again.",
            "### Windows (not tried on a real computer yet)",
            "- Unzip the file into a folder of yours and open `HXpad\\HXpad.exe`.",
            "- Windows may warn you about an unknown publisher. If the firewall asks, allow private networks.",
            "- If the computer never had Line 6's driver, HXpad offers **Prepare Windows**: it gives the HX Stomp's control interface the WinUSB driver that Windows already has, and asks for an administrator once. To take it back, run `HXpad.exe --undo-windows`.",
            "### Linux (not tried with an HX Stomp yet)",
            "**Debian and Ubuntu:** download the `.deb` and open it, or run `sudo apt install ./hxpad-desktop-linux-x64.deb` (on a 64-bit ARM processor, the `arm64` file). It installs what is missing, puts HXpad in the menu and lets your user open the HX Stomp. If the unit was already plugged in, unplug its USB cable and plug it back in. To remove it: `sudo apt remove hxpad`.",
            "**Other Linux:**",
            "- Unpack the `.tar.gz` into a folder of yours and install your distribution's libusb 1.0.",
            "- In that folder, run `sh install.sh`, without sudo: it puts HXpad in the menu. To take it out, `sh install.sh --uninstall`.",
            "- Copy the file `60-hxpad-bridge.rules` to `/etc/udev/rules.d/`, run `sudo udevadm control --reload && sudo udevadm trigger`, then unplug the HX Stomp's USB cable and plug it back in. `install.sh` shows the command.",
        ]),
        topic("computer-cable", "O cabo e um editor por vez", "The cable, and one editor at a time", [
            "- Ligue o HX Stomp na fonte dele e espere terminar de iniciar.",
            "- Ligue o cabo USB de dados do HX Stomp no computador e abra o HXpad.",
            "! O HX Stomp atende um programa por vez. Feche o HX Edit, o Line 6 Updater e o antigo programa HXpad Bridge antes de usar o HXpad. Para usar um deles depois, feche o HXpad.",
            "Durante um backup, uma restauração ou a gravação de um firmware, o HXpad não fecha, e no Mac e no Windows ele não deixa o computador dormir sozinho (no Linux ele pede isso ao sistema, o que ainda não foi testado). Não feche a tampa do notebook.",
        ], [
            "- Plug the HX Stomp into its own power supply and wait for it to start.",
            "- Connect it to the computer with a USB data cable and open HXpad.",
            "! The HX Stomp talks to one program at a time. Quit HX Edit, Line 6 Updater and the old HXpad Bridge program before you use HXpad. To use one of them afterwards, quit HXpad.",
            "During a backup, a restore or a firmware install HXpad does not close, and on a Mac or Windows it keeps the computer from going to sleep by itself (on Linux it asks the system for that, which has not been tried). Don't close a laptop's lid.",
        ]),
        topic("computer-network", "Conectar pela rede a partir do computador", "Connecting over the network from a computer", [
            "Para editar um HX Stomp que está ligado em outro computador, deixe este sem HX Stomp no USB. No outro computador, o HXpad está com o [Controle remoto](#computer-remote) ligado. Os dois precisam estar na mesma rede.",
            "- Na primeira tela, clique em **Conectar pela rede**.",
            "- Clique no outro computador na lista, ou digite o endereço dele.",
            "- Digite o código de pareamento que ele mostra e clique em **Conectar**. O computador não lê QR code.",
            "No Linux, a lista precisa do programa `avahi-browse`. Sem ele, digite o endereço.",
        ], [
            "To edit an HX Stomp that is plugged into another computer, have no HX Stomp on this one's USB. The other computer has HXpad with its [remote control](#computer-remote) on. Both are on the same network.",
            "- On the first screen, click **Connect over the network**.",
            "- Click the other computer in the list, or type its address.",
            "- Type the pairing code it shows and click **Connect**. A computer does not read QR codes.",
            "On Linux, the list needs the `avahi-browse` program. Without it, type the address.",
        ], pc("network", "Outro computador na lista. O nome e o endereço são inventados", "Another computer in the list. The name and address are made up")),
        topic("computer-remote", "Controle remoto", "Remote control", [
            "Com o Controle remoto, você edita pelo celular ou tablet o HX Stomp que está no cabo deste computador. Ele tomou o lugar do antigo programa HXpad Bridge: [quem o usa](#bridge-update) continua pareado. Não deixe os dois abertos ao mesmo tempo.",
            "- Abra o menu ⋮ → **Controle remoto** e ligue **Permitir controle remoto**. O mesmo botão está na primeira tela e em Sobre.",
            "- No celular ou tablet, na mesma rede e sem nada no USB, toque em **Conectar pela rede** e em **Ler QR code**, e aponte para o QR code na tela do computador. O passo a passo está em [Parear o app](#bridge-pair).",
            "- Enquanto o celular ou tablet usa o HX Stomp, o HXpad no computador mostra quem está com ele. **Retomar o HX Stomp** pega de volta. Ele também volta sozinho quando o aparelho sai.",
            "O botão só liga com o HX Stomp no USB deste computador e ligado. Se o HX Stomp sair do cabo, a conexão espera 2 minutos por ele. Depois disso o controle remoto para de atender e volta sozinho quando o HX Stomp voltar. Enquanto ele atende, este computador não se conecta ao HX Stomp de outro.",
            "O HXpad precisa ficar aberto e o computador ligado, sem dormir. Fechar a janela não encerra o controle remoto: veja [O ícone e fechar a janela](#computer-tray). Ligado, ele continua ligado na próxima vez que você abrir o programa. Enquanto o computador faz um backup, uma restauração ou uma instalação, o celular ou tablet é recusado.",
            "O código de pareamento fica guardado, e um celular ou tablet já pareado continua pareado. **Novo código** troca o código, e todos precisam parear de novo.",
            "! Quem tem o código pode mudar tudo no seu HX Stomp. Não publique fotos dessa janela.",
        ], [
            "With Remote control, you edit from a phone or tablet the HX Stomp on this computer's cable. It took the place of the old HXpad Bridge program: [those who use it](#bridge-update) stay paired. Do not keep both open at once.",
            "- Open the ⋮ menu → **Remote control** and turn on **Allow remote control**. The same button is on the first screen and in About.",
            "- On the phone or tablet, on the same network and with nothing on its USB, tap **Connect over the network** and then **Scan QR code**, and point it at the QR code on the computer's screen. Step by step: [Pairing the app](#bridge-pair).",
            "- While the phone or tablet uses the HX Stomp, HXpad on the computer shows who has it. **Take back the HX Stomp** takes it back. It also comes back by itself when the device leaves.",
            "The switch turns on only with the HX Stomp on this computer's USB port and switched on. If the HX Stomp leaves the cable, the connection waits 2 minutes for it. After that, remote control stops answering, and starts again by itself when the HX Stomp is back. While it is serving, this computer does not connect to another one's HX Stomp.",
            "HXpad has to stay open and the computer on and awake. Closing the window does not end remote control: see [The icon and closing the window](#computer-tray). Once on, it stays on the next time you open the program. While the computer is doing a backup, a restore or an install, the phone or tablet is refused.",
            "The pairing code is kept, so a phone or tablet already paired stays paired. **New code** changes it, and every device has to pair again.",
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
        topic("computer-noscreen", "Linux sem tela", "Linux with no screen", [
            "Num Linux sem tela, o HXpad para computadores roda só o controle remoto, no terminal. Ainda não testado com um HX Stomp.",
            "- Instale como em [Baixar e abrir](#computer-install) e rode `hxpad --remote-control`. No `.tar.gz`, o programa é `hxpad/bin/HXpad`, na pasta em que você descompactou.",
            "- O terminal mostra o endereço, o código de pareamento e o QR code, e conta o que acontece. Ctrl+C encerra.",
            "- No celular ou tablet, siga [Parear o app](#bridge-pair).",
            "Sem um HX Stomp no USB, o terminal avisa que está esperando e o controle remoto começa sozinho quando ele aparecer.",
            "O código e o pareamento são os mesmos do controle remoto na janela. Um dos dois por vez: com o HXpad aberto na janela, este não abre.",
            "- `hxpad --remote-control code` mostra o código outra vez.",
            "- `hxpad --remote-control --new-code` troca o código, e todos precisam parear de novo.",
            "- `hxpad --remote-control --hide-code` não escreve o código no terminal. Use se a saída vai para um arquivo de registro.",
            "- `hxpad --remote-control --help` mostra as outras opções.",
            "No Mac e no Windows essa opção não existe: ligue o [Controle remoto](#computer-remote) na janela.",
        ], [
            "On a Linux with no screen, HXpad for computers runs only the remote control, in the terminal. Not tried with an HX Stomp yet.",
            "- Install it as in [Getting it and opening it](#computer-install) and run `hxpad --remote-control`. With the `.tar.gz`, the program is `hxpad/bin/HXpad`, in the folder where you unpacked it.",
            "- The terminal shows the address, the pairing code and the QR code, and reports what happens. Ctrl+C ends it.",
            "- On the phone or tablet, follow [Pairing the app](#bridge-pair).",
            "With no HX Stomp on the USB port, the terminal says it is waiting, and remote control starts by itself when there is one.",
            "The code and the pairing are the same as those of remote control in the window. One of the two at a time: with HXpad open in its window, this one does not start.",
            "- `hxpad --remote-control code` shows the code again.",
            "- `hxpad --remote-control --new-code` changes the code, and every device has to pair again.",
            "- `hxpad --remote-control --hide-code` does not write the code in the terminal. Use it if the output goes to a log file.",
            "- `hxpad --remote-control --help` shows the other options.",
            "On a Mac and on Windows there is no such option: turn on [Remote control](#computer-remote) in the window.",
        ]),
        topic("computer-assistant", "Assistente de IA", "AI assistant", [
            "Um assistente de IA deste computador, como o Claude ou outro programa que use MCP, pode usar o HXpad por você: dizer o que um preset faz, montar um timbre a partir de um pedido como \"quero o som do solo de Eruption\", acertar blocos, snapshots, footswitches, pedais e MIDI, organizar presets e IRs, exportar arquivos e procurar IRs e capturas NAM no TONE3000 com o seu login. No celular ou tablet, veja [Claude no celular ou tablet](#phone-claude).",
            "- Abra o menu ⋮ → **Assistente de IA**.",
            "- **Aplicativo do Claude:** clique em **Instalar no Claude**. O botão já liga a permissão do assistente. O Claude mostra a tela de instalação dele: confirme. Não precisa instalar mais nada. Novas funções vêm com o próprio HXpad.",
            "- **Claude Code:** clique em **Copiar comando do Claude Code**, ligue **Permitir um assistente de IA** e cole o comando no terminal. Precisa do Node.js 20 ou mais novo.",
            "- **Outros programas:** ligue **Permitir um assistente de IA** e adicione o servidor `hxpad-mcp` como explica [o guia](https://github.com/julianoAffonso/hxpad/tree/main/mcp). Precisa do Node.js 20 ou mais novo.",
            "- **Atualizar:** quando for preciso, o assistente avisa na conversa e a janela **Assistente de IA** mostra uma linha. No Claude, clique de novo em **Instalar no Claude** e comece uma conversa nova; nos outros programas, feche e abra de novo.",
            "- Escreva ao assistente: conecte ao HXpad. Uma janela mostra um código: confira com o código do assistente e clique em **Permitir**. É só esta vez: daí em diante tudo é perguntado e respondido na conversa.",
            "O que ele muda no preset aberto aparece na tela na hora e você ouve. Quase tudo pode ser desfeito com o Desfazer do app. Ao abrir outro preset, o HXpad guarda as edições não salvas, e o assistente avisa.",
            "Nada é guardado no aparelho sem você: **salvar um preset ou importar um IR sempre pergunta, inclusive onde**, com uma posição vazia sugerida. Você responde na conversa, e pode dizer outra posição ou outro nome. Se a posição tem algo, a pergunta diz o que vai ser perdido, e o HXpad guarda antes uma cópia do que estava lá. Outros presets podem usar um IR substituído.",
            "**Organizar presets e IRs:** peça para renomear, copiar, mover, trocar ou apagar. O assistente mostra a lista inteira na conversa e pergunta uma vez por pedido. O que for substituído ou apagado é guardado em [Cópias guardadas](#kept-copies). O Desfazer não traz de volta. Quem chama um preset ou um IR pelo número não acompanha a mudança.",
            "**Ter de volta o que foi substituído ou apagado:** peça ao assistente, por exemplo \"devolva o preset que você apagou\", ou use [Cópias guardadas](#kept-copies). Ele lista as cópias e devolve a que você escolher, perguntando antes.",
            "**Configurações globais e volume:** valem para todos os presets, então ele pergunta na conversa, com o valor de antes e o de depois. O mesmo vale para o que acontece ao segurar um footswitch, num firmware customizado com essa função. Sem o seu sim, nada muda. O Desfazer não traz isso de volta: peça ao assistente o valor anterior.",
            "**Arquivos:** diga o caminho na conversa e ele traz um IR (.wav), uma captura NAM (.nam) ou um preset (.hxp ou .hlx). Para ver a lista de uma pasta, ele pergunta antes. Ele também exporta um preset, todos eles, um IR ou um backup inteiro, sempre num arquivo novo.",
            "**Uma gravação como referência:** diga o nome ou o caminho do arquivo e, se puder, o trecho em que o instrumento toca sozinho. O HXpad compara o som na faixa do seu instrumento. Com a banda inteira tocando, uma guitarra ainda pode ser comparada se estiver bem na frente; para o baixo, é preciso um trecho em que ele toque sozinho. O HXpad também pode separar o seu instrumento da música, como explicado abaixo. Ele mede a gravação e passa ao assistente só números e descrições, como graves, agudos, distorção e eco. Lê WAV e AIFF; no Mac, também MP3, M4A, AAC e FLAC. A gravação não sai do seu computador.",
            "**Separar um instrumento da música:** na janela **Assistente de IA**, em **Tone Builder**, clique em **Baixar e ligar**. O HXpad baixa o modelo Demucs, da Meta (55 MB, uma vez), e passa a separar a guitarra, o violão ou o baixo antes de comparar. Tudo acontece no seu computador, que precisa de 8 GB de memória. **Sem isso, comparar com uma música inteira é limitado e erra mais**, porque os outros instrumentos atrapalham. Mesmo separado, pode sobrar um pouco dos outros, e duas guitarras juntas não são separadas uma da outra. No baixo, a separação só ajuda a ler o som: para ajustar botões é preciso um trecho em que ele toque sozinho. O modelo é oferecido para uso pessoal e de pesquisa. Para apagar, clique em **Desligar e apagar o modelo**.",
            "**Gravar você tocando (Mac e Linux, opcional):** o timbre é montado sem isso. Se você quiser chegar mais perto de uma gravação, o assistente oferece gravar 12 segundos do seu instrumento. Uma janela espera a primeira nota, mostra o volume e fecha sozinha. **Toque o mesmo trecho da música de referência**: com outras notas, a comparação erra, principalmente no violão. A gravação fica no seu computador e serve de novo; o assistente pergunta se o instrumento é o mesmo. Para apagar, vá em **Assistente de IA** → **Gravações de você tocando**. Se nada chega, confira o cabo na entrada e, no Mac, a permissão de microfone do HXpad. A gravação ainda não foi testada com um instrumento de verdade: se algo falhar, conte para nós.",
            "**Melhorar um preset que você já tem:** diga o que incomoda nele. O assistente lê o preset, conta o que mudaria e por quê, e mexe só no necessário.",
            "**Comparar com o seu preset (Mac e Linux):** o HXpad toca um sinal de teste, ou a sua gravação, pelo aparelho e mede a diferença. Só com a sua gravação ele também procura valores melhores para os botões. **Sai som** assim que o assistente começa: ele avisa antes, então abaixe o volume. O HXpad mostra o botão **Parar**, e depois dele o assistente só mede de novo se você quiser.",
            "**Pedir um timbre:** escreva o som, por exemplo \"a guitarra base do disco Dookie\". O assistente pergunta o que faltar: se é guitarra, violão ou baixo e o modelo, o que você quer (o som do disco ou algo parecido, base ou solo) e onde vai tocar. Basta o modelo: os captadores e o resto ele procura. Se quiser ser específico (captadores, cordas, afinação), vale o que você disser. Para a caixa, ele olha primeiro os IRs que você tem, no aparelho ou numa pasta do computador; depois sugere algum do TONE3000, IR ou captura NAM; e, se nada servir, diz o que procurar para baixar ou comprar. Enquanto isso, monta com a caixa do próprio HX Stomp. O que você já disser no pedido ele não pergunta.",
            "Para entrar no TONE3000, o assistente pode passar o link e o código a você. O HXpad mostra o mesmo código. Você entra no site do TONE3000, e o acesso fica só no HXpad.",
            "O assistente não instala firmware, não restaura um backup inteiro e não recebe o código do Controle remoto.",
            "Sem um HX Stomp, abra a demonstração (**Experimentar sem HX Stomp conectado**): o assistente funciona nela e avisa que é uma demonstração.",
            "**Remover todos**, na mesma janela, tira o acesso dos programas permitidos. Desligar o botão fecha a porta.",
            "! O seu sim chega ao HXpad pelo assistente: permita só um programa em que você confia, e leia a pergunta antes de responder. O assistente não ouve o som. Ele não sabe se o timbre ficou parecido com uma música ou com outro amplificador: quem julga é o seu ouvido. O que ele lê do preset vai para o serviço de IA que você usa.",
        ], [
            "An AI assistant on this computer, such as Claude or another program that uses MCP, can use HXpad for you: tell you what a preset does, build a tone from a request such as \"I want the sound of the Eruption solo\", set blocks, snapshots, footswitches, pedals and MIDI, arrange presets and IRs, export files, and look for IRs and NAM captures on TONE3000 with your sign-in. On a phone or tablet, see [Claude on a phone or tablet](#phone-claude).",
            "- Open the ⋮ menu → **AI assistant**.",
            "- **Claude app:** click **Install in Claude**. The button also turns the assistant's permission on. Claude shows its own installation screen: confirm it. There is nothing else to install. New functions come with HXpad itself.",
            "- **Claude Code:** click **Copy the Claude Code command**, turn on **Allow an AI assistant** and paste the command in a terminal. It needs Node.js 20 or newer.",
            "- **Other programs:** turn on **Allow an AI assistant** and add the `hxpad-mcp` server as [the guide](https://github.com/julianoAffonso/hxpad/tree/main/mcp) says. It needs Node.js 20 or newer.",
            "- **Updating:** when it is needed, the assistant tells you in the conversation and the **AI assistant** window shows a line. In Claude, click **Install in Claude** again and start a new conversation; in other programs, close and open them again.",
            "- Write to the assistant: connect to HXpad. A window shows a code: check it against the assistant's and click **Allow**. This is once: from then on everything is asked and answered in the conversation.",
            "What it changes in the open preset shows on the screen at once, and you hear it. Almost all of it can be taken back with the app's Undo. When another preset is opened, HXpad keeps the edits not saved, and the assistant tells you.",
            "Nothing is stored in the unit without you: **saving a preset or importing an IR always asks, where it goes included**, with an empty slot suggested. You answer in the conversation, and may say another slot or name. If the slot holds something, the question says what will be lost, and HXpad first keeps a copy of what was there. Other presets may use an IR you replace.",
            "**Arranging presets and IRs:** ask it to rename, copy, move, swap or delete. The assistant shows the whole list in the conversation and asks once per request. What is replaced or erased goes to [Kept copies](#kept-copies). Undo does not bring it back. Anything that calls a preset or an IR by its number does not follow the change.",
            "**Having back what was replaced or erased:** ask the assistant, for example \"put back the preset you deleted\", or use [Kept copies](#kept-copies). It lists the copies and puts back the one you choose, asking first.",
            "**Global Settings and volume:** they apply to every preset, so it asks in the conversation, with the value before and after. The same goes for what holding a footswitch does, on a customised firmware that has it. Without your yes, nothing changes. Undo does not bring it back: ask the assistant for the former value.",
            "**Files:** give the path in the conversation and it brings in an IR (.wav), a NAM capture (.nam) or a preset (.hxp or .hlx). Before it sees the list of a folder, it asks you. It also exports a preset, all of them, an IR or a whole backup, always to a new file.",
            "**A recording as the reference:** give the name or the path of the file and, if you can, the stretch where the instrument plays alone. HXpad compares the sound in the range of your instrument. With the whole band playing, a guitar can still be compared if it is well in front; for a bass, a stretch where it plays alone is needed. HXpad can also take your instrument out of the song, as told below. It measures the recording and gives the assistant only numbers and descriptions, such as lows, highs, distortion and echo. It reads WAV and AIFF; on a Mac, MP3, M4A, AAC and FLAC too. The recording does not leave your computer.",
            "**Taking an instrument out of a song:** in the **AI assistant** window, under **Tone Builder**, click **Download and turn on**. HXpad downloads the Demucs model from Meta (55 MB, once) and from then on takes the guitar or the bass out of the song before comparing. All of it happens on your computer, which needs 8 GB of memory. **Without it, comparing with a whole song is limited and errs more**, because the other instruments get in the way. Even then a little of the others may be left, and two guitars playing together are not told apart. For a bass, it only helps to read the sound: setting knobs needs a stretch where the bass plays alone. The model is offered for personal and research use. To delete it, click **Turn off and delete the model**.",
            "**Recording you playing (Mac and Linux, optional):** the tone is built without it. If you want to get closer to a recording, the assistant offers to record 12 seconds of your instrument. A window waits for the first note, shows the level and closes by itself. **Play the same part as the reference song**: with other notes the comparison errs, on an acoustic guitar most of all. The recording stays on your computer and can be used again; the assistant asks whether the instrument is the same. To delete it, go to **AI assistant** → **Recordings of you playing**. If nothing arrives, check the cable in the input and, on a Mac, HXpad's microphone permission. The recording has not been tried with a real instrument yet: if something fails, tell us.",
            "**Improving a preset you already have:** say what bothers you in it. The assistant reads the preset, tells you what it would change and why, and touches only what is needed.",
            "**Comparing it with your preset (Mac and Linux):** HXpad plays a test signal, or your recording, through the unit and measures the difference. Only with your recording does it also look for better values for the knobs. **Sound comes out** as soon as the assistant starts: it tells you before, so turn the volume down. HXpad shows a **Stop** button, and after it the assistant measures again only if you want.",
            "**Asking for a tone:** write the sound, for example \"the rhythm guitar of the album Dookie\". The assistant asks for what is missing: electric guitar, acoustic or bass and its model, what you want (the record's sound or one like it, rhythm or lead) and where it will be heard. The model is enough: it looks up the pickups and the rest. If you want to be specific (pickups, strings, tuning), what you say counts. For the cabinet, it looks first at the IRs you have, in the unit or in a folder of the computer; then it suggests one from TONE3000, an IR or a NAM capture; and, if nothing fits, it says what to look for, to download or to buy. Meanwhile it builds with the HX Stomp's own cab. It does not ask what the request already says.",
            "To sign in to TONE3000, the assistant can pass you the link and the code. HXpad shows the same code. You sign in on TONE3000's site, and the access stays in HXpad only.",
            "The assistant does not install firmware, does not restore a whole backup and is not given Remote control's code.",
            "With no HX Stomp, open the demonstration (**Try without an HX Stomp connected**): the assistant works there and says it is one.",
            "**Remove all**, in the same window, takes away the access of the programs allowed. Turning the switch off closes the door.",
            "! Your yes reaches HXpad through the assistant: allow only a program you trust, and read the question before you answer. The assistant cannot hear the sound. It does not know whether a tone came close to a song or to another amp: your ears decide. What it reads of the preset goes to the AI service you use.",
        ], pc("tone_builder", "O Tone Builder na janela Assistente de IA", "Tone Builder in the AI assistant window"),
           pc("own_playing", "A janela que grava você tocando", "The window that records you playing")),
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
            "No tablet e no celular, os controles começam travados, para o dedo que rola a tela não mudar o som. **Toque no cadeado para destravar.** No computador eles começam destravados, e o cadeado fica como você deixou.",
            "- **Girar:** arraste o botão para cima ou para baixo, ou em volta dele.",
            "- **Digitar o valor:** segure o botão, ou toque duas vezes nele (no computador, clique duas vezes). A janela mostra também o valor padrão.",
            "- **Ligar e desligar o bloco:** a chave ao lado do cadeado.",
            "No celular em pé, o desenho pequeno no alto mostra a cadeia inteira. Deslize a cadeia para os lados, ou toque no desenho para ir a outro ponto.",
            "No celular em pé, a seta antes do nome do bloco dá a tela inteira aos controles.",
        ], [
            "On a tablet or phone, the controls start locked, so you don't change the sound by accident while scrolling. **Tap the padlock to unlock them.** On a computer they start unlocked, and the padlock stays as you left it.",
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
            "- **Remover tudo:** menu ⋮ → **Remover todos os blocos…** tira todos de uma vez, depois de perguntar. [Desfazer](#undo) traz de volta.",
            "O campo de busca acha um modelo pelo nome, em qualquer categoria.",
            "A lista de modelos mostra quanto DSP cada um gasta. Toque na estrela para guardar os que você mais usa em Favoritos, no topo da lista.",
        ], [
            "- **Add:** tap a free position on the chain and pick the model.",
            "- **Change the model:** select the block and tap Model.",
            "- **Move:** tap Move and then a free position, or hold the block and drag it.",
            "- **Remove:** tap Remove and confirm.",
            "- **Remove everything:** menu ⋮ → **Remove all blocks…** takes them all out at once, after asking. [Undo](#undo) brings them back.",
            "The search field finds a model by its name, in any category.",
            "The list shows how much DSP each model takes. Tap the star on the ones you use most and they'll be in Favourites, at the top.",
        ], fig("models", "A lista de modelos, com os favoritos", "The model list, showing favourites"), pc("models", "No computador, a lista abre ao lado do editor", "On a computer the list opens beside the editor"), fig("clear_blocks", "Antes de remover todos os blocos", "Before removing all blocks")),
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
            "Os IRs têm um limite próprio, separado do DSP. Cada preset aceita um IR de 2048 ou dois de 1024. Um cab novo conta como um IR de 1024, e dois cabs novos no mesmo bloco contam como dois. O cab clássico não conta.",
            "Toque em **VOL** para o volume geral e para escolher o que o botão VOLUME do aparelho controla.",
            "As barras IN e OUT mostram os níveis. O firmware original não informa isso. No Android, toque nas barras: o app explica, mede pelo áudio USB e o Android pede acesso ao microfone. Nada é gravado. Com o firmware original, elas ficam paradas pela rede e [no computador](#computer-differences).",
        ], [
            "**Counted** is the HX Stomp's own estimate of the DSP a preset needs. It uses that figure to decide whether another block fits. With customised firmware, **measured** shows the actual load.",
            "IRs have a limit of their own, apart from the DSP. Each preset takes one 2048 IR or two 1024 IRs. A newer cab counts as one 1024 IR, and two newer cabs in one block count as two. A classic cab doesn't count.",
            "Tap **VOL** for the overall volume and to choose what the unit's VOLUME knob controls.",
            "The IN and OUT bars show the levels. The original firmware doesn't report them. On Android, tap the bars: the app explains, reads the levels from the USB audio, and Android asks for microphone access. Nothing is recorded. On the original firmware they don't move over the network or [on a computer](#computer-differences).",
        ]),
    ]),
    section("play", "Tocar: footswitches, pedais e snapshots", "Playing: footswitches, pedals and snapshots", [], [], subs=[
        topic("footswitch", "Ligar um bloco com o pé", "Turning a block on with your foot", [
            "Escolha o bloco e toque em **FS –**. Escolha de FS1 a FS5 e confirme com OK; o FS4 e o FS5 são externos. **Momentâneo** deixa o bloco ligado só enquanto você pisa.",
            "O FS3, o FS4 e o FS5 só obedecem ao preset com a função **Stomp**. Com outra função, como Tap/Afinador, o que o preset dá a eles, bloco ou comando, fica parado. O app avisa e oferece **Usar Stomp**, que vale para todos os presets.",
            "Na mesma janela você define o nome do footswitch no aparelho e a cor do LED. Eles valem para tudo o que esse footswitch controla no preset. Em **Automática**, a cor é a da categoria do bloco.",
            "### Ao segurar um footswitch",
            "Só com HXtra. Na mesma janela, toque em **Ao segurar um footswitch** e escolha qual deles, segurado, liga e desliga o bloco. A seta **›** abre o footswitch inteiro neste preset, com o que ele faz **Ao pisar** e **Ao segurar**. Segurando, ele pode ligar e desligar um bloco ou enviar um comando; salve o preset para não perder. Para usar uma função do aparelho, que vale para todos os presets, ou não fazer nada, vá a Configurações globais → Footswitches. Antes de mudar algo que vale para todos os presets, o app pergunta.",
        ], [
            "Select the block and tap **FS –**. Pick FS1 to FS5 and tap OK; FS4 and FS5 are external. **Momentary** keeps the block on only while you hold the switch down.",
            "FS3, FS4 and FS5 follow the preset only with the function **Stomp**. With another one, such as Tap/Tuner, what the preset gives them, a block or a command, does nothing. The app says so and offers **Use Stomp**, which holds for every preset.",
            "The same window sets the footswitch's name on the unit and the colour of its LED. They apply to everything that footswitch controls in the preset. With **Automatic**, the colour is the block's category's.",
            "### Holding a footswitch",
            "With HXtra only. In the same window, tap **When a footswitch is held** and pick the one that, held, turns the block on and off. The **›** arrow opens the whole footswitch in this preset, with what it does when **Pressed** and when **Held**. Held, it can turn a block on and off or send a command; save the preset to keep it. For a function of the unit, which holds for every preset, or for nothing, go to Global settings → Footswitches. Before changing anything that holds for every preset, the app asks.",
        ], fig("footswitch", "Escolhendo o footswitch de um bloco", "Choosing a block's footswitch")),
        topic("controllers", "Mudar um valor com o pedal", "Controlling a value with a pedal", [
            "Toque no valor de um controle e depois em **Controlar com footswitch ou pedal**. Tocar no **nome** do controle abre a mesma janela. Funciona nos blocos, na entrada, no split, no mixer e na saída. Escolha o que mexe no valor:",
            "- **EXP 1 ou EXP 2:** o pedal de expressão varia o valor entre o mínimo e o máximo que você escolher.",
            "- **FS1 a FS5:** o footswitch alterna entre dois valores. O nome e a cor do LED ficam na mesma janela.",
            "- **Ao segurar um footswitch:** com firmware customizado, o valor passa de um limite ao outro cada vez que você segura o footswitch escolhido.",
            "- **Snapshots:** cada snapshot guarda o próprio valor.",
            "- **MIDI CC:** o valor segue o número de CC que você digitar. Para não ter que descobrir o número, ligue o pedal MIDI no tablet ou celular, por USB (direto ou por uma interface MIDI) ou Bluetooth, toque em **Aprender** e mexa o pedal. O app só descobre o número: para controlar o som, o pedal precisa estar ligado ao MIDI do HX Stomp. O aparelho reserva os números de 49 a 81 para ele, e o app não os aceita. No computador, veja [O que muda no computador](#computer-differences).",
            "Confirme com OK. Para tirar o controle, escolha **Nada**.",
        ], [
            "Tap a control's value and then **Control with a footswitch or pedal**. Tapping the control's **name** opens the same window. It works on blocks, the input, the split, the mixer and the output. Choose what moves the value:",
            "- **EXP 1 or EXP 2:** the expression pedal moves the value between the minimum and the maximum you choose.",
            "- **FS1 to FS5:** the footswitch switches between two values. Its name and LED colour are in the same window.",
            "- **When a footswitch is held:** with customised firmware, the value goes from one end to the other each time you hold the footswitch you pick.",
            "- **Snapshots:** each snapshot keeps its own value.",
            "- **MIDI CC:** the value follows the CC number you type. To save finding the number out, connect the MIDI pedal to the tablet or phone, by USB (directly or through a MIDI interface) or Bluetooth, tap **Learn** and move the pedal. The app only finds the number out: to control the sound, the pedal has to be connected to the HX Stomp's MIDI. The unit keeps the numbers 49 to 81 for itself, and the app does not take them. On a computer, see [What differs on a computer](#computer-differences).",
            "Confirm with OK. To take the control away, choose **Nothing**.",
        ], fig("control", "O Drive no pedal de expressão", "Drive on the expression pedal"), fig("midi_learn", "Aprendendo o número de CC de um pedal MIDI", "Learning a MIDI pedal's CC number")),
        topic("snapshots", "Snapshots", "Snapshots", [
            "Toque em um snapshot para ir a ele. Toque de novo no que já está escolhido para renomear, copiar ou mudar a cor. Para colar, vá a outro snapshot, toque nele de novo e escolha a opção **Substituir por**, que traz o nome do snapshot copiado. Colar vale dentro do mesmo grupo de três: 1 a 3, 4 a 6 ou 7 a 9.",
            "A câmera na barra de cima esconde e mostra a linha dos snapshots. Numa tela estreita, essa opção fica no menu ⋮. O app lembra como você deixou. Quando os snapshots não cabem na largura da tela, os sem nome mostram só o número; se ainda assim não couberem, arraste a linha para os lados: quando outro snapshot toca, ela anda até ele aparecer.",
            "Num HXtra com More Snapshots, os snapshots 4 a 6 aparecem na mesma linha quando o preset já os tem. Se ainda não tem, toque em **+ 4–6** no fim da linha para criá-los: eles começam como cópias do 1, 2 e 3, e ficam no preset quando você salvar. Os footswitches de snapshot do HX Stomp também os criam. Num HXtra com nove snapshots, os 7 a 9 também aparecem. Todos são editados do mesmo jeito: knobs, ligar e desligar blocos, pôr e tirar blocos, nome, desfazer, e salvar grava todos. A cor do LED do 4 em diante aparece quando o firmware informa as cores (a partir da versão do HXtra que traz essa função); nos outros ela fica só no 1, 2 e 3. Desfazer uma mudança feita em outro snapshot leva você de volta a ele quando os dois são de grupos diferentes (1 a 3, 4 a 6, 7 a 9).",
            "### Deixar um bloco de fora",
            "Cada snapshot lembra quais blocos estão ligados. Para um bloco não entrar nisso, escolha-o, toque em ⋯ e em **Snapshots não ligam nem desligam este bloco**. Trocar de snapshot deixa de ligar e desligar esse bloco.",
            "Na hora da escolha, todos os snapshots passam a guardar o bloco ligado ou desligado como ele está agora. Para voltar atrás, toque em **Snapshots ligam e desligam este bloco**. Salve o preset para guardar.",
        ], [
            "Tap a snapshot to switch to it. Tap it again to rename it, copy it or change its colour. To paste, go to another snapshot, tap it again and choose the **Paste** option that names the copied snapshot. Pasting works within the same group of three: 1 to 3, 4 to 6 or 7 to 9.",
            "The camera in the top bar hides and shows the snapshots' line. On a narrow screen, this is in the ⋮ menu. The app remembers how you left it. When the snapshots do not fit the width of the screen, those with no name show just the number; if they still do not fit, drag the line sideways: when another snapshot plays, it moves until that one is in sight.",
            "On an HXtra with More Snapshots, snapshots 4 to 6 are on the same line once the preset has them. If it does not, tap **+ 4–6** at the end of the line to create them: they start as copies of 1, 2 and 3, and stay in the preset once you save. The HX Stomp's snapshot footswitches create them too. On an HXtra with nine snapshots, 7 to 9 are there too. All of them are edited the same way: knobs, blocks on and off, blocks added and removed, the name, undo, and a save keeps them all. The LED colour from 4 up is offered when the firmware reports the colours (from the HXtra version that brings it); on the others it stays with 1, 2 and 3. Undoing a change made in another snapshot takes you back to it when the two are in different groups (1 to 3, 4 to 6, 7 to 9).",
            "### Leaving a block out",
            "Each snapshot remembers which blocks are on. To keep a block out of this, select it, tap ⋯ and then **Snapshots do not turn this block on or off**. Switching snapshots no longer turns that block on or off.",
            "When you choose this, every snapshot takes the block's on or off as it is at that moment. To go back, tap **Snapshots turn this block on and off**. Save the preset to keep it.",
        ], fig("snapshot", "O menu de um snapshot", "A snapshot's menu")),
        topic("tempo", "Andamento", "Tempo", [
            "Menu ⋮ → Andamento e tap, ou toque no BPM da barra quando ele aparece. Toque em TAP no ritmo da música, ou toque no número para digitar. O andamento é salvo com o preset, a não ser que o aparelho esteja configurado para usar o mesmo em todos.",
        ], [
            "Menu ⋮ → Tempo and tap, or tap the BPM in the bar when it is there. Tap TAP in time with the music, or tap the number to type a tempo. The tempo is saved with the preset, unless the unit is set to use the same one for all of them.",
        ], fig("tempo", "A janela do andamento", "The tempo window")),
        topic("commands", "Footswitches e pedais do preset (Command Center)", "The preset's footswitches and pedals (Command Center)", [
            "Menu ⋮ → **Footswitches e pedais deste preset**. A tela mostra tudo o que cada footswitch e pedal faz no preset aberto: os blocos que liga, os valores que muda, com os dois limites, e os comandos que envia. Toque em um bloco ou valor para ir até ele no editor. O que um footswitch faz em todos os presets fica em Configurações globais → Footswitches, e um atalho leva de uma tela à outra.",
            "Os comandos são o que a Line 6 chama de Command Center. O HX Stomp pode mandar comandos MIDI, teclas para o computador ou comandos para ele mesmo:",
            "- **ao carregar o preset:** os seis raios (Instant 1 a 6);",
            "- **ao pisar em um footswitch;**",
            "- **ao mover um pedal de expressão** (o pedal só envia CC).",
            "Toque em um raio, footswitch ou pedal, escolha o que enviar e os valores, e toque em Aplicar. O quadro “O que será enviado” mostra o comando por extenso e o conector por onde ele sai. Os comandos fazem parte do preset, então salve para guardar. Em **Exibição** você escolhe entre o desenho do aparelho e uma lista.",
            "### Copiar e limpar comandos",
            "- **Copiar comando** e **Colar comando**, no comando aberto, levam um comando para outro raio, footswitch ou pedal, até em outro preset. Onde aquele tipo não vale, o botão fica apagado.",
            "- No **⋮** dessa tela ficam **Copiar todos os comandos**, **Colar todos os comandos** e **Remover todos os comandos…**. Remover pergunta antes, e [Desfazer](#undo) traz de volta.",
            "- Os valores que cada snapshot guarda para um comando não vão junto na cópia.",
        ], [
            "Menu ⋮ → **This preset’s footswitches and pedals**. The screen shows all that each footswitch and pedal does in the open preset: the blocks it turns on, the values it changes, with their two ends, and the commands it sends. Tap a block or a value to go to it in the editor. What a footswitch does in every preset is in Global settings → Footswitches, and a shortcut leads from one screen to the other.",
            "Commands are what Line 6 calls the Command Center. The HX Stomp can send MIDI commands, keys to a computer, or commands to itself:",
            "- **when the preset loads:** the six bolts (Instant 1 to 6);",
            "- **when you press a footswitch;**",
            "- **when you move an expression pedal** (a pedal only sends CC).",
            "Tap a bolt, a footswitch or a pedal, choose what to send and its values, and tap Apply. “What will be sent” spells out the command and the jack it goes through. Commands are part of the preset, so save it to keep them. **View** switches between a drawing of the unit and a list.",
            "### Copying and clearing commands",
            "- **Copy command** and **Paste command**, inside an open command, take it to another bolt, footswitch or pedal, even in another preset. Where that kind isn't allowed, the button is greyed out.",
            "- That screen's **⋮** has **Copy all commands**, **Paste all commands** and **Remove all commands…**. Removing asks first, and [Undo](#undo) brings them back.",
            "- A copy doesn't carry the values each snapshot keeps for a command.",
        ], fig("commands", "O Command Center", "The Command Center"), fig("command", "Um comando aberto", "An open command"), fig("commands_menu", "Todos os comandos de uma vez", "All the commands at once")),
    ]),
    section("presets", "Presets", "Presets", [], [], subs=[
        topic("preset-list", "A lista", "The list", [
            "Toque no nome do preset para abrir a lista e escolha qual carregar. Se o atual tiver alterações, o app pergunta se você quer salvar.",
            "Toque no **⋮** de um preset da lista para copiar, mover, renomear, exportar ou apagar. Segurar o preset abre o mesmo menu.",
            "O campo de busca acha o preset pelo nome ou pelo número. As posições vazias (“New Preset”) aparecem mais apagadas.",
        ], [
            "Tap the preset's name to open the list, then tap a preset to load it. If the current one has unsaved changes, the app asks if you want to save them.",
            "Tap a preset's **⋮** in the list to copy, move, rename, export or delete it. Holding the preset opens the same menu.",
            "The search field finds a preset by its name or number. Empty positions (“New Preset”) look dimmer.",
        ], fig("presets", "A lista de presets", "The list of presets"), fig("preset_menu", "O menu ⋮ de um preset", "A preset's ⋮ menu")),
        topic("save", "Salvar e descartar", "Saving and discarding", [
            "- **Salvar** (o disquete) abre uma janela com o nome e a posição. O preset que estiver nessa posição será substituído, o app avisa qual é, e fica uma cópia dele em [Cópias guardadas](#kept-copies).",
            "- **Salvar como…**, no menu ⋮, abre a mesma janela, para guardar em outra posição.",
            "- **Descartar alterações…**, no menu ⋮, joga fora tudo o que não foi salvo e volta à última versão salva. Para voltar um passo de cada vez, use [Desfazer](#undo).",
            "- **O que não foi salvo nunca se perde calado:** ao descartar, ou quando outra coisa toma o lugar do preset aberto (colar, apagar, abrir um arquivo, restaurar, mover, instalar um firmware), as edições ficam antes em [Cópias guardadas](#kept-copies), como “Edições não salvas”. O que foi editado nos snapshots 4 a 9 não cabe na cópia, e o app pergunta antes.",
        ], [
            "- **Save** (the floppy disk) opens a window with the name and the position. Whatever preset is in that position will be replaced, the app tells you which one, and a copy of it is kept in [Kept copies](#kept-copies).",
            "- **Save as…**, in the ⋮ menu, opens the same window, for saving to another position.",
            "- **Discard changes…**, in the ⋮ menu, throws away everything unsaved and goes back to the last saved version. To go back one step at a time, use [Undo](#undo).",
            "- **What is not saved is never lost silently:** when you discard it, or something else takes the open preset's place (pasting, deleting, opening a file, restoring, moving, installing a firmware), the edits go to [Kept copies](#kept-copies) first, as “Unsaved edits”. What was edited in snapshots 4 to 9 does not fit in the copy, and the app asks first.",
        ], fig("save_as", "Salvar no aparelho", "Saving to the unit")),
        topic("move-preset", "Copiar, mudar de lugar e apagar", "Copying, moving and deleting", [
            "**Copiar:** ⋮ do preset → Copiar. Depois ⋮ da posição de destino → Colar. O preset que estava lá é substituído, e fica uma cópia dele em [Cópias guardadas](#kept-copies).",
            "**Mover:** ⋮ do preset → Mover para outra posição… e toque no destino. Com **Mover para cá**, os presets do caminho andam uma posição. Com **Trocar de lugar**, só os dois mudam. Nenhum preset é apagado. Se um deles tem snapshots que o firmware do aparelho não guarda, o app pergunta antes.",
            "**Apagar:** ⋮ do preset → Apagar…. A posição vira um “New Preset” vazio, e fica uma cópia do preset em [Cópias guardadas](#kept-copies). Os outros presets ficam onde estão.",
            "Se o cabo cair no meio de uma mudança, reconecte e toque em Terminar. O HXpad guarda uma cópia dos presets. Com **Agora não**, a cópia continua guardada e o app pergunta de novo na próxima conexão.",
        ], [
            "**Copy:** the preset's ⋮ → Copy. Then the destination's ⋮ → Paste. This replaces the preset that was there, and a copy of it is kept in [Kept copies](#kept-copies).",
            "**Move:** the preset's ⋮ → Move to another position… and tap where it goes. **Move here** shifts the presets in between by one position. **Swap places** only affects the two. No preset is erased. If one of them has snapshots the unit's firmware doesn't keep, the app asks first.",
            "**Delete:** the preset's ⋮ → Delete…. The position becomes an empty “New Preset”, and a copy of the preset is kept in [Kept copies](#kept-copies). The other presets stay where they are.",
            "If the cable comes out during a move, reconnect and tap Finish. HXpad keeps a copy of the presets. With **Not now** the copy is kept and the app asks again the next time you connect.",
        ], fig("preset_move", "Mover ou trocar de lugar", "Move here or swap places")),
        topic("equalize", "Igualar volumes", "Match volumes", [
            "**Menu ⋮ → Igualar volumes** deixa os presets que você marcar no mesmo volume. Precisa do HX Stomp no cabo USB deste dispositivo: pelo HXpad Bridge ou por outro dispositivo passa só a edição. No Android, depende do aparelho e ainda não foi experimentado com um HX Stomp. No Windows não é oferecido.",
            "- **1 · Seus instrumentos:** dê um nome a cada um e toque em **Tocar**: o HXpad ouve alguns segundos, a partir da primeira nota, e guarda a sua força e o que você tocou. Um instrumento sem leitura conta como igual aos outros, e um som feito pelo app é tocado no lugar.",
            "- **2 · Quais presets:** marque e diga o instrumento de cada um. Um preset com snapshots abre a lista deles: cada um é **base** ou **solo, +N dB**. Os que ficarem sem marca não são tocados nem mudados.",
            "- **3 · Volume a seguir:** um preset seu (recomendado) ou o **Nível seguro**, com folga. Em **Saídas**, o padrão é **Estéreo** (L e R juntas: uma só mudança, mantendo o equilíbrio entre elas). Também dá para escolher **Só a L**, **Só a R** ou **L e R separadas** (cada uma com o seu volume, onde o preset manda um caminho para a L e outro para a R).",
            "- Com uma saída só, a outra nunca é gravada, e no solo sobe a saída escolhida. Um preset que não deixa mudar um lado só (um caminho só, Send, amplificador, drive ou compressor depois do mixer, ou mixer que não separa os lados) fica como está, e a linha diz por quê. A lista do passo 2 já avisa, antes de medir: **não separa L e R**. Esse preset não entra na conta do botão **Medir** quando vai ficar como está. Com as duas separadas, no solo a R (o lado do Bassist) fica no volume da base, a não ser que você mude.",
            "! **O HX Stomp vai soar.** Abaixe ou desligue as caixas antes de tocar em **Medir**. Medir não grava nada, e **Parar** devolve tudo como estava.",
            "Depois da medição, a tela mostra quanto cada saída muda. **Ouvir antes de gravar** põe a mudança no preset aberto, sem salvar, e **Voltar** tira. **Gravar** guarda antes uma cópia de cada preset em [Cópias guardadas](#kept-copies), grava e relê um por um. Para se algum não ficar, e diz quais foram e quais não.",
            "- Só muda o volume final: o bloco de saída (Estéreo) ou o Mixer (uma saída, ou as duas separadas). Uma subida que faria distorcer é limitada, e a linha diz.",
            "- Um volume controlado por pedal, footswitch ou MIDI não é mudado: o preset fica como está, e o app diz por quê.",
        ], [
            "**Menu ⋮ → Match volumes** brings the presets you mark to the same volume. It needs the HX Stomp on the USB cable of this device: the HXpad Bridge, or another device, carries the editing only. On Android it depends on the device and has not yet been tried with an HX Stomp. It is not offered on Windows.",
            "- **1 · Your instruments:** name each one and tap **Play**: HXpad listens for a few seconds, from the first note, and keeps your strength and what you played. An instrument not read counts as equal to the others, and a sound made by the app is played in its place.",
            "- **2 · Which presets:** mark them and tell each one's instrument. A preset with snapshots opens their list: each is **base** or **solo, +N dB**. The ones left unmarked are neither played nor changed.",
            "- **3 · Volume to follow:** a preset of yours (recommended) or the **Safe level**, with headroom. Under **Outputs**, the default is **Stereo** (L and R together: one change, keeping the balance between them). You can also choose **L only**, **R only** or **L and R, each** (each with its own volume, where the preset sends one path to L and the other to R).",
            "- With one output chosen, the other is never written, and a solo raises the chosen one. A preset where one side cannot change alone (a single path, the Send, an amp, drive or compressor after the mixer, or a mixer that does not separate the sides) is left as it is, and its line says why. The list in step 2 already says it, before measuring: **L and R not separable**. Such a preset is not counted on the **Measure** button when it will be left as it is. With each by itself, in a solo R (the Bassist's side) stays at the base volume unless you change that.",
            "! **The HX Stomp will sound.** Turn the speakers down or off before you tap **Measure**. Measuring saves nothing, and **Stop** puts everything back.",
            "After measuring, the screen shows how much each output changes. **Listen before saving** puts the change in the open preset, unsaved, and **Back** takes it away. **Save** keeps a copy of each preset in [Kept copies](#kept-copies) first, then saves and reads back one by one. It stops if one does not take, and says which were saved and which were not.",
            "- Only the final volume changes: the output block (Stereo) or the Mixer (one output, or each). A rise that would distort is limited, and its line says so.",
            "- A volume held by a pedal, a footswitch or MIDI is not changed: the preset is left as it is, and the app says why.",
        ]),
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
            "- **Restaurar tudo…:** grava no aparelho os presets que estiverem diferentes, por cima dos que estão nessas posições. O app relê cada um depois de gravar e avisa se algum não ficou. Os substituídos ficam em [Cópias guardadas](#kept-copies).",
            "- Num bundle com mais de um setlist com presets, dá para pegar só um preset por vez.",
            "- **Exportar:** menu ⋮ → **Exportar a setlist (.hls)…** grava os presets do aparelho num arquivo. Se algum preset não fosse voltar igual, nada é gravado e o app diz quais são. **Exportar como bundle (.hlb)…** faz o mesmo, no formato de bundle.",
            "O HXpad abriu um setlist exportado pelo HX Edit 3.82. Ainda não testamos um bundle exportado por ele, nem o HX Edit abrindo os nossos.",
        ], [
            "- **Open:** menu ⋮ → Open a file… and pick the `.hls` or `.hlb`. You'll see the presets in the file.",
            "- **A single preset:** tap it to open and listen. It isn't kept unless you save it.",
            "- **Restore everything…:** writes the presets that differ to the unit, over the ones in those positions. The app reads each one back after saving it and tells you if one was not kept. What is replaced goes to [Kept copies](#kept-copies).",
            "- From a bundle with presets in more than one setlist, you can only take one preset at a time.",
            "- **Export:** menu ⋮ → **Export the setlist (.hls)…** saves the unit's presets to a file. If any preset wouldn't come back the same, nothing is written and the app says which. **Export as a bundle (.hlb)…** does the same in the bundle format.",
            "HXpad has opened a setlist exported by HX Edit 3.82. A bundle it exported, and HX Edit opening ours, have not been tried.",
        ], fig("setlist_restore", "Antes de restaurar um setlist", "Before restoring a setlist")),
    ]),
    section("backup", "Backup e restauração", "Backup and restore", [
        "**Menu ⋮ → Fazer backup do aparelho** guarda num só arquivo todos os presets, os IRs e as configurações globais. No Android, ele pode ficar na memória do tablet ou celular, no Google Drive ou em outro app de arquivos. No computador, você escolhe a pasta. Não desconecte o cabo até terminar.",
        "! Guarde uma cópia em outro lugar também. Se você perder o tablet, o celular ou o computador, perde o backup que só estava nele.",
    ], [
        "**Menu ⋮ → Back up the unit** saves all your presets, IRs and Global Settings in a single file. On Android you can put it on the tablet or phone, on Google Drive or in another files app. On a computer you choose the folder. Don't unplug the cable until it finishes.",
        "! Keep a copy somewhere else too. If the tablet, phone or computer is lost, a backup stored only there goes with it.",
    ], subs=[
        topic("kept-copies", "Cópias guardadas", "Kept copies", [
            "**Menu ⋮ → Cópias guardadas** mostra o que o HXpad guardou antes de substituir ou apagar algo gravado no HX Stomp: salvar por cima de um preset, colar, limpar uma posição, importar, restaurar um backup, ou remover e substituir um IR. Guarda também as edições não salvas do preset aberto quando elas são descartadas. Vale do mesmo jeito para o que você faz e para o que um assistente de IA faz. A lista começa pela mais nova e diz o nome, o que é, de que posição ou slot saiu, a data e a hora.",
            "! **Isto só existe no HXpad.** As cópias ficam no tablet, celular ou computador em que você está mexendo, e não dentro do HX Stomp. O que você muda pelos botões do HX Stomp, em outro programa ou em outro dispositivo não aparece aqui. No controle remoto, elas ficam no dispositivo em que você está mexendo, não no que está com o cabo. Para ter tudo guardado num arquivo, faça um [backup](#backup).",
            "- **Devolver:** toque em **Devolver** na linha da cópia, confira a posição (a de origem vem sugerida) e toque em **Devolver**. O que estiver lá agora também é guardado.",
            "- **Apagar:** uma de cada vez, ou **Apagar tudo**. Não há como desfazer.",
            "- Renomear não gera cópia, mover e trocar presets também não (nada se perde), nem gravar por cima de uma posição vazia ou com o mesmo conteúdo. Salvar várias vezes o preset aberto na mesma posição, sem trocar de preset, guarda só o que estava lá antes. O que um backup restaurado grava por cima aparece como um item só.",
            "- O HXpad guarda as últimas 500. Passando disso, saem as mais antigas, mas nenhuma com menos de 30 dias, a não ser que falte espaço. Atualizar o HXpad mantém as cópias. No Android, desinstalar o HXpad ou apagar os dados do app apaga as cópias; no computador elas ficam na pasta `replaced` dos dados do HXpad, mesmo depois de remover o programa.",
        ], [
            "**Menu ⋮ → Kept copies** shows what HXpad kept before something stored in the HX Stomp was replaced or erased: saving over a preset, pasting, clearing a position, importing, restoring a backup, or removing and replacing an IR. It also keeps the open preset's unsaved edits when they are dropped. It is the same for what you do and for what an AI assistant does. The newest comes first, with the name, what it is, the position or slot it came from, the date and the time.",
            "! **This exists only in HXpad.** The copies are on the tablet, phone or computer you are working on, not inside the HX Stomp. What you change with the HX Stomp's own buttons, in another program or on another device does not show here. With the remote control, they are on the device you are working on, not on the one holding the cable. To have everything in a file, make a [backup](#backup).",
            "- **Put back:** tap **Put back** on the copy's row, check the position (the one it came from is suggested) and tap **Put back**. What is there now is kept too.",
            "- **Delete:** one at a time, or **Delete all**. There is no undo.",
            "- Renaming makes no copy, nor does moving or swapping presets (nothing is lost), nor writing over an empty position or the same content. Saving the open preset onto the same position several times, without changing presets, keeps only what was there before. What a restored backup writes over shows as one item.",
            "- HXpad keeps the last 500. Past that the oldest go, but none younger than 30 days unless space runs short. Updating HXpad keeps the copies. On Android, uninstalling HXpad or erasing the app's data erases them; on a computer they are in the `replaced` folder of HXpad's data, even after the program is removed.",
        ], fig("kept", "As cópias guardadas", "The kept copies")),
        topic("restore", "Restaurar", "Restoring", [
            "Menu ⋮ → Abrir arquivo… e escolha o backup. O app mostra os presets que estão nele.",
            "- **Um preset só:** toque nele para abrir e ouvir. Ele só fica guardado se você salvar.",
            "- **Restaurar tudo…:** grava tudo o que estiver diferente do aparelho e substitui os presets e IRs dessas posições, que ficam em [Cópias guardadas](#kept-copies). Cada preset é relido depois de gravado, e o app avisa se algum não ficou.",
            "Restaurar não apaga nada: presets e IRs em posições que o backup deixou vazias continuam lá. O nível do botão VOLUME também não muda.",
            "O backup do HX Edit (`.hxb`) restaura os presets e as configurações globais, menos o Global EQ e o nível do VOLUME. Ele não traz os IRs.",
        ], [
            "Menu ⋮ → Open a file… and pick the backup. You'll see a list of its presets.",
            "- **A single preset:** tap it to open and listen. It isn't kept unless you save it.",
            "- **Restore everything…:** writes everything that differs from the unit, replacing the presets and IRs in those positions, which are kept in [Kept copies](#kept-copies). Each preset is read back after it is saved, and the app tells you if one was not kept.",
            "Restoring erases nothing: presets and IRs in positions the backup left empty stay. The VOLUME knob's level does not change either.",
            "An HX Edit backup (`.hxb`) restores the presets and the Global Settings, except the Global EQ and the VOLUME level. The IRs don't come with it.",
        ], fig("restore", "A confirmação antes de restaurar tudo", "Confirming before restoring everything")),
    ]),
    section("irs", "IRs e TONE3000", "IRs and TONE3000", [
        "Adicione um bloco de IR e toque no nome do IR para abrir a lista do aparelho.",
        "- **Importar arquivo .wav:** escolha um ou vários arquivos. Cada um vai para o primeiro slot livre, de 128, e o bloco passa a usar o primeiro deles.",
        "- **Toque em ⋮ ao lado de um IR** para renomear, remover, **Exportar para um arquivo .wav** ou **Copiar ou mover para outro slot…**. Se o slot de destino já tiver um IR, o app avisa que ele será substituído. O IR removido ou substituído fica em [Cópias guardadas](#kept-copies).",
        "- **Aba TONE3000:** busque e baixe IRs feitos por outros músicos. Precisa de internet e de uma conta gratuita lá. Toque em Entrar no TONE3000 com um código e abra tone3000.com/activate num celular ou computador. O site primeiro pede para você entrar na conta, e pode mandar um código por e-mail só para isso. Depois ele pede o código que está na tela do app. Em **Escolher no site do TONE3000**, o site abre por cima do app (no computador, no navegador), e o tone que você escolher lá volta para o HXpad.",
        "! Os presets chamam um IR pelo número do slot. Se você mover ou remover um IR, eles não o acompanham, e o bloco pode tocar outro IR ou ficar sem som.",
        "Capturas NAM (`.nam`) só funcionam com [firmware customizado](#hxtra), no bloco NAM A2 Lite. No controle **Model** dele você abre a mesma lista, importa o arquivo ou baixa do TONE3000. Só servem capturas A2 do tamanho Lite, a 48 kHz, e cada uma ocupa um slot de IR.",
    ], [
        "Add an IR block and tap the IR's name to open the unit's list.",
        "- **Import a .wav file:** pick one or several files. Each goes into the first free slot out of 128, and the block switches to the first of them.",
        "- **Tap ⋮ next to an IR** to rename it, remove it, **Export to a .wav file** or **Copy or move to another slot…**. If that slot already holds an IR, the app tells you it will be replaced. An IR removed or replaced is kept in [Kept copies](#kept-copies).",
        "- **TONE3000 tab:** search and download IRs made by other musicians. It needs the internet and a free account there. Tap Sign in to TONE3000 with a code and open tone3000.com/activate on a phone or computer. The site first asks you to sign in, and may e-mail you a code just for that. Then it asks for the code on the app's screen. With **Choose on TONE3000's site**, the site opens over the app (on a computer, in the browser), and the tone you choose there comes back to HXpad.",
        "! Presets call an IR by its slot number. If you move or remove one, they don't follow it, and the block may play another IR or make no sound.",
        "NAM captures (`.nam`) only work with [customised firmware](#hxtra), in the NAM A2 Lite block. Its **Model** control opens the same list, where you import the file or download from TONE3000. Only A2 captures of the Lite size at 48 kHz play, and each takes an IR slot.",
    ], figs=[fig("irs", "A lista de IRs", "The IR list"), fig("tones", "A aba TONE3000", "The TONE3000 tab"), fig("ir_actions", "As opções de um IR", "An IR's options")]),
    section("settings", "Configurações globais", "Global Settings", [
        "Menu ⋮ → Configurações globais. Elas valem para todos os presets, e **cada mudança já fica gravada**, sem passar por Salvar.",
        "As páginas são as mesmas do menu do aparelho, com entradas e saídas, preferências, MIDI e andamento, footswitches, pedais de expressão, telas e o EQ global. A busca no topo procura em todas elas.",
        "Na página dos footswitches, toque em um deles para abrir o que ele faz. **Em todos os presets** é configuração do aparelho e grava na hora. **Só no preset…** mostra o que é do preset aberto, com o nome dele, e só fica guardado depois de **Salvar**.",
        "Um ajuste que o app não pode mudar aparece apagado: mude no próprio aparelho.",
        "Se o som mudou em todos os presets de uma vez, confira aqui o nível das entradas e saídas e o EQ global.",
    ], [
        "Menu ⋮ → Global Settings. They apply to every preset, and **changes are stored as you make them**, without tapping Save.",
        "The pages match the unit's own menu, with inputs and outputs, preferences, MIDI and tempo, footswitches, expression pedals, displays and the Global EQ. The search at the top looks through all of them.",
        "On the footswitches page, tap one to open what it does. **In every preset** is a setting of the unit, kept at once. **Only in preset…** shows what belongs to the open preset, by its name, and is kept only after you **Save**.",
        "A setting the app cannot change is greyed out: change it on the unit.",
        "If every preset suddenly sounds different, check the input and output levels and the Global EQ.",
    ], figs=[fig("settings", "Entradas e saídas", "Inputs and outputs"), fig("settings_eq", "O EQ global", "The Global EQ")]),
    section("bridge", "Conectar pela rede", "Over the network", [
        "O HX Stomp não tem Wi-Fi. Ele fica no USB de um computador, e você edita pelo tablet ou celular, pela rede de casa. No [HXpad do computador](#computer), ligue o [Controle remoto](#computer-remote).",
        "Para tocar, prefira o cabo direto no tablet ou celular.",
        "Para usar o HXpad com o cabo ou entre os seus dispositivos você não precisa do HXpad Bridge: ele é só para quem montar o projeto com a placa ESP32 ([veja como fazer](https://hxpad.app.br/esp32/)).",
        "- **Testado:** um Mac com Apple silicon, um HX Stomp e um tablet Android.",
        "- **Ainda não testado com um HX Stomp:** Mac Intel, Windows e Linux.",
        "No lugar do computador pode ficar [outro celular ou tablet](#phone-remote): testado com um tablet, ainda não com um celular. Num Linux sem tela, veja [Linux sem tela](#computer-noscreen). Quem tem o antigo programa HXpad Bridge pode continuar com ele: veja [Se você usa o antigo programa HXpad Bridge](#bridge-update).",
    ], [
        "The HX Stomp has no Wi-Fi. It stays on a computer's USB port, and you edit from a tablet or phone over your home network. In [HXpad on the computer](#computer), turn on [Remote control](#computer-remote).",
        "For playing, we still recommend plugging the cable straight into the tablet or phone.",
        "You do not need HXpad Bridge to use HXpad with the cable or between your own devices: it is only for those who build the ESP32 board project ([see how](https://hxpad.app.br/esp32/)).",
        "- **Tried:** a Mac with Apple silicon, an HX Stomp and an Android tablet.",
        "- **Not tried with an HX Stomp yet:** Intel Macs, Windows and Linux.",
        "[Another phone or tablet](#phone-remote) can take the computer's place: tried with a tablet, not with a phone yet. For a Linux with no screen, see [Linux with no screen](#computer-noscreen). If you have the old HXpad Bridge program, you can keep it: see [If you use the old HXpad Bridge program](#bridge-update).",
    ], subs=[
        topic("bridge-pair", "Parear o app", "Pairing the app", [
            "- Deixe o tablet ou celular no mesmo Wi-Fi do computador, sem nada no USB dele.",
            "- Na primeira tela, toque em **Conectar pela rede**.",
            "- Toque no computador que aparecer na lista, ou em **Ler QR code**. A câmera abre.",
            "- Aponte a câmera para o QR code na tela do computador.",
            "- Se você começou pela lista, o app já conecta. Pelo botão, ele mostra o endereço do computador: confira e toque em **Conectar**.",
            "O Android pede a câmera só nesse momento. A imagem é lida no próprio tablet ou celular e não sai dele.",
            "Para digitar em vez de ler, toque em **Cancelar** na tela da câmera e preencha o código de pareamento, e o endereço se ele não estiver lá.",
            "Você só faz isso uma vez. Depois é só tocar no computador salvo. Se o Android fechar o app em segundo plano, ele volta a se conectar ao mesmo computador quando você retorna. É um tablet ou celular por vez, e para liberar você vai em Sobre → Desconectar.",
            "! Quem tem o código pode mudar tudo no seu HX Stomp. Não publique fotos dele. Se o código vazar, escolha **Novo código** no computador.",
        ], [
            "- Put the tablet or phone on the same Wi-Fi as the computer, with nothing plugged into its USB port.",
            "- On the first screen, tap **Connect over the network**.",
            "- Tap the computer when it shows up in the list, or tap **Scan QR code**. The camera opens.",
            "- Point it at the QR code on the computer's screen.",
            "- If you started from the list, the app connects straight away. From the button, it shows the computer's address: check it and tap **Connect**.",
            "Android asks for the camera only at this point. The picture is read on the tablet or phone and never leaves it.",
            "To type instead of scanning, tap **Cancel** on the camera screen and fill in the pairing code, and the address if it isn't there.",
            "You only do this once. After that, tap the saved computer. If Android closes the app in the background, it connects to the same computer again when you return. One tablet or phone at a time can be connected, and About → Disconnect frees it.",
            "! Anyone with the code can change everything on your HX Stomp, so don't post pictures of it. If the code leaks, choose **New code** on the computer.",
        ], fig("network", "Conectar pela rede", "Connecting over the network")),
        topic("phone-remote", "Um celular no lugar do computador", "A phone in the computer's place", [
            "Um celular ou tablet Android também pode ficar com o HX Stomp no USB, e você edita por outro dispositivo com o HXpad. Serve para aproveitar um celular antigo, com Android 9 ou mais novo e porta USB host.",
            "Testado com um HX Stomp de verdade num tablet com Android 13. Num celular e pelo roteador Wi-Fi do próprio aparelho, ainda não foi testado. Faça um [backup](#backup) antes.",
            "- Ligue o HX Stomp na fonte dele e no USB do celular, abra o HXpad e permita o acesso USB.",
            "- No menu ⋮ → **Controle remoto**, ligue **Permitir controle remoto**. O mesmo botão está na primeira tela e em Sobre.",
            "- Toque em **Mostrar código**. O código e o QR code ficam escondidos até você pedir.",
            "- No outro dispositivo, siga [Parear o app](#bridge-pair), com este celular no lugar do computador.",
            "### Com a tela apagada",
            "O botão só liga com o HX Stomp no USB deste celular e ligado. Se o HX Stomp sair do cabo, a conexão espera 2 minutos por ele. Depois disso o controle remoto para de atender, a notificação diz que ele está aguardando, e ele volta sozinho quando o HX Stomp voltar. Enquanto ele atende, este celular não se conecta ao HX Stomp de outro dispositivo.",
            "Ligado, o controle remoto continua com a tela apagada e mostra uma notificação com o estado e o botão **Parar**. O Android pede para enviar notificações: se você não permitir, ele funciona igual. Alguns celulares param o app depois de um tempo para poupar bateria. Se acontecer, use **Abrir os ajustes de bateria** nessa janela e deixe o HXpad sem restrição.",
            "### Para voltar sozinho depois do cabo",
            "Se o cabo USB sair e voltar, o Android pede o acesso de novo, e com a tela bloqueada ninguém responde. Resolva isso uma vez:",
            "- Libere o microfone. O HXpad pede na primeira vez que abre; se você recusou, a janela do controle remoto traz o botão **Liberar o microfone**. O HX Stomp também é uma placa de som, e o Android só oferece o **Sempre** a um app que pode gravar. O HXpad usa essa permissão só nos medidores de nível, e nada é gravado.",
            "- Tire o cabo e ponha de volta. O Android pergunta qual app abrir: escolha **HXpad** e depois **Sempre**.",
            "Daí em diante, o HX Stomp volta sozinho, mesmo com a tela apagada, e o outro dispositivo se reconecta se isso acontecer em até 2 minutos. Depois disso, toque em **Tentar novamente** nele.",
            "### Rede",
            "Os dois precisam estar no mesmo Wi-Fi. Sem Wi-Fi por perto, ligue o roteador Wi-Fi do próprio celular e conecte o outro dispositivo a ele. Se um não aparecer na lista do outro, leia o QR code ou digite o endereço. O HXpad não atende pela rede da operadora nem por VPN.",
            "### Quem está com o HX Stomp",
            "Um dispositivo por vez. Enquanto o outro edita, este celular mostra quem é, com **Retomar o HX Stomp**. Quando o outro sai, a edição volta para cá. Durante um backup, uma restauração ou uma instalação feita neste celular, o outro é recusado.",
            "Por um celular não se instala firmware: ligue o HX Stomp no dispositivo que você usa. O controle remoto não liga sozinho quando o celular é ligado; ele volta como você deixou quando você abre o HXpad.",
        ], [
            "An Android phone or tablet can also be the one with the HX Stomp on its USB port, while you edit from another device with HXpad. It gives an old phone something to do: it needs Android 9 or later and a USB host port.",
            "Tried with a real HX Stomp on an Android 13 tablet. It has not been tried on a phone, nor over the device's own hotspot. Make a [backup](#backup) first.",
            "- Plug the HX Stomp into its own power supply and into the phone's USB port, open HXpad and allow the USB access.",
            "- In the ⋮ menu → **Remote control**, turn on **Allow remote control**. The same button is on the first screen and in About.",
            "- Tap **Show code**. The code and the QR code stay hidden until you ask for them.",
            "- On the other device, follow [Pairing the app](#bridge-pair), with this phone in the computer's place.",
            "### With the screen off",
            "The switch turns on only with the HX Stomp on this phone's USB port and switched on. If the HX Stomp leaves the cable, the connection waits 2 minutes for it. After that, remote control stops answering, the notification says it is waiting, and it starts again by itself when the HX Stomp is back. While it is serving, this phone does not connect to another device's HX Stomp.",
            "Once on, remote control goes on with the screen off and shows a notification with its state and a **Stop** button. Android asks whether it may send notifications: if you say no, it works the same. Some phones stop the app after a while to save battery. If that happens, use **Open the battery settings** in that window and set HXpad to unrestricted.",
            "### Coming back by itself after the cable",
            "If the USB cable comes out and goes back in, Android asks for the access again, and nobody can answer with the screen locked. Settle it once:",
            "- Allow the microphone. HXpad asks the first time it opens; if you said no, the remote control window has the button **Allow the microphone**. The HX Stomp is also a sound card, and Android only offers **Always** to an app that may record. HXpad uses it only for the level meters, and nothing is recorded.",
            "- Take the cable out and put it back in. Android asks which app to open: choose **HXpad** and then **Always**.",
            "From then on the HX Stomp comes back by itself, even with the screen off, and the other device reconnects if that happens within 2 minutes. After that, tap **Try again** on it.",
            "### Network",
            "Both have to be on the same Wi-Fi. With no Wi-Fi around, turn on the phone's own hotspot and join it from the other device. If one does not show up in the other's list, scan the QR code or type the address. HXpad does not answer over the mobile network or a VPN.",
            "### Who has the HX Stomp",
            "One device at a time. While the other one edits, this phone shows who it is, with **Take back the HX Stomp**. When the other one leaves, editing comes back here. During a backup, a restore or an install made on this phone, the other one is refused.",
            "No firmware is installed through a phone: connect the HX Stomp to the device you use. Remote control does not start by itself when the phone is turned on; it is as you left it when you open HXpad.",
        ]),
        topic("bridge-problems", "Se não conectar", "If it does not connect", [
            "- **Nada respondeu:** confira se o HXpad está aberto no computador com o Controle remoto ligado, e se os dois estão no mesmo Wi-Fi. Redes de convidados costumam impedir que um aparelho veja o outro, e o firewall do computador pode bloquear a conexão.",
            "- **O computador não aparece na lista:** leia o QR code ou digite o endereço. No Windows, permita o HXpad no firewall em redes privadas.",
            "- **O app diz que um dos dois é antigo demais:** atualize o que ele indicar, o programa do computador ou o app (Sobre → Procurar atualização).",
            "- **O outro dispositivo não encontrou o HX Stomp:** veja se ele está ligado e no USB do computador, e feche o HX Edit e o Line 6 Updater.",
            "- **A porta 4246 está em uso:** o HXpad Bridge antigo está aberto no mesmo computador. Feche-o e desligue **Abrir junto com o computador** no menu dele.",
            "- **O controle remoto já está em uso:** no outro aparelho, Sobre → Desconectar.",
            "- **A conexão cai de vez em quando:** o HX Stomp encerra a conexão depois de uns quatro segundos sem resposta do app. Chegue mais perto do roteador.",
        ], [
            "- **Nothing answered:** check that HXpad is open on the computer with Remote control on, and that both are on the same Wi-Fi. Guest networks often keep devices from seeing each other, and the computer's firewall may be blocking the connection.",
            "- **The computer isn't in the list:** scan the QR code or type the address. On Windows, let HXpad through the firewall on private networks.",
            "- **The app says one of the two is too old:** update the one it names, the program on the computer or the app (About → Check for updates).",
            "- **The other device found no HX Stomp:** make sure it is on and plugged into the computer, and quit HX Edit and Line 6 Updater.",
            "- **Port 4246 is in use:** the old HXpad Bridge is open on the same computer. Quit it, and turn off **Start with the computer** in its menu.",
            "- **The remote control is already in use:** on the other device, About → Disconnect.",
            "- **The connection drops now and then:** the HX Stomp hangs up after about four seconds without hearing from the app. Move closer to the router.",
        ]),
        topic("bridge-update", "Se você usa o antigo programa HXpad Bridge", "If you use the old HXpad Bridge program", [
            "O HXpad Bridge era um programa separado que fazia só a conexão pela rede. Ele virou o Controle remoto do HXpad para computadores e não terá mais versões novas. **O que você já instalou continua funcionando**, com o mesmo pareamento, e o app continua se conectando a ele.",
            "Para passar para o HXpad:",
            "- Desligue **Abrir junto com o computador** no menu do Bridge, se estiver ligado, e feche-o.",
            f"- Instale o [HXpad no mesmo computador](#computer-install) e ligue o [Controle remoto](#computer-remote).",
            "- Os celulares e tablets continuam pareados: o código é o mesmo, sem fazer nada.",
            f"Para tirar o Bridge do Mac ou do Linux, se ele veio pelo comando do terminal: `{INSTALL} -s -- --uninstall`. O código de pareamento fica. O pacote `.deb` sai com `sudo apt remove hxpad-bridge`, e as outras cópias saem apagando o programa.",
            f"Se o app pedir para atualizar o Bridge, clique em **Atualizar** na janela dele. Se o botão abriu esta página, feche o Bridge, baixe a última versão na [página dele]({REPO}/releases/tag/bridge) e ponha no lugar da antiga. O comando `{INSTALL}` também atualiza no Mac e no Linux.",
        ], [
            "HXpad Bridge was a separate program that only did the network connection. It became Remote control in HXpad for computers and will have no more versions. **The one you installed keeps working**, with the same pairing, and the app still connects to it.",
            "To move to HXpad:",
            "- Turn off **Start with the computer** in the Bridge's menu, if it is on, and quit it.",
            f"- Install [HXpad on the same computer](#computer-install) and turn on [Remote control](#computer-remote).",
            "- Phones and tablets stay paired: the code is the same, with nothing for you to do.",
            f"To take the Bridge off a Mac or Linux, if it came by the terminal command: `{INSTALL} -s -- --uninstall`. The pairing code stays. The `.deb` package goes with `sudo apt remove hxpad-bridge`, and any other copy by deleting the program.",
            f"If the app asks you to update the Bridge, click **Update** in its window. If the button opened this page, quit the Bridge, download the last version from [its page]({REPO}/releases/tag/bridge) and put it in place of the old one. The command `{INSTALL}` also updates it on a Mac or Linux.",
        ]),
    ]),
    section("phone-claude", "Claude no celular ou tablet", "Claude on a phone or tablet", [
        "O Claude, no seu próprio aplicativo ou no claude.ai, pode usar o HXpad num celular ou tablet ligado ao HX Stomp, sem computador. Ele faz o mesmo que o [assistente no computador](#computer-assistant), menos o que precisa de um computador.",
        "### Limitações",
        "- Funciona só com o Claude.",
        "- Precisa de internet e do HXpad aberto; a tela pode apagar.",
        "- É grátis, com uma cota por dia dividida entre todos, renovada às 00:00 UTC. Muitos pedidos de uma vez esperam em fila.",
        "- Se o Claude fizer pedidos demais em seguida, o HXpad o pausa e pergunta a você.",
        "- Por aqui não lê arquivos, não mede o som e não grava.",
        "- No computador nada disso vale; medir e gravar funcionam no Mac e no Linux.",
        "À parte disso, o seu plano do Claude tem limites próprios.",
        "### Como funciona",
        "O HXpad e o Claude não se falam direto: no meio há uma **ponte**, em `ai.hxpad.app.br` (Cloudflare). O HXpad abre a ligação até ela, e o Claude entrega a ela os pedidos.",
        "Todo o trabalho é feito no seu aparelho, pelo app, e a conversa acontece no seu Claude, com a sua conta. A ponte só repassa os pedidos e as respostas.",
        "A ponte não grava nem registra os pedidos e as respostas. Ela guarda só o que precisa para deixar entrar: se há um Claude pareado, a lista de funções do app, os resumos (hash) das chaves de acesso e dos códigos, o resumo do último pedido e o da resposta dele, quantos pedidos houve em cada minuto da última hora (para notar um assistente preso num laço) e quantas tentativas houve. Um resumo não é o texto: dele não se volta ao que foi pedido.",
        "! Não há cifra de ponta a ponta: quem opera a ponte poderia ler os pedidos e as respostas no caminho. O que o Claude lê do preset também vai para a Anthropic, como em qualquer conversa.",
        "### Ligar e parear",
        "- Ligue o HX Stomp no aparelho e abra o menu ⋮ → **Assistente de IA**. Ligue o botão **Claude**.",
        "- Toque em **Gerar um código**. Ele vale 5 minutos e serve uma vez.",
        "- No app do Claude ou no claude.ai: Configurações → Conectores → Adicionar conector personalizado, com o endereço `https://ai.hxpad.app.br/mcp`.",
        "- O Claude abre a página de entrada da ponte. Digite o código. O HXpad pergunta se você permite e mostra um número: permita só se for o mesmo da página.",
        "! Permitir dá o controle do seu HX Stomp a quem abriu a página de entrada. Só continue se foi você quem começou, agora há pouco, no seu próprio Claude. Se alguém lhe mandou a página ou pediu um código, recuse.",
        "**Encerrar o acesso do Claude**, na mesma janela, vale na hora. **Parear de novo** gera outro código: o pareamento novo encerra o anterior quando você o permite.",
        "### Enquanto está ligado",
        "A tela pode apagar: uma notificação mostra o estado e tem o botão **Desligar**. Outra avisa quando há uma pergunta esperando por você. Deixe o HXpad aberto: fechado, o Claude recebe o aviso de que não está conectado. Se o aparelho parar o app para economizar bateria, ponha o HXpad como sem restrições nos ajustes de bateria do Android.",
        "Mudou de rede, o HXpad reconecta sozinho.",
        "Com o **Controle remoto**, o Claude age no aparelho que está com o HX Stomp: ligue e pareie o Claude no aparelho que edita; no do cabo ele só diz onde o HX Stomp está.",
        "A ponte também não instala firmware nem restaura um backup.",
        "### A cota do dia, a fila e a pausa",
        "Não há limite diário do HXpad. A ponte roda no plano grátis da Cloudflare, e a cota do dia é de todos juntos. Se ela acabar, o app e o Claude dizem isso, com a hora de tentar de novo: depois das 00:00 UTC (21h em Brasília). O app espera até lá, ou até você tocar em **Tentar de novo**. Nada é cobrado.",
        "Num caso, o próprio serviço da Cloudflare responde no lugar da ponte, e o Claude mostra só um erro de conexão: a causa e a hora aparecem no HXpad quando ele tenta conectar.",
        "Muitos pedidos de uma vez não são recusados: esperam a vez e são feitos um depois do outro, na ordem. Com espera demais, o pedido volta como ocupado, sem nada feito.",
        "Contra um assistente preso num laço: o mesmo pedido com a mesma resposta 10 vezes seguidas não é enviado de novo, e aos 500 pedidos em uma hora o Claude é pausado até você responder no HXpad.",
        "### Por que só o Claude",
        "Para uma ponte assim, o assistente precisa aceitar um conector que a própria pessoa adiciona, que mude coisas e que funcione no celular. Conferido em 30/12/2026:",
        "- **Claude:** aceita, também na conta grátis (um conector próprio).",
        "- **ChatGPT:** conectores próprios que mudam coisas só nos planos Business, Enterprise e Edu, e só na web, não no celular ([ajuda da OpenAI](https://help.openai.com/en/articles/12584461-developer-mode-and-mcp-apps-in-chatgpt)).",
        "- **Gemini:** só para maiores de 18 anos nos Estados Unidos, em inglês, com conta pessoal ([ajuda do Google](https://support.google.com/gemini/answer/17209137)).",
    ], [
        "Claude, in your own app or at claude.ai, can use HXpad on a phone or tablet plugged into the HX Stomp, with no computer. It does what the [assistant on a computer](#computer-assistant) does, except what needs a computer.",
        "### Limitations",
        "- Works only with Claude.",
        "- Needs internet and HXpad open; the screen may be off.",
        "- It is free, with a daily quota that everybody shares, renewed at 00:00 UTC. Many requests at once wait in a queue.",
        "- If Claude makes too many requests in a row, HXpad pauses it and asks you.",
        "- From here it cannot read files, measure sound or record.",
        "- On a computer none of this applies; measuring and recording work on a Mac and Linux.",
        "Apart from this, your Claude plan has limits of its own.",
        "### How it works",
        "HXpad and Claude don't talk to each other directly: between them is a **relay**, at `ai.hxpad.app.br` (Cloudflare). HXpad opens the connection to it, and Claude hands it the requests.",
        "All the work is done on your device, by the app, and the conversation is in your own Claude, with your account. The relay only passes requests and answers on.",
        "The relay neither stores nor logs requests or answers. It keeps only what it needs to let you in: whether a Claude is paired, the app's list of functions, digests of the access keys and codes, a digest of the last request and one of its answer, how many requests there were in each minute of the last hour (to notice an assistant stuck in a loop) and how many attempts there were. A digest is not the text: what was asked cannot be read back from it.",
        "! There is no end-to-end encryption: whoever runs the relay could read the requests and answers on their way through. What Claude reads of a preset also goes to Anthropic, as in any conversation.",
        "### Turning it on and pairing",
        "- Plug the HX Stomp into the device and open the ⋮ menu → **AI assistant**. Turn on the **Claude** switch.",
        "- Tap **Get a pairing code**. It lasts 5 minutes and works once.",
        "- In the Claude app or at claude.ai: Settings → Connectors → Add custom connector, with the address `https://ai.hxpad.app.br/mcp`.",
        "- Claude opens the relay's sign-in page. Type the code. HXpad asks whether you allow it and shows a number: allow only if it matches the page's.",
        "! Allowing gives control of your HX Stomp to whoever opened the sign-in page. Go on only if you started it yourself, just now, in your own Claude. If somebody sent you the page or asked you for a code, refuse.",
        "**End Claude's access**, in the same window, takes effect at once. **Pair again** makes another code: the new pairing ends the one before once you allow it.",
        "### While it is on",
        "The screen may be off: a notification shows how it goes and has a **Turn off** button. Another one tells you when a question is waiting for you. Leave HXpad open: once closed, Claude is told it is not connected. If the device stops the app to save battery, set HXpad to unrestricted in Android's battery settings.",
        "When the network changes, HXpad connects again by itself.",
        "With **Remote control**, Claude acts on the device that has the HX Stomp: turn Claude on and pair it on the device that edits; on the one with the cable it only says where the HX Stomp is.",
        "The relay also installs no firmware and restores no backup.",
        "### The day's quota, the queue and the pause",
        "There is no daily limit of HXpad's. The relay runs on Cloudflare's free plan, and the day's quota is everybody's together. If it runs out, the app and Claude say so, with the time to try again: after 00:00 UTC. The app waits until then, or until you tap **Try again**. Nothing is charged.",
        "In one case Cloudflare's own service answers in the relay's place, and Claude shows only a connection error: the reason and the time show in HXpad when it tries to connect.",
        "Many requests at once are not refused: they wait their turn and are done one after another, in order. With too long a wait, a request comes back as busy, with nothing done.",
        "Against an assistant stuck in a loop: the same request with the same answer 10 times in a row is not sent again, and at 500 requests in an hour Claude is paused until you answer in HXpad.",
        "### Why only Claude",
        "For a relay like this, the assistant has to take a connector the person adds themselves, one that changes things and works on a phone. Checked on December 30, 2026:",
        "- **Claude:** it does, on a free account too (one custom connector).",
        "- **ChatGPT:** custom connectors that change things only on Business, Enterprise and Edu plans, and on the web only, not on a phone ([OpenAI's help](https://help.openai.com/en/articles/12584461-developer-mode-and-mcp-apps-in-chatgpt)).",
        "- **Gemini:** only for people 18 or over in the US, in English, with a personal account ([Google's help](https://support.google.com/gemini/answer/17209137)).",
    ], figs=[fig("claude_off", "Antes de ligar: o que dá e o que não dá", "Before turning it on: what it does and does not"),
              fig("claude", "A janela do assistente com um código de pareamento. O código desta figura é inventado", "The assistant window with a pairing code. The code in this picture is made up"),
              fig("claude_ask", "A confirmação no HXpad, com o número da página", "The confirmation in HXpad, with the page's number")]),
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
            "Pela rede, o arquivo vai inteiro para o computador antes de começar, e a gravação continua mesmo se o Wi-Fi cair. Já instalamos um firmware assim. Com o cabo direto no tablet ou celular, o app trabalha com uma cópia própria do arquivo, que ele apaga no final: deixe uns 50 MB livres. Num tablet, já instalamos um firmware assim e também experimentamos um sem instalar. Num celular, ainda não. No computador com o cabo, já instalamos um firmware uma vez, num Mac.",
        ], [
            "! Only do this if you need to, and at your own risk. First read [Before anything else](#warning) and make a [backup](#backup).",
            "- Plug the HX Stomp into its own power supply, on a reliable outlet. If your power has been flickering, leave it for another day.",
            "- In About → Install firmware, tap Choose and pick the `.hxf` file.",
            "- **Check** runs through the whole process without writing anything. Turn the HX Stomp off and on afterwards.",
            "- **Install** writes the firmware and takes several minutes. The unit will restart by itself, which is normal.",
            "- Don't turn anything off or unplug the cable until the app says it has finished.",
            "Over the network, the whole file is copied to the computer before it starts, so the install carries on even if the Wi-Fi drops. We have installed firmware this way. With the cable plugged straight into the tablet or phone, the app works from its own copy of the file and deletes it at the end, so keep about 50 MB free. On a tablet, we have installed a firmware this way and also tried one out without installing it. On a phone, not yet. From a computer over the cable, we have installed firmware once, on a Mac.",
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
        "- receber os pedidos do Claude pela [ponte](#phone-claude), no celular ou tablet, quando você liga o botão Claude;",
        "- ver no GitHub se há versão nova do app, do programa de computador ou do antigo programa HXpad Bridge, para quem o usa, e baixá-la quando você pede;",
        "- enviar um relatório curto quando o app falha, com o erro, a hora, o modelo do tablet ou celular, as versões do Android, do app e do firmware e uma imagem pequena da tela do próprio app.",
        "Essa imagem pode mostrar o nome e os valores de um preset. Nenhum preset, IR ou configuração é enviado como arquivo. O relatório passa por errors.hxpad.app.br (Cloudflare) e chega à fila de quem faz o app no ntfy.sh.",
        "A versão de computador envia o mesmo relatório quando falha, com o sistema do computador (nome, versão e tipo de processador) no lugar do modelo e uma imagem da janela do próprio HXpad. O nome de usuário, o nome do computador e os caminhos de pastas são tirados do texto.",
        "Para não enviar relatórios, desligue **Enviar um relatório quando o HXpad falha** em Sobre, no quadro Privacidade. Os que esperavam para sair são apagados.",
        "Quem quiser conferir de onde veio um arquivo baixado pode usar o comprovante do GitHub, com o [programa gh](https://cli.github.com): `gh attestation verify hxpad.apk -R julianoAffonso/hxpad`. Vale para o app, os programas de computador e o Bridge, nas versões publicadas a partir de 28/12/2026.",
    ], [
        "About shows the app's version and the unit's firmware, and has Check for updates. Updating the app doesn't change anything on the HX Stomp.",
        "HXpad has no account of its own, no ads and no tracking. It only uses the internet to:",
        "- search for tones on TONE3000, when you ask;",
        "- receive Claude's requests through the [relay](#phone-claude), on a phone or tablet, when you turn the Claude switch on;",
        "- check GitHub for a new version of the app, the computer program or the old HXpad Bridge program, for those who use it, and download it when you ask;",
        "- send a short report when the app crashes, with the error, the time, the tablet's or phone's model, the versions of Android, the app and the firmware, and a small picture of the app's own screen.",
        "That picture may show a preset's name and values. No preset, IR or setting is ever sent as a file. The report goes through errors.hxpad.app.br (Cloudflare) to the maker's queue on ntfy.sh.",
        "The computer version sends the same report when it fails, with the computer's system (name, version and processor type) in place of the model, and a picture of HXpad's own window. Your user name, the computer's name and folder paths are taken out of the text.",
        "To send no reports, turn off **Send a report when HXpad fails** in About, under Privacy. Any that were waiting are deleted.",
        "To check where a downloaded file came from, use GitHub's attestation with the [gh program](https://cli.github.com): `gh attestation verify hxpad.apk -R julianoAffonso/hxpad`. It covers the app, the computer programs and the Bridge, in versions published from December 28, 2026.",
    ], figs=[fig("about", "A tela Sobre", "The About screen")], subs=[
        topic("credits", "Créditos", "Credits", [
            "O HXpad se apoia no trabalho de outras pessoas. A mesma lista está em Sobre, no quadro Créditos.",
            "- **Testes:** [Kazuki Terada (kazt81)](https://github.com/kazt81), que testou versão após versão num HX Stomp de verdade e relatou com cuidado o que estava errado.",
            "- **Projetos:** [HXtra](https://github.com/wisemandenny/hxtra), de Denny Wiseman; [hx-stomp-nam-lite](https://github.com/nocaseguy/hx-stomp-nam-lite), de Derek Bui, em que o HXtra se baseia; e [HX Effects NAM Lite](https://github.com/scottlynn73/hx-effects-nam-lite), de scottlynn73. Todos sob a GPL-3.0 ou posterior.",
            "- **Serviços e dados:** [TONE3000](https://www.tone3000.com), a equipe e os músicos que compartilham capturas e IRs; [Neural Amp Modeler](https://www.neuralampmodeler.com), de Steven Atkinson (MIT), o formato das capturas; [HelixHelp](https://helixhelp.com), de Jason Shimmy, para o equipamento real de cada modelo; GitHub, Cloudflare e ntfy.sh, para versões novas e relatórios de erro.",
            "- **Bibliotecas do app Android:** Kotlin, Jetpack Compose, AndroidX, CameraX, ZXing e OkHttp (Apache 2.0).",
            "- **Bibliotecas do computador:** Kotlin, Compose Multiplatform, Skiko e AndroidX (Apache 2.0), Skia (BSD), libusb (LGPL 2.1), JNA (Apache 2.0 ou LGPL 2.1), JSON-java (domínio público) e OpenJDK (GPL 2 com a Classpath Exception). O assistente de IA usa o MCP TypeScript SDK e o Zod (MIT). A separação de instrumentos usa o Demucs, de Alexandre Défossez e outros na Meta, e o ONNX Runtime, da Microsoft (MIT).",
            "O HXpad é software livre, GPL-3.0 ou posterior.",
        ], [
            "HXpad stands on the work of other people. The same list is in About, under Credits.",
            "- **Testing:** [Kazuki Terada (kazt81)](https://github.com/kazt81), who tried version after version on a real HX Stomp and reported with care what was wrong.",
            "- **Projects:** [HXtra](https://github.com/wisemandenny/hxtra), by Denny Wiseman; [hx-stomp-nam-lite](https://github.com/nocaseguy/hx-stomp-nam-lite), by Derek Bui, which HXtra is built on; and [HX Effects NAM Lite](https://github.com/scottlynn73/hx-effects-nam-lite), by scottlynn73. All under GPL-3.0 or later.",
            "- **Services and data:** [TONE3000](https://www.tone3000.com), its team and the musicians who share captures and IRs; [Neural Amp Modeler](https://www.neuralampmodeler.com), by Steven Atkinson (MIT), the format of the captures; [HelixHelp](https://helixhelp.com), by Jason Shimmy, for the real gear of each model; GitHub, Cloudflare and ntfy.sh, for new versions and error reports.",
            "- **The Android app's libraries:** Kotlin, Jetpack Compose, AndroidX, CameraX, ZXing and OkHttp (Apache 2.0).",
            "- **The computer version's libraries:** Kotlin, Compose Multiplatform, Skiko and AndroidX (Apache 2.0), Skia (BSD), libusb (LGPL 2.1), JNA (Apache 2.0 or LGPL 2.1), JSON-java (public domain) and OpenJDK (GPL 2 with the Classpath Exception). The AI assistant uses the MCP TypeScript SDK and Zod (MIT). Taking an instrument out of a song uses Demucs, by Alexandre Défossez and others at Meta, and ONNX Runtime, by Microsoft (MIT).",
            "HXpad is free software, GPL-3.0 or later.",
        ]),
    ]),
    section("problems", "Quando algo não funciona", "When something does not work", [
        "- **O HX Stomp não aparece:** use um cabo de dados, ligado direto, sem hub, e confira se o HX Stomp terminou de iniciar. Alguns celulares não têm USB host.",
        "- **O app pede permissão e nada acontece:** tire o cabo, ligue de novo e permita.",
        "- **No computador, o HX Stomp não abre:** feche o HX Edit, o Line 6 Updater e o antigo programa HXpad Bridge. No Linux, veja as regras em [Baixar e abrir](#computer-install).",
        "- **Um lado sai mudo com duas linhas:** veja o cabo de cada saída e o que o [Roteamento](#routing) diz. Com a guitarra só na entrada L, ponha um bloco mono, como um amp, na linha de baixo.",
        "- **A janela sumiu e o programa continua aberto:** com o [controle remoto](#computer-tray) ligado, abra pelo ícone.",
        "- **O botão não gira:** os controles estão travados. Toque no cadeado.",
        "- **Não consigo adicionar um bloco:** o DSP acabou, o preset já está com o máximo de blocos (8 no firmware original) ou chegou ao [limite de IRs](#dsp).",
        "- **O aparelho não aceitou a mudança:** pode acontecer com dois blocos na mesma coluna ou com as duas linhas em série. Mova um deles para uma coluna livre e tente de novo. Nas versões mais antigas do HXtra acontece mais, também ao desfazer.",
        "- **As mudanças sumiram:** fora as configurações globais, elas só ficam guardadas quando você salva.",
        "- **As barras IN e OUT estão paradas:** toque nelas. No firmware original elas precisam do acesso ao microfone e do cabo direto.",
        "- **Não conecta pela rede:** veja [Se não conectar](#bridge-problems).",
        f"Se nada disso resolver, [abra uma issue]({REPO}/issues/new/choose), em português ou inglês, com a versão do app, o firmware e o que você fez antes do problema.",
    ], [
        "- **The HX Stomp doesn't show up:** use a data cable, plug it in directly rather than through a hub, and make sure the HX Stomp has finished starting. Some phones don't support USB host.",
        "- **The app asks for permission and nothing happens:** unplug the cable, plug it in again and allow it.",
        "- **On a computer, the HX Stomp does not open:** quit HX Edit, Line 6 Updater and the old HXpad Bridge program. On Linux, see the rules in [Getting it and opening it](#computer-install).",
        "- **One side is silent with two lines:** check the cable on each output and what [Routing](#routing) says. With the guitar in the L input only, put a mono block, such as an amp, on the lower line.",
        "- **The window is gone and the program is still running:** with [remote control](#computer-tray) on, open it from the icon.",
        "- **A knob does not turn:** the controls are locked. Tap the padlock.",
        "- **I can't add a block:** the preset is out of DSP, already has the maximum number of blocks (8 on the original firmware) or has reached the [limit for IRs](#dsp).",
        "- **The unit didn't accept the change:** this can happen with two blocks in the same column or with the two lines in series. Move one of the blocks to a free column and try again. Older versions of HXtra do it more often, with undo too.",
        "- **My changes are gone:** apart from the Global Settings, changes are only kept when you save.",
        "- **The IN and OUT bars don't move:** tap them. On the original firmware they need microphone access and a direct cable connection.",
        "- **It does not connect over the network:** see [If it does not connect](#bridge-problems).",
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


def pixels(path):
    out = subprocess.run(["sips", "-g", "pixelWidth", "-g", "pixelHeight", str(path)], check=True, capture_output=True, text=True).stdout
    return tuple(int(re.search(rf"{k}: (\d+)", out).group(1)) for k in ("pixelWidth", "pixelHeight"))


def figures(part, ui, key, lang, img_dir):
    """The captures of a section or topic, right under its text."""
    figs = []
    for tablet, phone, cap_pt, cap_en in part["figs"]:
        cap = html.escape(cap_pt if key == "pt" else cap_en)
        # "pc": the computer's own, with no tablet and phone to switch between (tools/help_check.py knows the mark)
        if tablet == "pc":
            figs.append(f'<figure class="pc"><img src="img/{picture(lang, "pc_" + phone, img_dir)}" alt="{cap}" loading="lazy"><figcaption>{cap}</figcaption></figure>')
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


# topics that are gone, where an old address of the page goes now (the installed Bridge and app, links on the web)
FORMER = {"bridge-update": ("bridge-install", "bridge-command", "bridge-program", "bridge-terminal", "bridge-tested")}


def former(tid):
    return "".join(f'<span id="{old}"></span>' for old in FORMER.get(tid, ()))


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
            f'{former(t["id"])}<h3 id="{t["id"]}">{html.escape(t[key])}</h3>{blocks(t["text_" + key])}{figures(t, ui, key, lang, img_dir)}'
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
