# hxpad

Editor do HX Stomp para Android, pelo cabo USB, falando o mesmo protocolo que o HX Edit usa. Em construção.

- `core/`: o protocolo do aparelho e o formato de preset, em Kotlin puro, sem Android. O meio de transporte é uma interface
  (`Link`), para que o cabo USB do Android, o libusb de um computador ou uma ponte sem fio sirvam igualmente.
- `desk/`: ferramenta de linha de comando que roda o `core` contra um aparelho ligado ao computador (libusb), para testar o
  protocolo antes de ir para o Android: `./gradlew :desk:run --args="status"` (ou `presets`, `select N`, `roundtrip`).

O protocolo foi aprendido das ferramentas do projeto [HXtra](https://github.com/wisemandenny/hxtra) (`tools/hx_ctl.py` e
`tools/hx_dfu_reboot.py`).

Os testes de ida e volta leem presets tirados de um aparelho em `~/Documents/hx-stomp-backup-2026-12-20` (fora do
repositório: são do dono do aparelho) e são pulados quando a pasta não existe.
