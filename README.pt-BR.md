<p align="center"><a href="README.md"><b>Read in English</b></a> &nbsp;|&nbsp; <b>Português</b></p>

<p align="center"><img src="docs/readme/banner-pt.png" alt="HXpad. Seu HX Stomp, fora do chão."></p>

<h1 align="center">HXpad</h1>

<p align="center"><b>Toque um acorde. Gire um botão na tela. Ouça na hora.</b><br>O seu Line 6 HX Stomp inteiro num tablet ou celular Android, ou num computador Mac, Windows ou Linux.<br>Grátis, sem conta, sem propaganda, sem rastreio.</p>

<p align="center">
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Baixar-hxpad.apk-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Baixar o hxpad.apk"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Android-9%2B-1FC16B?style=for-the-badge&logo=android&logoColor=white&labelColor=1B1530" alt="Android 9+"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/tag/desktop"><img src="https://img.shields.io/badge/Computador-Mac_%C2%B7_Windows_%C2%B7_Linux-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Versão de computador: Mac, Windows, Linux"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/Licen%C3%A7a-GPL--3.0-2F7BF5?style=for-the-badge&labelColor=1B1530" alt="Licença GPL-3.0-or-later"></a>
<a href="https://buymeacoffee.com/julianoaffonso"><img src="https://img.shields.io/badge/Me_pague_um-caf%C3%A9-FFB829?style=for-the-badge&logo=buymeacoffee&logoColor=white&labelColor=1B1530" alt="Me pague um café"></a>
</p>

<p align="center"><a href="https://hxpad.app.br/#video"><img src="docs/video/hxpad-pt.jpg" width="760" alt="Veja o HXpad em 46 segundos"></a><br><a href="https://hxpad.app.br/#video"><b>▶ Veja o vídeo: 46 segundos, com música</b></a></p>

<table>
<tr><td width="50%"><img src="docs/ajuda/img/tablet_two_paths.jpg" alt="Um preset com dois caminhos"><br><b>A cadeia inteira de uma vez</b></td>
<td width="50%"><img src="docs/ajuda/img/tablet_commands.jpg" alt="Footswitches e pedais do preset aberto"><br><b>O que cada pedal faz</b></td></tr>
<tr><td width="50%"><img src="docs/ajuda/img/tablet_settings_eq.jpg" alt="O EQ global"><br><b>Um EQ para cada palco</b></td>
<td width="50%"><img src="docs/ajuda/img/tablet_presets.jpg" alt="A lista de presets"><br><b>Presets em ordem</b></td></tr>
</table>

> [!WARNING]
> O HXpad é um projeto independente, sem vínculo, aprovação ou suporte da Line 6 ou da Yamaha Guitar Group. Line 6, Helix, HX Stomp
> e HX Edit são marcas registradas da Yamaha Guitar Group, Inc. O nome e o logo do TONE3000 pertencem ao TONE3000 e não entram na licença deste repositório.
>
> Instalar firmware sempre traz risco. Mesmo testado num HX Stomp de verdade, algo pode dar errado e o aparelho pode parar de
> funcionar. Faça um backup antes e não desligue nada durante a gravação. **O uso é por sua conta e risco. A responsabilidade por
> qualquer dano ao aparelho ou perda de dados é de quem usa.**
>
> O HXpad nunca grava o bootloader, o que deve permitir instalar de novo segurando PAGE > ao ligar, mas não há garantia.

## O que dá para fazer

Chega de agachar para mexer no som. O HXpad põe o HX Stomp inteiro na sua frente, grande e ao alcance do dedo. Ele faz o
trabalho dos dois programas da Line 6, o HX Edit (presets) e o Line 6 Updater (firmware), com as mesmas telas em todo lugar.

- **Montar o timbre tocando.** Adicione, mova e remova blocos, troque modelos e gire qualquer botão, com o som mudando na hora.
  Split e mixer, amp com cab e cab duplo, desfazer e refazer uma mudança de cada vez.
