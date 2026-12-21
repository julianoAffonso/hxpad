# hxpad

[English](README.md)

Editor do HX Stomp para Android, pelo cabo USB, falando o protocolo que o HX Edit fala. Gratuito, sem conta, sem propaganda, sem
rastreio. O código é fechado: este repositório é privado ([LICENSE.md](LICENSE.md)).

## O que faz

- Presets: a lista do aparelho, selecionar, salvar em qualquer posição com um nome.
- A cadeia de sinal nas duas fileiras, desenhada como o caminho do sinal: adicionar um bloco, trocar o modelo, mover, remover,
  ligar e desligar.
- Todos os botões de um bloco, ao vivo, inclusive os que um firmware customizado (HXtra) acrescenta e o HX Edit não mostra.
- Snapshots: chamar e renomear.
- Configurações globais, página por página como no menu do próprio aparelho.
- O DSP do preset como o aparelho conta.

## Organização

- `core/`: o protocolo do aparelho e o formato de preset em Kotlin puro, sem Android. O transporte é uma interface (`Link`): o
  USB do Android, o libusb de um computador ou uma ponte sem fio servem igualmente.
- `app/`: o app Android (Jetpack Compose, minSdk 28).
- `desk/`: linha de comando que roda o `core` contra um aparelho ligado ao computador: `./gradlew :desk:run --args="status"`.
- `tools/catalog.py` e `tools/settings.py`: geram, de uma imagem de firmware, o catálogo de modelos e o de configurações
  globais que o app leva (`app/src/main/assets`).

## Compilar

`./gradlew :app:assembleDebug`. A versão vem do git (número de commits). A versão de release só é assinada quando existe
`~/.android/hxpad-release.properties`; a chave fica fora do repositório.

## Apoio

O hxpad é gratuito. Se ele ajuda nos seus ensaios e shows: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).

O hxpad é um projeto independente, sem vínculo com a Line 6 nem com a Yamaha Guitar Group.
