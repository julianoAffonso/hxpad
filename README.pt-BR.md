<p align="center"><a href="README.md"><b>Read in English</b></a> &nbsp;|&nbsp; <b>Português</b></p>

<p align="center"><img src="docs/readme/banner-pt.png" alt="HXpad. Seu HX Stomp, fora do chão."></p>

<h1 align="center">HXpad</h1>

<p align="center">Editor do HX Stomp para tablet e celular Android e para computadores Mac, Windows e Linux.<br>Grátis, sem conta, sem propaganda, sem rastreio.</p>

<p align="center">
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Baixar-hxpad.apk-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Baixar o hxpad.apk"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Android-9%2B-1FC16B?style=for-the-badge&logo=android&logoColor=white&labelColor=1B1530" alt="Android 9+"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/tag/desktop"><img src="https://img.shields.io/badge/Computador-Mac_%C2%B7_Windows_%C2%B7_Linux-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Versão de computador: Mac, Windows, Linux"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/Licen%C3%A7a-GPL--3.0-2F7BF5?style=for-the-badge&labelColor=1B1530" alt="Licença GPL-3.0-or-later"></a>
<a href="https://buymeacoffee.com/julianoaffonso"><img src="https://img.shields.io/badge/Me_pague_um-caf%C3%A9-FFB829?style=for-the-badge&logo=buymeacoffee&logoColor=white&labelColor=1B1530" alt="Me pague um café"></a>
</p>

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

## Instalar