- **Usar duas linhas.** Dois instrumentos, uma guitarra em dois amps ou uma linha saindo pelo Send: veja o [Roteamento](#roteamento-duas-linhas-mais-fácil).
- **Decidir o que os pés fazem.** Ponha blocos e botões no FS1 a FS5, EXP 1 e 2, MIDI CC ou snapshots, dê nome e cor ao
  footswitch e configure o Command Center. Uma tela mostra tudo o que o preset aberto faz.
- **Pôr o show na ordem certa.** Selecione, salve, copie, mova e renomeie presets. Snapshots podem ser renomeados, copiados e coloridos.
- **Trazer os seus sons.** Importe IRs (`.wav`) dos seus arquivos ou do TONE3000, com a sua própria conta de lá. Com o firmware
  customizado HXtra, também capturas NAM A2 Lite (`.nam`).
- **Ajustar o aparelho inteiro.** Todas as páginas das configurações globais e o EQ global.
- **Guardar um backup.** Todos os presets, IRs e configurações num zip, e o caminho de volta: um preset ou tudo.
- **Igualar o volume** dos presets que você escolher, cada um tocado pelo aparelho no USB e só o volume final mudado, com uma
  cópia guardada antes. Novo: no Android, ainda não foi experimentado com um HX Stomp.
- **Usar os arquivos do HX Edit.** Abra presets, backups, setlists e bundles dele, e exporte presets e o setlist.
- **Instalar firmware** a partir de um arquivo `.hxf`. Leia antes o aviso acima.
- **Conhecer sem aparelho.** O app abre num HX Stomp de mentira, sem nada em risco.

Ele não lê nem grava os favoritos e os padrões de usuário que o HX Edit guarda no aparelho, e não tem afinador. A
[comparação com o HX Edit](docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad) (em inglês) vai item por item.
Não existe manual público de como o aparelho conversa com o computador, então cada comando foi estudado um a um.

## Onde roda

| Onde | Arquivo | Com um HX Stomp de verdade |
|---|---|---|
| Tablet ou celular Android 9+ | `hxpad.apk` | Testado. Firmware instalado só pela rede; com o cabo, um só foi rodado da memória, num tablet |
| Mac, Apple silicon | `hxpad-desktop-mac-arm64.zip` | Testado |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` | **Não testado** |
| Windows 64 bits | `hxpad-desktop-windows-x64.zip` | **Nunca testado** |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` | **Nunca testado** |
| Debian, Ubuntu (ARM de 64 bits) | `hxpad-desktop-linux-arm64.deb` | **Nunca testado** |
| Outros Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` | **Nunca testado** |

Não há versão para iPhone ou iPad. A [página de download](https://hxpad.app.br/download/) escolhe o arquivo do seu sistema.

## Instalar no Android

Baixe o `hxpad.apk` da [última versão](https://github.com/julianoAffonso/hxpad/releases/latest) num celular ou tablet Android 9+
com porta USB host, instale e ligue o HX Stomp com um cabo de dados. Daí em diante o próprio app oferece cada versão nova, com
o que ela traz (Sobre → Procurar atualização).

Na primeira vez, o app pede o microfone. O HX Stomp também é uma placa de som USB, e o Android só oferece o **Sempre** a um app
que pode gravar. Com o **Sempre**, o HXpad abre com o aparelho sem perguntar sobre o USB toda vez. Nada é gravado.

## No computador

Não precisa de Java. Baixe o seu arquivo na [página da versão de computador](https://github.com/julianoAffonso/hxpad/releases/tag/desktop).
Nenhum dos programas é assinado, então o computador pode perguntar antes de abrir.

- **Mac:** descompacte, leve o **HXpad** para Aplicativos e abra. Na primeira vez o macOS bloqueia: feche o aviso e vá em Ajustes
  do Sistema → Privacidade e Segurança → **Abrir Mesmo Assim**.
- **Windows:** descompacte e abra `HXpad\HXpad.exe`. Sem o driver da Line 6 o programa oferece **Preparar o Windows**, que usa o
  driver WinUSB que o Windows já tem. Nada disso foi testado num PC com um aparelho.
- **Debian, Ubuntu:** `sudo apt install ./hxpad-desktop-linux-x64.deb` (ou o arquivo `arm64`).
- **Outros Linux:** instale a libusb 1.0, descompacte o `.tar.gz`, rode `sh install.sh` nessa pasta e depois o comando que ele
  mostrar.

O HXpad avisa quando sai uma versão nova. Ele se atualiza sozinho, menos a cópia do `.deb`, que você instala de novo.
[Passo a passo](https://hxpad.app.br/ajuda/#computer).

Ligue o HX Stomp no computador com um cabo de dados. Só um programa usa o aparelho por vez: antes, feche o HX Edit e o Line 6
Updater. O MIDI Aprender ouve um pedal ligado no computador, e a janela volta onde você deixou.

<table>
<tr><td width="50%"><img src="docs/ajuda/img/pc_editor.jpg" alt="O HXpad no computador"><br><b>O HXpad no computador</b></td>
<td width="50%"><img src="docs/ajuda/img/pc_remote.jpg" alt="A janela do controle remoto, com código e endereço inventados"><br><b>A janela do controle remoto, com código e endereço inventados</b></td></tr>
</table>

## Controle remoto

Deixe o HX Stomp no cabo de um computador e edite pelo tablet, pelo celular ou por outro computador, na sua própria rede.

1. No HXpad do computador que está com o aparelho: ⋮ → **Controle remoto**. Ele só liga com um HX Stomp naquele USB e, se o
   cabo sair, espera o aparelho voltar.
2. No outro dispositivo: **Conectar pela rede** e leia o QR code, ou escolha o endereço e digite o código.

O HXpad precisa ficar aberto. Fechar a janela o deixa na barra de menus ou perto do relógio, e **Retomar o HX Stomp** encerra a
vez do outro aparelho. [Passo a passo](https://hxpad.app.br/ajuda/#computer-remote).

Um tablet ou celular Android pode ficar com o cabo no lugar do computador: testado num tablet com Android 13; num celular, ainda
não ([como fazer](https://hxpad.app.br/ajuda/#phone-remote)). Num Linux sem tela, `hxpad --remote-control` roda no terminal
(ainda não testado com um aparelho).

O Controle remoto substitui o programa separado para computadores chamado HXpad Bridge, que foi encerrado. Se você o usa, veja [como mudar](docs/BRIDGE.pt-BR.md).

Para usar o HXpad com o cabo ou entre os seus dispositivos você não precisa do HXpad Bridge: hoje esse nome é só para quem
montar o projeto com a placa ESP32 ([veja como fazer](https://hxpad.app.br/esp32/)).

## Assistente de IA

No computador, o Claude ou outro programa que use MCP pode usar o HXpad por você enquanto você ouve: "coloque um reverb
plate depois do amp", "menos drive no snapshot 2". Vem desligado (⋮ → **Assistente de IA**), quase tudo que ele
muda no preset aberto entra no Desfazer, e o que é guardado no aparelho é perguntado antes, na conversa, com uma cópia do que se perde. Ele também lê uma gravação
que você indicar como referência de timbre. Ele não ouve o som: quem julga é você. Não instala firmware nem restaura backup.

**Instalar no Claude**, na mesma janela, configura o aplicativo do Claude. Outros programas usam o pacote npm [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp): [como configurar](mcp/README.pt-BR.md).
No celular ou tablet, o Claude chega ao HXpad por uma ponte, sem computador ([como](https://hxpad.app.br/ajuda/#phone-claude)):

### Claude no celular ou tablet: limitações

- Funciona só com o Claude.
- Precisa de internet e do HXpad aberto; a tela pode apagar.
- Grátis, com uma cota por dia dividida entre todos, renovada às 00:00 UTC. Muitos pedidos de uma vez esperam em fila.
- Se o Claude fizer pedidos demais em seguida, o HXpad o pausa e pergunta a você.
- Por ali não lê arquivos, não mede o som e não grava.
- No computador nada disso vale; medir e gravar funcionam no Mac e no Linux.

À parte disso, o seu plano do Claude tem limites próprios.

## Roteamento: duas linhas, mais fácil

O HX Stomp já faz duas linhas ao mesmo tempo. O Roteamento só facilita: toque em IN, ou em ⋮ → Roteamento, escolha o que entra e
por onde cada linha sai, e o app acerta o split, o mixer e os pans. Um desenho mostra o caminho do som.

<img src="docs/ajuda/img/tablet_routing_two.jpg" width="760" alt="A tela de Roteamento: guitarra na linha A e baixo na B, um em cada saída">

- **Dois instrumentos ao mesmo tempo**, cada um com a sua cadeia, um em cada lado da entrada ou o segundo num Return.
- **Uma guitarra em dois amps**, um em cada saída: toque em **A no L, B no R**.
- **Uma linha saindo pelo Send**, por exemplo para um segundo amp: toque em **B pelo Send**.

As duas linhas dividem o DSP do aparelho. Um preset roteado de outro jeito aparece como personalizado, com o motivo, e fica como
está.

## Qual firmware

O app pergunta ao aparelho o que ele roda e oferece só o que aquele firmware tem.

- **O 3.80.0 original da Line 6** funciona. Editar, fazer backup, restaurar, importar um IR e mudar uma configuração global
  foram testados num HX Stomp de verdade com esse firmware rodado da memória, sem instalar. Ali não aparece nada que dependa de
  firmware customizado.
- **[HXtra](https://github.com/wisemandenny/hxtra)**, o firmware customizado de Denny Wiseman, acrescenta capturas NAM, mais blocos,
  snapshots extras, funções ao segurar o footswitch e outras coisas. O HXpad mostra o que o firmware diz que tem e, num que ele
  não conhece, pode ler os nomes do seu próprio arquivo de firmware.
  O [HXtra + HXpad](https://github.com/julianoAffonso/hxtra) é a versão deste projeto, com um bloco Bassist e mais algumas coisas.
- Um preset salvo no HXtra com os botões a mais dele carrega vazio no firmware da Line 6. Ao abri-lo de um arquivo ou backup, o
  HXpad deixa esses botões de fora para que ele carregue.
- Numa versão de firmware ou num aparelho que não conhece, o app avisa, mostra e seleciona os presets, e não grava o que teria
  de adivinhar. Só o HX Stomp no 3.80.0 tem suporte: HX Stomp XL, HX Effects e Helix não foram testados.

## Testado e não testado

Testado com um HX Stomp de verdade:

- No Android: editar e salvar, roteamento, backup e restauração, restaurar o backup do HX Edit, importar IR e instalar um
  firmware pelo tablet, pela rede.
- No 3.80.0 da própria Line 6, rodado da memória: editar e salvar, roteamento, backup e restauração, importar IR e uma
  configuração global.
- Um tablet Android segurando o cabo do aparelho para o controle remoto.
- Um preset exportado pelo HXpad, importado pelo HX Edit 3.82, e um setlist exportado pelo HX Edit 3.82, aberto no HXpad.
- Com o cabo num tablet Android: um firmware instalado, e um rodado da memória do aparelho, sem instalar.
- Num Mac com Apple silicon: o cabo, editar e salvar, o roteamento, uma instalação de firmware, um IR do TONE3000 levado
  para o aparelho, o controle remoto com um tablet Android e a conexão pela rede.
- O assistente de IA: ler um preset, montar um timbre, medi-lo, e mudar e devolver o volume e as configurações. Ele também salvou,
  copiou, renomeou, trocou e apagou presets em posições vazias, trouxe um de um arquivo e gravou um em arquivo.
- O Claude no celular, pela ponte, com o aparelho num tablet de tela apagada: ler, copiar, renomear, apagar, mudar um botão
  e as duas pontas de um footswitch, e salvar.
- Um comando do Command Center enviado ao carregar um preset, recebido pelo MIDI do USB.

Falta testar com um aparelho:

- Windows, Linux e Mac Intel.
- HX Stomp XL, HX Effects e Helix.
- Um celular segurando o cabo.
- O MIDI Aprender com um pedal de verdade, e um comando do Command Center disparado por um footswitch.
- As barras IN e OUT com uma guitarra.
- O HX Edit abrindo um setlist gravado pelo HXpad.
- Com edições não salvas no aparelho: snapshots 4 a 9, uma restauração inteira e uma instalação de firmware.

O [docs/COVERAGE.md](docs/COVERAGE.md) (em inglês) lista cada recurso e como se sabe que funciona.

## Privacidade

O app fala com o aparelho pela porta USB, ou, quando você liga o Controle remoto no HXpad de um computador ou de outro celular, por ele na sua
própria rede (cifrado, e só para um aparelho que você pareou: [quem pode o quê](docs/BRIDGE.pt-BR.md#quem-pode-o-quê)). Ele usa a internet para três coisas: um tone do TONE3000 quando você pede; a consulta
de versão nova do app, do programa de computador ou, para quem ainda o usa, do antigo programa HXpad Bridge no GitHub; e, quando o próprio app falha, um aviso curto de erro para quem o faz (o erro, o nome da
tela, uma imagem pequena da tela do próprio app naquele momento, a hora, o modelo do aparelho, as versões do Android e do app e o tipo de
firmware do HX Stomp). A imagem pode
mostrar o nome e os valores de um preset; nenhum preset, IR ou configuração é enviado como arquivo. O aviso passa por
errors.hxpad.app.br (Cloudflare) e chega à fila de quem faz o app no ntfy.sh. A versão de computador envia o
mesmo aviso, com o sistema do computador no lugar do modelo, e sem o nome de usuário, o nome do computador nem os caminhos
de pastas no texto. Dá para desligar esses avisos em Sobre, no quadro Privacidade. Uma compilação feita deste código não envia aviso nenhum.

### Conferir de onde veio um arquivo

Para conferir que um arquivo baixado foi montado aqui, a partir deste código: `gh attestation verify hxpad.apk -R julianoAffonso/hxpad`, com o
[programa gh](https://cli.github.com). Vale para o app e os programas de computador, nas versões publicadas a partir de 28/12/2026.

## Problemas e ideias

[Abra uma issue](https://github.com/julianoAffonso/hxpad/issues/new/choose), em português ou inglês. Um problema de segurança
vai pelo [SECURITY.pt-BR.md](SECURITY.pt-BR.md).

## Organização

- `core/`: o protocolo do aparelho e o formato de preset em Kotlin puro, sem Android. O transporte é uma interface (`Link`): o
  USB do Android, o libusb de um computador ou uma ponte sem fio servem igualmente.
- `app/`: o app Android (Jetpack Compose, minSdk 28).
- `shared/`: as telas e a sessão, um código só para o app Android (`app/`) e para a versão de computador (`desktop/`).
- `desktop/`: a versão de computador (Compose Multiplatform): janela, cabo USB, atualização e controle remoto.
- `mcp/`: o pacote npm `hxpad-mcp`, pelo qual um assistente de IA conversa com o HXpad no mesmo computador ([o README dele](mcp/README.pt-BR.md)).
- `bridge/`: o código por trás do controle remoto.
- `desk/`: linha de comando que roda o `core` contra um aparelho ligado ao computador: `./gradlew :desk:run --args="status"`.
  O comando `bridge` serve esse aparelho ao app pela rede, para desenvolvimento.
- `tools/catalog.py` e `tools/settings.py`: geram, de uma imagem de firmware, o catálogo de modelos e o de configurações
  globais que o app leva (`app/src/main/assets`).

## Compilar e contribuir

`./gradlew :core:test :app:assembleDebug`; a versão de computador roda com `./gradlew :desktop:run`. A versão vem do git (número de commits). A versão de release só é assinada quando
existe `~/.android/hxpad-release.properties`; a chave fica fora do repositório. Pull requests, novidades da versão e as
verificações por que passam: [CONTRIBUTING.pt-BR.md](CONTRIBUTING.pt-BR.md). Traduzir o app:
[docs/TRANSLATING.pt-BR.md](docs/TRANSLATING.pt-BR.md). Todo mundo aqui segue o [Código de Conduta](CODE_OF_CONDUCT.pt-BR.md).

## Licença

[GPL-3.0-or-later](LICENSE): livre para usar, estudar, mudar e compartilhar; o que for compartilhado, mudado ou não,
continua sob a mesma licença, com o código. O HXpad se apoia no [HXtra](https://github.com/wisemandenny/hxtra), que também
está sob ela: veja o [NOTICE](NOTICE).

## Créditos

O HXpad se apoia no trabalho de outras pessoas. Obrigado.

- **Testes:** [Kazuki Terada (kazt81)](https://github.com/kazt81), que testou versão após versão num HX Stomp de verdade e relatou com cuidado o que estava errado.
- **Projetos:** [HXtra](https://github.com/wisemandenny/hxtra), de Denny Wiseman; [hx-stomp-nam-lite](https://github.com/nocaseguy/hx-stomp-nam-lite), de Derek Bui, em que o HXtra
  se baseia; e [HX Effects NAM Lite](https://github.com/scottlynn73/hx-effects-nam-lite), de scottlynn73. Todos sob a GPL-3.0 ou posterior. O que segue cada um, arquivo por arquivo, está em [NOTICE](NOTICE).
- **Serviços e dados:** [TONE3000](https://www.tone3000.com) (a equipe e os músicos que compartilham capturas e IRs), [Neural Amp Modeler](https://www.neuralampmodeler.com),
  de Steven Atkinson (MIT, o formato das capturas), [HelixHelp](https://helixhelp.com), de Jason Shimmy (o equipamento real de cada modelo), GitHub, Cloudflare
  e ntfy.sh (versões novas e relatórios de erro).
- **Android:** Kotlin, Jetpack Compose, AndroidX, CameraX, ZXing e OkHttp (Apache-2.0).
- **Computadores:** Kotlin, Compose Multiplatform, Skiko e AndroidX (Apache-2.0), Skia (BSD), libusb (LGPL-2.1), JNA (Apache-2.0 ou LGPL-2.1 ou posterior),
  JSON-java (domínio público) e OpenJDK (GPL-2.0 com a Classpath Exception).
- **Placa HXpad Bridge:** [ESP-IDF](https://github.com/espressif/esp-idf) e o componente mDNS, da Espressif (Apache-2.0); os passos dos QR codes seguem a descrição do [Project Nayuki](https://www.nayuki.io/page/qr-code-generator-library).
- **Assistente de IA:** o MCP TypeScript SDK e o Zod (MIT); [Demucs](https://github.com/adefossez/demucs), de Alexandre Défossez e outros na Meta (separa um instrumento da música), e ONNX Runtime, da Microsoft (os dois MIT).

## Também para o palco

[Stagebook](https://stagebook.app.br/), do mesmo autor: letras, cifras, partituras em PDF, setlists e backing tracks no tablet ou
celular Android, com a página virando no pedal. Grátis e sem cadastro.

## Apoio

O HXpad é gratuito. Se ele ajuda nos seus ensaios e shows: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).
