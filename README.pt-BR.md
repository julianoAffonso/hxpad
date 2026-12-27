<p align="center"><a href="README.md"><b>Read in English</b></a> &nbsp;|&nbsp; <b>Português</b></p>

<p align="center"><img src="docs/readme/banner-pt.png" alt="HXpad. Seu HX Stomp, fora do chão."></p>

<h1 align="center">HXpad</h1>

<p align="center">Editor do HX Stomp para tablet e celular Android, Mac e Linux.<br>Grátis, sem conta, sem propaganda, sem rastreio.</p>

<p align="center">
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Baixar-hxpad.apk-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Baixar o hxpad.apk"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Android-9%2B-1FC16B?style=for-the-badge&logo=android&logoColor=white&labelColor=1B1530" alt="Android 9+"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/Licen%C3%A7a-GPL--3.0-2F7BF5?style=for-the-badge&labelColor=1B1530" alt="Licença GPL-3.0-or-later"></a>
<a href="https://buymeacoffee.com/julianoaffonso"><img src="https://img.shields.io/badge/Me_pague_um-caf%C3%A9-FFB829?style=for-the-badge&logo=buymeacoffee&logoColor=white&labelColor=1B1530" alt="Me pague um café"></a>
</p>

<table>
<tr><td width="50%"><img src="docs/ajuda/img/tablet_two_paths.jpg" alt="Um preset com dois caminhos"><br><b>A cadeia inteira de uma vez</b></td>
<td width="50%"><img src="docs/ajuda/img/tablet_commands.jpg" alt="Command Center"><br><b>O que cada pedal faz</b></td></tr>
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

