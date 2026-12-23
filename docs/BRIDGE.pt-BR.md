# A ponte: o HX Stomp pela rede

[English](BRIDGE.md) · **Português (Brasil)**

O HX Stomp não tem rádio. A ponte é um programa pequeno num computador que tem o aparelho na porta USB; o app, num celular
ou tablet na mesma rede, chega ao aparelho por ela, e tudo funciona como pelo cabo. O computador pode ser um Mac (ou
qualquer computador com Java e libusb) ou um Raspberry Pi deixado no pedalboard.

**Para que ela existe.** A ponte nasceu para o desenvolvimento do HXpad: com ela o app roda num tablet ou no emulador
enquanto o aparelho fica ligado no computador de quem programa. Nada impede o uso no dia a dia, e ela funciona bem assim;
só não é o caminho principal, que continua sendo o cabo USB direto no celular ou tablet.

**O que vem depois.** O plano é uma ponte sem computador: um firmware para ESP32, neste mesmo repositório, numa placa
pequena ligada ao HX Stomp que leva o aparelho ao Wi-Fi. Ainda não existe.

O que não vem pela rede: os medidores de nível, que o app lê do áudio USB do aparelho (um firmware customizado que
informa os níveis continua mostrando).

## Num Mac

1. Uma vez: `brew install libusb`, e Java 21 para compilar (`brew install openjdk@21`).
2. Numa cópia deste repositório: `./gradlew :desk:installDist`.
3. Feche o HX Edit e o Line 6 Updater (só um programa por vez fala com o aparelho), ligue o HX Stomp no Mac e rode
   `desk/build/install/desk/bin/desk bridge`.

A ponte mostra o endereço, o código de pareamento e um QR code, e depois uma linha para cada aparelho que entra e sai.
Se o firewall do macOS perguntar se o `java` pode aceitar conexões, permita. Ctrl-C encerra a ponte.

O áudio USB do HX Stomp continua funcionando no Mac enquanto a ponte roda.

## No app

Sem nada na porta USB do celular ou tablet, a primeira tela tem **Conectar pela rede**. Uma ponte na mesma rede aparece
ali sozinha: toque nela e digite o código de pareamento, uma vez. Ou digite o endereço que a ponte mostrou. Ou aponte a
câmera do aparelho para o QR code e abra o link que ela ler. Daí em diante a ponte fica na lista, a um toque;
**Esquecer** apaga a ponte e o código do aparelho. **Sobre → Desconectar** deixa a ponte livre para outro aparelho (um
por vez).

O Android 17 pergunta se o HXpad pode acessar aparelhos da rede local: para isto, precisa do sim.

## Num Raspberry Pi Zero 2 W

Ainda não rodou num Pi: estes são os passos como devem ser, para quem rodar primeiro corrigir.

**Ligação e energia.** O Pi Zero 2 W tem duas portas micro-USB. A `PWR IN` recebe a fonte de 5 V do próprio Pi (2,5 A): a
porta USB do HX Stomp não fornece energia, então o Pi não funciona alimentado pelo aparelho. A `USB` é a de dados: nela
vão um adaptador OTG micro-USB (plugue micro-B para tomada USB-A) e o cabo USB de sempre do aparelho. Com o Pi na única
porta USB do HX Stomp, nenhum computador fica nela: sem HX Edit e sem áudio USB para o computador enquanto o Pi estiver
ligado.

**Programas.** Raspberry Pi OS Lite (64 bits), com o Wi-Fi configurado no Raspberry Pi Imager. Depois, no Pi:

    sudo apt install default-jre-headless libusb-1.0-0 avahi-utils
    echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="0e41", MODE="0660", GROUP="plugdev"' | sudo tee /etc/udev/rules.d/60-hx-stomp.rules
    sudo udevadm control --reload && sudo udevadm trigger

A regra deixa um usuário do grupo `plugdev` (o usuário padrão está nele) abrir o aparelho sem ser root. O `avahi-utils`
é o que anuncia a ponte para o app; sem ele o endereço é digitado.

No computador que tem a cópia do repositório, compile a ponte e copie para o Pi (o nome e o usuário são os que você deu
ao Pi):

    ./gradlew :desk:installDist
    scp -r desk/build/install/desk pi@raspberrypi.local:hxpad-bridge

