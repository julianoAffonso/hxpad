# O HXpad Bridge acabou: use o Controle remoto

[English](BRIDGE.md) · **Português (Brasil)**

O HXpad Bridge era um programa pequeno e separado: com o HX Stomp no USB de um computador, o app no celular ou tablet chegava a
ele pela rede. Isso agora é o **Controle remoto**, dentro do [HXpad para computadores](../README.pt-BR.md#no-computador) (menu ⋮),
e o programa separado não terá mais versões.

- **O que você já instalou continua funcionando**, com o mesmo pareamento, e o app continua se conectando a ele.
- **Para passar para o HXpad:** feche o Bridge (e desligue *Abrir junto com o computador* no menu dele), [instale o HXpad no mesmo
  computador](https://hxpad.app.br/download/) e ligue o Controle remoto. Ele lê o mesmo código, então os seus dispositivos continuam
  pareados. Só um dos dois pode ficar aberto por vez.
- **Num Linux sem tela:** `hxpad --remote-control` roda só o controle remoto, no terminal.
- **Para tirar o Bridge:** `curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall` se foi esse script que instalou,
  `sudo apt remove hxpad-bridge` para o `.deb`; qualquer outra cópia é a pasta ou o programa que você descompactou. O código de
  pareamento fica em `~/.config/hxpad` (`%APPDATA%\hxpad` no Windows).

A última versão está na [página dela](https://github.com/julianoAffonso/hxpad/releases/tag/bridge), e
`curl -fsSL https://hxpad.app.br/bridge.sh | sh` ainda a instala ou atualiza uma antiga. Passo a passo:
[ajuda](https://hxpad.app.br/ajuda/#bridge). O código em [bridge/](../bridge) é o que faz o controle remoto funcionar; a partir do
repositório, `./gradlew :desk:run --args="bridge"` também serve um HX Stomp, para desenvolvimento.

## O HX Stomp não abre

- **Linux:** o seu usuário precisa da regra udev [60-hxpad-bridge.rules](../bridge/package/linux/60-hxpad-bridge.rules) em
  `/etc/udev/rules.d/` e depois de `sudo udevadm control --reload && sudo udevadm trigger`; tire o cabo do HX Stomp e ligue de novo.
  Os pacotes `.deb` já trazem a regra. A libusb é `sudo apt install libusb-1.0-0`, e com o `avahi-utils` o app acha o computador
  sozinho.
- **Windows:** feche o HX Edit. Com o driver da Line 6, não troque nada e não use o Zadig. Sem ele, escolha **Preparar o Windows**.
  Não testado num PC com Windows e um HX Stomp.
- **Qualquer sistema:** um programa por vez fica com o HX Stomp. Feche o HX Edit, o Line 6 Updater e aquele que você não está
  usando, o HXpad ou o Bridge.

## Quem pode o quê

Vale para o programa antigo e para o Controle remoto, que aqui se chamam "a ponte".

Quem tem o código de pareamento pode mudar tudo no HX Stomp, como pelo cabo: presets, IRs, configurações globais. Por isso:

- A ponte escuta só na rede privada e aceita um dispositivo por vez.
- A conexão é cifrada (TLS 1.3, ou 1.2 no Android 9). O código de pareamento nunca passa pela rede: cada lado prova que
  sabe o código, em cima do certificado daquela mesma conexão, então um dispositivo que se ponha entre os dois é descoberto
  e nenhum dos lados fala com ele.
- O código tem 25 letras e números ao acaso (125 bits): não dá para adivinhar, nem na rede nem com o tráfego gravado.
- Alguém no mesmo Wi-Fi sem o código consegue ver que existe uma ponte e que um dispositivo fala com ela (quanto e quando,
  não o quê), consegue anunciar uma ponte falsa (o app recusa, por não receber prova dela) e consegue atrapalhar:
  derrubar o Wi-Fi ou encher a ponte de conexões para a sua falhar. Não consegue ler nem mudar nada.
- O código é tão seguro quanto o lugar em que está: na tela da ponte e no arquivo dela naquele computador, e no
  armazenamento próprio do app em cada dispositivo pareado. Uma foto da tela da ponte entrega o código; `--new-code`
  resolve.
- Um QR code ou link de outra pessoa pareia o app com a ponte *dela*, não com a sua: o app pergunta antes de seguir um
  e avisa quando isso encerraria a conexão que existe.

Achou um jeito de contornar algo disto? Veja a [política de segurança](../SECURITY.pt-BR.md).