Para usar pelo Wi-Fi, com o HX Stomp no USB de um computador, abra o [HXpad Bridge](https://github.com/julianoAffonso/hxpad/releases/tag/bridge) nesse
computador e, no app, toque em **Conectar pela rede** e **Ler QR code**. No macOS e no Linux ela também se instala com um comando:
`curl -fsSL https://hxpad.app.br/bridge.sh | sh`. A conexão já foi testada com um aparelho num Mac com Apple silicon; nos outros
sistemas, ainda não. [Passo a passo](https://hxpad.app.br/ajuda/#bridge).

## No computador

O mesmo editor roda no Mac e no Linux; um pacote para Windows, não testado num PC com Windows e um aparelho, vem na próxima
publicação. Baixe na
[página da versão de computador](https://github.com/julianoAffonso/hxpad/releases/tag/desktop); não precisa de Java. O programa não é
assinado pela Apple, então o Mac bloqueia na primeira vez: feche o aviso e vá em Ajustes do Sistema → Privacidade e Segurança →
**Abrir Mesmo Assim**. Para Linux há um `.deb` (Debian, Ubuntu, Raspberry Pi OS 64 bits) e um `.tar.gz` com `install.sh`; nenhum foi
testado com um HX Stomp ainda. [Passo a passo](https://hxpad.app.br/ajuda/#computer).

Ligue o HX Stomp no computador com um cabo de dados. Só um programa fica com o aparelho por vez: antes, feche o HX Edit, o Line 6
Updater e o HXpad Bridge.

- **Controle remoto** (menu ⋮): um celular ou tablet edita o aparelho que está no cabo deste computador. No mesmo computador, ele
  substitui o HXpad Bridge, com o mesmo código de pareamento. O HXpad Bridge continua existindo como programa próprio. O HXpad
  precisa ficar aberto.
- **Conectar pela rede**: editar um HX Stomp que está em outro computador. O endereço é escolhido ou digitado, e o código também.
- O MIDI Aprender ouve um pedal ligado no computador, o HXpad se atualiza sozinho e a janela volta onde estava.

Testado num Mac com Apple silicon e um HX Stomp de verdade: o cabo, o controle remoto com um tablet Android, a conexão pelo
programa Bridge e uma instalação de firmware. **Não testado**: Linux, Mac Intel, o MIDI Aprender com um pedal de verdade, o
TONE3000 com uma conta e experimentar um firmware sem instalar.

<table>
<tr><td width="50%"><img src="docs/ajuda/img/pc_editor.jpg" alt="O HXpad no computador"><br><b>O HXpad no computador</b></td>
<td width="50%"><img src="docs/ajuda/img/pc_remote.jpg" alt="A janela do controle remoto, com código e endereço inventados"><br><b>A janela do controle remoto, com código e endereço inventados</b></td></tr>
</table>

## O que faz

Para cuidar de um HX Stomp, a Line 6 oferece dois programas de computador: o HX Edit, para os presets, e o Line 6 Updater, para o
firmware. O HXpad traz o trabalho dos dois para o Android, e para um computador com Mac ou Linux. Não existe manual público de como o aparelho conversa com o computador,
então cada comando foi estudado um a um, e o app foi testado num HX Stomp de verdade. A [comparação com o HX Edit](docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad)
mostra item por item o que ele cobre e o que ainda falta, como os favoritos que o HX Edit guarda no aparelho (em inglês).

- Presets: a lista do aparelho, selecionar, salvar em qualquer posição, copiar e colar em outra posição, renomear, exportar e
  abrir arquivos (o `.hxp` do próprio aparelho e o `.hlx` do HX Edit).
- A cadeia de sinal nas duas fileiras, desenhada como o caminho do sinal: adicionar um bloco, trocar o modelo, arrastar,
  remover, ligar e desligar; split e mixer com seus tipos e posições; amp com cab e cab duplo.
- Todos os botões de um bloco, ao vivo, inclusive os que um firmware customizado (HXtra) acrescenta e o HX Edit não mostra. Para
  um firmware que o app não conhece, uma tela guiada lê do seu próprio arquivo de firmware os nomes e faixas de modelos, botões e
  configurações.
- Footswitches e controladores por preset: o liga/desliga de um bloco ou um botão no FS1 a FS5, EXP 1 e 2, MIDI CC ou
  snapshots; o número do CC pode ser aprendido de um pedal ligado no tablet ou celular; nome e cor próprios do footswitch; o Command Center.
- Snapshots: chamar, renomear, copiar, colar, cor. Com o More Snapshots do HXtra, os seis: acompanhados quando mudam no aparelho,
  e editados, salvos e desfeitos no 4 a 6 como nos três primeiros (a cor do LED deles num firmware que a informa).
- IRs e capturas NAM: importar um `.wav` ou um `.nam` do aparelho ou do TONE3000 (com a sua própria conta de lá), renomear,
  remover.
- Configurações globais, página por página como no menu do próprio aparelho, e o Global EQ.
- Backup de todos os presets e configurações num zip, e o caminho de volta: um preset ou tudo.
- Instalar um arquivo de firmware (`.hxf`), pelo cabo ou pela ponte. Leia antes o aviso acima.
- Desfazer e refazer uma mudança de cada vez, limpar todos os blocos e deixar um bloco fora do liga e desliga dos snapshots.
- Setlists e bundles do HX Edit: abrir, pegar um preset ou restaurar todos, e exportar o setlist. Os IRs saem em `.wav` e podem
  ser copiados ou movidos para outro slot. A restauração relê cada preset e diz qual o aparelho não guardou.
  Falta testar a troca de arquivos com o próprio HX Edit.
- O DSP do preset como o aparelho conta e, num firmware que informa, como ele mede.
- Experimentar sem aparelho: o app abre num HX Stomp de mentira, para conhecer tudo sem nada em risco.

## Qual firmware

O app pergunta ao aparelho o que ele roda ao conectar e oferece o que aquele firmware tem.

- **O 3.80.0 original da Line 6 num HX Stomp**: o aparelho recebeu a imagem da Line 6, rodada da RAM (iniciada pela USB, sem
  instalar), e foi comandado de um computador com o próprio código de protocolo do app: os 126 presets foram carregados e todos
  os blocos tinham os modelos e os botões do catálogo do app, e a edição que um músico faz (blocos, valores, footswitches,
  controladores, split e merge, snapshots, comandos) entrou no buffer de edição e foi lida de volta. Depois o app
  Android foi usado nesse firmware, também rodado da RAM, num tablet e pela [ponte](docs/BRIDGE.pt-BR.md): adicionou um bloco,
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

Instalar um firmware pelo app já foi feito num aparelho de verdade, pela ponte. Também já foi feito uma vez num Mac, pelo cabo.
Com o cabo direto no tablet ou celular, ainda não foi testado.

## Privacidade

O app fala com o aparelho pela porta USB, ou, quando você monta uma, por uma [ponte](docs/BRIDGE.pt-BR.md) na sua própria rede
(cifrada, e só para um aparelho que você pareou). Ele usa a internet para três coisas: um tone do TONE3000 quando você pede; a consulta
de versão nova do app ou da ponte no GitHub; e, quando o próprio app falha, um aviso curto de erro para quem o faz (o erro, o nome da
tela, uma imagem pequena da tela do próprio app naquele momento, a hora, o modelo do aparelho, as versões do Android e do app e o tipo de
firmware do HX Stomp). A imagem pode
mostrar o nome e os valores de um preset; nenhum preset, IR ou configuração é enviado como arquivo. O aviso passa por
errors.hxpad.app.br (Cloudflare) e chega à fila de quem faz o app no ntfy.sh. A versão de computador envia o
mesmo aviso, com o sistema do computador no lugar do modelo, e sem o nome de usuário, o nome do computador nem os caminhos
de pastas no texto. Uma compilação feita deste código não envia aviso nenhum.

## Problemas e ideias

[Abra uma issue](https://github.com/julianoAffonso/hxpad/issues/new/choose), em português ou inglês. Um problema de segurança
vai pelo [SECURITY.pt-BR.md](SECURITY.pt-BR.md).

## Organização

- `core/`: o protocolo do aparelho e o formato de preset em Kotlin puro, sem Android. O transporte é uma interface (`Link`): o
  USB do Android, o libusb de um computador ou uma ponte sem fio servem igualmente.
- `app/`: o app Android (Jetpack Compose, minSdk 28).
- `shared/`: as telas e a sessão, um código só para o app Android (`app/`) e para a versão de computador (`desktop/`).
- `desk/`: linha de comando que roda o `core` contra um aparelho ligado ao computador: `./gradlew :desk:run --args="status"`.
  O comando `bridge` serve esse aparelho ao app pela rede: [docs/BRIDGE.pt-BR.md](docs/BRIDGE.pt-BR.md).
- `tools/catalog.py` e `tools/settings.py`: geram, de uma imagem de firmware, o catálogo de modelos e o de configurações
  globais que o app leva (`app/src/main/assets`).

## Compilar e contribuir

`./gradlew :core:test :app:assembleDebug`. A versão vem do git (número de commits). A versão de release só é assinada quando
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
