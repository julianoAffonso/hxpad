# HXpad

[English](README.md)

Editor do HX Stomp para Android, pelo cabo USB, falando o protocolo que o HX Edit fala. Gratuito, sem conta, sem propaganda, sem
rastreio.

## Instalar

Baixe o `hxpad.apk` da [última versão](https://github.com/julianoAffonso/hxpad/releases/latest) num celular ou tablet Android 9+
com porta USB host, instale e ligue o HX Stomp com um cabo de dados. Daí em diante o próprio app oferece cada versão nova, com
o que ela traz (Sobre → Procurar atualização).

## O que faz

- Presets: a lista do aparelho, selecionar, salvar em qualquer posição, copiar e colar em outra posição, renomear, exportar e
  abrir arquivos (o `.hxp` do próprio aparelho e o `.hlx` do HX Edit).
- A cadeia de sinal nas duas fileiras, desenhada como o caminho do sinal: adicionar um bloco, trocar o modelo, arrastar,
  remover, ligar e desligar; split e mixer com seus tipos e posições; amp com cab e cab duplo.
- Todos os botões de um bloco, ao vivo, inclusive os que um firmware customizado (HXtra) acrescenta e o HX Edit não mostra.
- Footswitches e controladores por preset: o liga/desliga de um bloco ou um botão no FS1 a FS5, EXP 1 e 2, MIDI CC ou
  snapshots; nome e cor próprios do footswitch; o Command Center.
- Snapshots: chamar, renomear, copiar, colar, cor.
- IRs e capturas NAM: importar um `.wav` ou um `.nam` do aparelho ou do TONE3000 (com a sua própria conta de lá), renomear,
  remover.
- Configurações globais, página por página como no menu do próprio aparelho, e o Global EQ.
- Backup de todos os presets e configurações num zip, e o caminho de volta: um preset ou tudo.
- O DSP do preset como o aparelho conta e, num firmware que informa, como ele mede.

## Privacidade

O app fala com o aparelho pela porta USB, ou, quando você monta uma, por uma [ponte](docs/BRIDGE.pt-BR.md) na sua própria rede
(cifrada, e só para um aparelho que você pareou). Ele usa a internet para três coisas: um tone do TONE3000 quando você pede; a consulta
de versão nova no GitHub; e, quando o próprio app falha, um aviso curto de erro para quem o faz (o erro, a tela em que estava,
o modelo do aparelho, a versão do app e o tipo de firmware do HX Stomp). Nunca um preset, um IR ou uma configuração. Uma
compilação feita deste código sem o tópico do aviso não envia aviso nenhum.

## Problemas e ideias

[Abra uma issue](https://github.com/julianoAffonso/hxpad/issues/new/choose), em português ou inglês. Um problema de segurança
vai pelo [SECURITY.pt-BR.md](SECURITY.pt-BR.md).

## Organização

- `core/`: o protocolo do aparelho e o formato de preset em Kotlin puro, sem Android. O transporte é uma interface (`Link`): o
  USB do Android, o libusb de um computador ou uma ponte sem fio servem igualmente.
- `app/`: o app Android (Jetpack Compose, minSdk 28).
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

## Apoio

O HXpad é gratuito. Se ele ajuda nos seus ensaios e shows: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).

O HXpad é um projeto independente, sem vínculo com a Line 6 nem com a Yamaha Guitar Group. HX Stomp, HX Edit, Helix e Line 6 são
marcas dos seus donos.