Rode uma vez à mão no Pi, para ver funcionar e parear o app: `~/hxpad-bridge/bin/desk bridge`.

**Ao ligar.** `/etc/systemd/system/hxpad-bridge.service`:

    [Unit]
    Description=HXpad bridge
    After=network-online.target
    Wants=network-online.target

    [Service]
    User=pi
    ExecStart=/home/pi/hxpad-bridge/bin/desk bridge
    Restart=always
    RestartSec=3

    [Install]
    WantedBy=multi-user.target

Depois `sudo systemctl enable --now hxpad-bridge`. O código de pareamento é o mesmo de uma partida para a outra (fica em
`~/.config/hxpad/bridge-code`, que só aquele usuário lê), então o app pareado à mão continua funcionando.
`journalctl -u hxpad-bridge -o cat` mostra o que a ponte escreveu, com o QR code. A ponte escuta no endereço que o Pi
tinha quando ela começou; se o roteador der outro ao Pi, reinicie o serviço (ou fixe o endereço do Pi no roteador).

## Opções

    desk bridge [--port N] [--bind ENDEREÇO] [--name NOME] [--new-code] [--no-announce]

- `--port N`: outra porta que não a 4246.
- `--bind ENDEREÇO`: o endereço em que escutar. Sem isso a ponte acha o endereço do computador na rede privada (10.x,
  172.16-31.x, 192.168.x) e escuta só nele: nunca num endereço público, no de uma VPN ou em todos.
- `--name NOME`: o nome que o app mostra para esta ponte (sem isso, o nome do computador).
- `--new-code`: joga o código de pareamento fora e faz outro. Todo aparelho pareado antes precisa receber o novo.
- `--no-announce`: não anuncia a ponte na rede; o app então precisa do endereço digitado.

## Quem pode o quê

Quem tem o código de pareamento pode mudar tudo no HX Stomp, como pelo cabo: presets, IRs, configurações globais. Por isso:

- A ponte escuta só na rede privada e aceita um aparelho por vez.
- A conexão é cifrada (TLS 1.3, ou 1.2 no Android 9). O código de pareamento nunca passa pela rede: cada lado prova que
  sabe o código, em cima do certificado daquela mesma conexão, então um aparelho que se ponha entre os dois é descoberto
  e nenhum dos lados fala com ele.
- O código tem 25 letras e números ao acaso (125 bits): não dá para adivinhar, nem na rede nem com o tráfego gravado.
- Alguém no mesmo Wi-Fi sem o código consegue ver que existe uma ponte e que um aparelho fala com ela (quanto e quando,
  não o quê), consegue anunciar uma ponte falsa (o app recusa, por não receber prova dela) e consegue atrapalhar:
  derrubar o Wi-Fi ou encher a ponte de conexões para a sua falhar. Não consegue ler nem mudar nada.
- O código é tão seguro quanto o lugar em que está: na tela da ponte e no arquivo dela naquele computador, e no
  armazenamento próprio do app em cada aparelho pareado. Uma foto da tela da ponte entrega o código; `--new-code`
  resolve.
- Um QR code ou link de outra pessoa pareia o app com a ponte *dela*, não com a sua: o app pergunta antes de seguir um.

Achou um jeito de contornar algo disto? Veja a [política de segurança](../SECURITY.pt-BR.md).

## Quando não funciona

- **"Nenhuma ponte respondeu"**: o aparelho está em outra rede (um Wi-Fi de convidados costuma separar os aparelhos), a
  ponte não está rodando, ou um firewall no computador está no caminho.
- **"A ponte está lá, mas sem HX Stomp"**: o HX Stomp está desligado ou fora da USB, ou o HX Edit está com ele
  ("interface 0 is taken").
- **"Outro aparelho está usando a ponte"**: um por vez; o outro sai em Sobre → Desconectar.
- Valores atrasados ou sessão que cai: o HX Stomp encerra uma sessão de que não tem notícia por quatro segundos, então
  um Wi-Fi que trava por esse tempo encerra. A linha da ponte para cada aparelho que sai diz quanto demorou a ida e
  volta; numa rede boa são poucos milissegundos.