Baixe o `hxpad.apk` da [última versão](https://github.com/julianoAffonso/hxpad/releases/latest) num celular ou tablet Android 9+
com porta USB host, instale e ligue o HX Stomp com um cabo de dados. Daí em diante o próprio app oferece cada versão nova, com
o que ela traz (Sobre → Procurar atualização).

Para usar pelo Wi-Fi, com o HX Stomp no USB de um computador, ligue o **Controle remoto** no
[HXpad desse computador](#no-computador) e, no app, toque em **Conectar pela rede** e **Ler QR code**. Já foi testado com um aparelho
num Mac com Apple silicon; nos outros sistemas, ainda não. [Passo a passo](https://hxpad.app.br/ajuda/#bridge). O Controle remoto
tomou o lugar do programa separado HXpad Bridge, que [continua funcionando onde está instalado](docs/BRIDGE.pt-BR.md).

Um celular Android antigo pode ficar no lugar do computador: ligue o HX Stomp nele e ative ali o **Controle remoto**. Testado
com um HX Stomp de verdade num tablet com Android 13; num celular, ainda não. [Passo a passo](https://hxpad.app.br/ajuda/#phone-remote).

## No computador

**Novidade.** O HXpad nasceu no tablet, para tocar ao vivo. As mesmas telas agora rodam no Mac, no Windows e no Linux. Não precisa de Java. Baixe o seu arquivo na
[página da versão de computador](https://github.com/julianoAffonso/hxpad/releases/tag/desktop).

Onde cada um foi testado:

| Onde | Arquivo | Com um HX Stomp de verdade |
|---|---|---|
| Tablet ou celular Android 9+ | `hxpad.apk` | Testado. Instalar firmware, só pela rede |
| Mac, Apple silicon | `hxpad-desktop-mac-arm64.zip` | Testado |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` | **Não testado** |
| Windows 64 bits | `hxpad-desktop-windows-x64.zip` | **Nunca testado** |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` | **Nunca testado** |
| Debian, Ubuntu (ARM de 64 bits) | `hxpad-desktop-linux-arm64.deb` | **Nunca testado** |
| Outros Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` | **Nunca testado** |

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

Ligue o HX Stomp no computador com um cabo de dados. Só um programa fica com o aparelho por vez: antes, feche o HX Edit, o Line 6
Updater e o HXpad Bridge.

- **Controle remoto** (menu ⋮): um celular ou tablet edita o aparelho que está no cabo deste computador. Só liga com um
  ali, e o HXpad precisa ficar
  aberto. Quem estava pareado com o HXpad Bridge do mesmo computador continua pareado.
- **Num Linux sem tela**, `hxpad --remote-control` roda só o controle remoto, no terminal (ainda não testado com um aparelho).
- **Conectar pela rede**: editar um HX Stomp que está em outro computador. O endereço é escolhido ou digitado, e o código também.
- Com o controle remoto ligado, fechar a janela deixa o HXpad na barra de menus ou perto do relógio. **Retomar o HX Stomp**
  encerra a vez do outro aparelho.
- O MIDI Aprender ouve um pedal ligado no computador, e a janela volta onde estava.

Testado num Mac com Apple silicon e um HX Stomp de verdade: o cabo, editar e salvar, o roteamento, o controle remoto com um
tablet Android, a conexão pela rede e uma instalação de firmware. **Não testado**: o MIDI Aprender com um pedal de
verdade, o TONE3000 com uma conta, experimentar um firmware sem instalar e o controle remoto de um computador para outro.

<table>
<tr><td width="50%"><img src="docs/ajuda/img/pc_editor.jpg" alt="O HXpad no computador"><br><b>O HXpad no computador</b></td>
<td width="50%"><img src="docs/ajuda/img/pc_remote.jpg" alt="A janela do controle remoto, com código e endereço inventados"><br><b>A janela do controle remoto, com código e endereço inventados</b></td></tr>
</table>

## Roteamento: duas linhas, mais fácil

O HX Stomp já faz duas linhas ao mesmo tempo. O Roteamento só facilita: toque em IN, ou em ⋮ → Roteamento, escolha o que entra e
por onde cada linha sai, e o app acerta o split, o mixer e os pans. Um desenho mostra o caminho do som.

<img src="docs/ajuda/img/tablet_routing_two.jpg" width="760" alt="A tela de Roteamento: guitarra na linha A e baixo na B, um em cada saída">

- **Dois instrumentos ao mesmo tempo**, cada um com a sua cadeia, um em cada lado da entrada ou o segundo num Return.
- **Uma guitarra em dois amps**, um em cada saída: toque em **A no L, B no R**.
- **Uma linha saindo pelo Send**, por exemplo para um segundo amp: toque em **B pelo Send**.

As duas linhas dividem o DSP do aparelho. Testado num HX Stomp de verdade, com o firmware original da Line 6 e com o HXtra.
Um preset roteado de outro jeito aparece como personalizado, com o motivo, e fica como está.

## O que faz

Para cuidar de um HX Stomp, a Line 6 oferece dois programas de computador: o HX Edit, para os presets, e o Line 6 Updater, para o
firmware. O HXpad traz o trabalho dos dois para o Android e para computadores com Mac, Windows ou Linux. Não existe manual público de como o aparelho conversa com o computador,
então cada comando foi estudado um a um, e o app foi testado num HX Stomp de verdade. A [comparação com o HX Edit](docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad)
mostra item por item o que ele cobre e o que ainda falta, como os favoritos que o HX Edit guarda no aparelho (em inglês).

- [Roteamento](#roteamento-dois-caminhos-numa-tela): uma ou duas linhas, por onde cada uma entra e sai, numa tela só.
- Presets: a lista do aparelho, selecionar, salvar em qualquer posição, copiar e colar em outra posição, renomear, exportar e
  abrir arquivos (o `.hxp` do próprio aparelho e o `.hlx` do HX Edit).
- A cadeia de sinal nas duas fileiras, desenhada como o caminho do sinal: adicionar um bloco, trocar o modelo, arrastar,
  remover, ligar e desligar; split e mixer com seus tipos e posições; amp com cab e cab duplo.
- Todos os botões de um bloco, ao vivo, inclusive os que um firmware customizado (HXtra) acrescenta e o HX Edit não mostra. Para
  um firmware que o app não conhece, uma tela guiada lê do seu próprio arquivo de firmware os nomes e faixas de modelos, botões e
  configurações.
- Footswitches e controladores por preset: o liga/desliga de um bloco ou um botão no FS1 a FS5, EXP 1 e 2, MIDI CC ou
  snapshots; o número do CC pode ser aprendido de um pedal ligado no tablet, celular ou computador; nome e cor próprios do footswitch.
- Uma tela só com tudo o que os footswitches, os pedais e o carregamento do preset aberto fazem (blocos, valores e os comandos do
  Command Center) e, nas configurações globais, apenas o que vale para todos os presets.
- Snapshots: chamar, renomear, copiar, colar, cor. Com o More Snapshots do HXtra, todos os seis (ou nove, num firmware que os
  tenha): acompanhados quando mudam no aparelho, e editados, salvos e desfeitos como os três primeiros (a cor do LED deles num
  firmware que a informa).
- IRs e capturas NAM: importar um `.wav` ou um `.nam` do tablet, celular ou computador, ou do TONE3000 (com a sua própria conta de lá), renomear,
  remover.
- Configurações globais, página por página como no menu do próprio aparelho, e o Global EQ.
- Backup de todos os presets e configurações num zip, e o caminho de volta: um preset ou tudo.
- Instalar um arquivo de firmware (`.hxf`), pelo cabo ou pela rede. Leia antes o aviso acima.
- Desfazer e refazer uma mudança de cada vez, limpar todos os blocos e deixar um bloco fora do liga e desliga dos snapshots.
- Setlists e bundles do HX Edit: abrir, pegar um preset ou restaurar todos, e exportar o setlist. Os IRs saem em `.wav` e podem
  ser copiados ou movidos para outro slot. A restauração relê cada preset e diz qual o aparelho não guardou.
  Falta testar a troca de arquivos com o próprio HX Edit.
- O DSP do preset como o aparelho conta e, num firmware que informa, como ele mede.
- No computador, um assistente de IA pode ler e editar o preset aberto, e pergunta antes de salvar: [HXpad MCP](mcp/README.pt-BR.md).
- Experimentar sem aparelho: o app abre num HX Stomp de mentira, para conhecer tudo sem nada em risco.

## Qual firmware

O app pergunta ao aparelho o que ele roda ao conectar e oferece o que aquele firmware tem.

- **O 3.80.0 original da Line 6 num HX Stomp**: o aparelho recebeu a imagem da Line 6, rodada da RAM (iniciada pela USB, sem
  instalar), e foi comandado de um computador com o próprio código de protocolo do app: os 126 presets foram carregados e todos
  os blocos tinham os modelos e os botões do catálogo do app, e a edição que um músico faz (blocos, valores, footswitches,
  controladores, split e merge, snapshots, comandos) entrou no buffer de edição e foi lida de volta. Depois o app
  Android foi usado nesse firmware, também rodado da RAM, num tablet e pela rede: adicionou um bloco,
  salvou e recarregou um preset, importou um IR, mudou uma configuração global, fez um backup e restaurou tudo, do backup dele e
  de um feito pelo HX Edit. Nada de um firmware customizado é oferecido: sem NAM, sem More Blocks, sem blocos, botões ou configurações a mais.
- **HXtra** (um firmware customizado feito do 3.80.0): instalado no aparelho com que o app é feito, onde o app mudou
  os 126 presets e os trouxe de volta do próprio backup. Um preset salvo
  ali com os botões a mais do HXtra carrega vazio no firmware da Line 6; aberto de um arquivo ou backup, o app deixa esses botões
  de fora para que ele carregue.
  Se o seu HXtra tiver o bloco Bassist (uma voz de baixo uma oitava abaixo da guitarra, ainda uma proposta para o HXtra),
  o app o oferece, e não grava um preset com ele num aparelho cujo firmware não o tenha. O app já devolveu um
  preset com ele a um aparelho de verdade, com todos os valores como estavam.
- **Não testado**: um aparelho com o firmware da Line 6 instalado em vez de rodado da RAM, qualquer outra versão e qualquer outro aparelho (HX Stomp XL, HX Effects, Helix). Numa versão ou num aparelho que não conhece, o app avisa, mostra e
  seleciona os presets, e não grava o que teria de adivinhar.

Instalar um firmware pelo app já foi feito num aparelho de verdade, pela rede. Também já foi feito uma vez num Mac, pelo cabo.
Com o cabo direto no tablet ou celular, ainda não foi testado.

## Privacidade

O app fala com o aparelho pela porta USB, ou, quando você liga o Controle remoto no HXpad de um computador ou de outro celular, por ele na sua
própria rede (cifrado, e só para um aparelho que você pareou: [quem pode o quê](docs/BRIDGE.pt-BR.md#quem-pode-o-quê)). Ele usa a internet para três coisas: um tone do TONE3000 quando você pede; a consulta
de versão nova do app, do programa de computador ou, para quem o usa, do HXpad Bridge no GitHub; e, quando o próprio app falha, um aviso curto de erro para quem o faz (o erro, o nome da
tela, uma imagem pequena da tela do próprio app naquele momento, a hora, o modelo do aparelho, as versões do Android e do app e o tipo de
firmware do HX Stomp). A imagem pode
mostrar o nome e os valores de um preset; nenhum preset, IR ou configuração é enviado como arquivo. O aviso passa por
errors.hxpad.app.br (Cloudflare) e chega à fila de quem faz o app no ntfy.sh. A versão de computador envia o
mesmo aviso, com o sistema do computador no lugar do modelo, e sem o nome de usuário, o nome do computador nem os caminhos
de pastas no texto. Dá para desligar esses avisos em Sobre, no quadro Privacidade. Uma compilação feita deste código não envia aviso nenhum.

Para conferir que um arquivo baixado foi montado aqui, a partir deste código: `gh attestation verify hxpad.apk -R julianoAffonso/hxpad`, com o
[programa gh](https://cli.github.com). Vale para o app, os programas de computador e o Bridge, nas versões publicadas a partir de 28/12/2026.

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
- `bridge/`: o código por trás do controle remoto e a última versão do programa HXpad Bridge.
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

## Também para o palco

[Stagebook](https://stagebook.app.br/), do mesmo autor: letras, cifras, partituras em PDF, setlists e backing tracks no tablet ou
celular Android, com a página virando no pedal. Grátis e sem cadastro.

## Apoio

O HXpad é gratuito. Se ele ajuda nos seus ensaios e shows: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).
