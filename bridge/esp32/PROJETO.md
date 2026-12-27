# Ponte em ESP32: a "antena burra"

> **Experimento encerrado (27/12/2026).** Nunca rodou numa placa e não vai adiante: o caminho pela rede é o Controle remoto do HXpad.
> Fica aqui como registro. · **Ended experiment.** It never ran on a board and will not go on; kept as a record.

Uma placa pequena ligada à porta USB do HX Stomp que faz uma coisa só: leva os dois endpoints bulk do aparelho (OUT 0x01 e
IN 0x81 da interface 0) pelo Wi-Fi até o app, nos dois sentidos. Ela **não sabe** o que é um preset, uma sessão, um comando:
não lê o que passa. Toda a inteligência fica no app. O formato no fio é o que o `desk bridge` e o app já falam
(`core/.../Bridge.kt`, `BridgeServer.kt`, `NetLink.kt`), então o app não muda.

"Burra" não quer dizer aberta: o canal é TLS e quem fala com ela precisa provar que sabe o código de pareamento, igual à ponte
de computador (a prova de cada lado é um HMAC-SHA-256 sobre os dois sorteios e a impressão digital do certificado; o código
nunca passa pela rede).

**Estado, com franqueza (23/12/2026).** Existe um esboço de firmware em [`firmware/`](firmware/) que **compila** para ESP32-S3 e
para ESP32-S31 (ESP-IDF v6.1.1, num diretório próprio, sem instalar nada no sistema). **Nada disso rodou numa placa**: não
foi gravado, não falou com o app, não viu o HX Stomp. O que está escrito é a leitura do protocolo e da documentação da
Espressif; cada "deve funcionar" abaixo é isso mesmo, uma leitura. O que se sabe e o que não se sabe está na seção
"Estado" mais embaixo.

## Como é a peça

    HX Stomp ──cabo USB do aparelho──► tomada USB-A fêmea ──D+/D−──► ESP32 (host USB)
                                          │ VBUS 5 V ◄── fonte de 5 V ──► pino 5V da placa
                                          └ GND comum
    ESP32 ~~~~ Wi-Fi (a rede de casa, ou a própria da placa) ~~~~ tablet/celular com o app

- **A porta USB do HX Stomp não dá energia.** É porta de aparelho, e a placa é quem faz o papel de computador (host). Quem
  precisa de 5 V em VBUS, para o aparelho saber que há um host do outro lado, é a placa: a fonte de 5 V alimenta a placa e
  também o pino VBUS da tomada USB-A. O aparelho tem fonte própria e quase não puxa nada de VBUS, mas **isso não foi medido**.
- **Fiação na ESP32-S3-DevKitC-1:** D− no GPIO19, D+ no GPIO20 (são os pinos do USB nativo da S3; por isso a tomada "USB" da
  placa, a de dados, não serve ao mesmo tempo), GND com GND, VBUS da tomada no 5 V da fonte. A tomada USB-C "UART" da placa
  continua livre para gravar e ver o log.
- **Cuidado:** a documentação da Espressif pede, com PHY externa, proteção e limite de corrente no 5 V da porta host. Uma
  chave com limite de corrente (as da família TPS205x) entre a fonte e VBUS é o certo; sem ela, um curto no cabo vai à fonte.
  Fora isso, um carregador de celular de 1 A basta para este uso.
- O firmware escuta em todas as interfaces da placa (a rede de casa e a própria); como só há essas duas e as duas são
  privadas, a regra da ponte do computador ("nunca num endereço público") vale do mesmo jeito.

### Lista de peças (preços vistos em 23/12/2026; confira antes de comprar)

| Peça | Preço visto | Fonte |
|---|---|---|
| ESP32-S3-DevKitC-1 (N16), DigiKey | US$ 13,30, **0 em estoque, 8 semanas** | página do produto no DigiKey (busca de 23/12/2026) |
| ESP32-S3-DevKitC-1 (N8R2), Adafruit | US$ 17,50 | adafruit.com/product/5310 |
| ESP32-S3-DevKitC-1 em lojas de terceiros | US$ 11,89 a 13,68 (varia, menos confiável) | listagens do Walmart (busca de 23/12/2026) |
| Fonte USB 5 V, 1 A (carregador de celular) | não pesquisado | |
| Tomada USB-A fêmea com terminais (breakout) | não pesquisado | |
| Chave com limite de corrente (opcional) | não pesquisado | |
| Caixa, cabos curtos | não pesquisado | |

Os preços são de listagens; o que a placa custa no Brasil, com frete e imposto, não foi pesquisado.

## Wi-Fi, sem tela

- **Com rede de casa**: o `tools/provision.py` grava no NVS da placa o nome e a senha do Wi-Fi (se você der) e o código de
  pareamento. A placa entra na rede, anuncia `_hxpad._tcp` por mDNS (o app a acha sozinho, como acha a ponte do computador) e
  escuta na porta 4246.
- **Sem rede (palco)**, ou se a rede de casa não respondeu em 30 s, ou sem Wi-Fi gravado: a placa levanta a **rede própria**
  `HXpad-Bridge-XXXX` (XXXX vem do endereço da placa), WPA2, no endereço 192.168.4.1. **A senha dessa rede é o próprio
  código de pareamento** (os 25 caracteres, sem os traços): quem está nela já sabe o código. O tablet entra nessa rede e
  conecta em 192.168.4.1 (ou escolhe a ponte na lista, se o mDNS passar). Perde-se a internet do tablet enquanto isso.
- **Trocar a rede**: na rede própria, a página `http://192.168.4.1/` pede o nome e a senha do Wi-Fi e reinicia. Segurar o botão
  BOOT por 3 s apaga o Wi-Fi gravado e reinicia na rede própria.
- Wi-Fi sem economia de energia (`WIFI_PS_NONE`): o aparelho encerra a sessão se ficar uns 4 s sem notícia, então a latência
  estável importa mais que a economia.

## Pareamento sem tela

Uma placa sem tela não tem onde mostrar 25 caracteres, então o código **nasce no computador, na hora de gravar**:

    . esp-idf/export.sh
    python bridge/esp32/firmware/tools/provision.py --ssid MINHA_REDE --password SENHA --flash /dev/ttyUSB0

O script sorteia o código com o gerador do sistema, grava-o na partição NVS da placa e o mostra uma vez, no mesmo formato do
app (cinco grupos de cinco). É esse o momento de digitá-lo no app ou anotá-lo (uma etiqueta embaixo da caixa serve, já que a
placa fica com você). O firmware **nunca** escreve o código no log. Para ter outro código, grava-se de novo (`--code` repete
um código antigo numa placa de reposição). O arquivo `nvs.bin` que o script deixa tem o código: apague depois de gravar.
(O script gera a imagem do NVS e foi rodado sem placa; a gravação em placa não foi.)

LEDs (um LED, GPIO 2 por padrão; muda em `idf.py menuconfig` → HXpad bridge): pisca rápido = rede própria no ar (modo de
configuração); um piscar curto por segundo = sem Wi-Fi ainda; dois piscares = Wi-Fi, mas sem HX Stomp na USB; aceso fixo =
pronto; aceso com dois apagões = um app conectado.

## Gravar e atualizar

Primeira vez (precisa do ESP-IDF; o v6.1.1 foi o usado, e baixa a biblioteca de USB host `espressif/usb` e o `mdns` no
primeiro build, do registro de componentes da Espressif):

    cd bridge/esp32/firmware
    idf.py set-target esp32s3        # ou esp32s31
    idf.py build
    idf.py -p /dev/ttyUSB0 flash
    python tools/provision.py ...   # acima

Atualizar: o mesmo `idf.py flash` pelo cabo; o NVS (código e Wi-Fi) fica. **Atualização pelo ar (OTA) não existe ainda**, e
quando existir tem que ser assinada, senão é a porta de entrada mais fácil da peça. Também não estão ligados a criptografia
de flash nem o boot seguro: quem tem a placa na mão lê o código do NVS.

## A pergunta em aberto: o HX Stomp funciona a 12 Mb/s?

**Atualização, 24/12/2026: quase certo que sim.** Lido no aparelho e no firmware 3.80, sem placa nenhuma:

- o HX Stomp responde ao *device qualifier*, a pergunta do USB 2.0 a quem fala as duas velocidades (recusa a
  *other-speed configuration*, que viria a seguir);
- o firmware guarda, logo depois dessa resposta, uma segunda configuração, com pacotes de 64 bytes, os de full speed. Ela tem uma
  interface só, a do editor (classe 0xFF, bulk 0x81 e 0x01), que é a que a ponte usa. **Não tem áudio nem MIDI.**

Falta a prova: ligar o aparelho no ESP32-S3 e abrir uma sessão. O texto abaixo é de antes disso.

O ESP32-S3 só fala USB **full speed (12 Mb/s)**; a documentação da Espressif diz que o host da S3 suporta full e low speed. O
HX Stomp liga a **480 Mb/s (high speed)** no Mac, com pacotes bulk de 512 bytes (medido). Um aparelho USB 2.0 de high speed deve
saber se apresentar também a 12 Mb/s (com pacotes de 64 bytes), mas **ninguém tentou isso com o HX Stomp**: o firmware dele
pode simplesmente não oferecer a interface 0 nesse modo, ou oferecê-la de outro jeito, ou o protocolo (o app diz ao aparelho
que a transferência é de 512 bytes) pode não gostar de pacotes de 64. Há uma segunda dúvida pequena: que tamanho de transferência a placa anuncia ao app (o `mtu` do READY). O firmware diz 512, como o `desk` num computador; o `AndroidLink` do app diz o tamanho do pacote do endpoint, que a 12 Mb/s seria 64. O app repassa esse número ao aparelho, então vale testar os dois. É a incógnita que decide entre a S3 (a mais barata) e
as placas de high speed.

**Aritmética (não é medição):**

- Full speed: 19 transações bulk de 64 bytes por quadro de 1 ms no máximo pela especificação, ou seja, no teto ≈ 1,2 MB/s;
  contando o resto, ≈ 1 MB/s é um número razoável. O firmware lê o IN em transferências de 512 bytes (8 pacotes) justamente
  para não deixar o barramento parado entre pedidos; com um pacote por pedido seriam ≈ 64 KB/s.
- Um preset inteiro (o buffer de edição) tem 2112 bytes (medido pela ponte do computador): 33 pacotes de 64 bytes, ≈ 2 ms de
  barramento. Um backup de 126 presets, se cada um ocupar uns 2 a 4 KB, é ≈ 250 a 500 KB: ≈ 0,3 a 0,6 s de USB. As IRs: se
  forem 8 KB cada (2048 amostras de 4 bytes, como o `desk irput` manda) e houver umas 128, ≈ 1 MB: ≈ 1 s de USB. Instalar
  firmware pela ponte seriam dezenas de MB: possível em tese, mas não é o que se quer fazer por Wi-Fi.
- Wi-Fi e TLS: a Espressif publica números de iperf na casa de dezenas de Mb/s para TCP na S3 (não medido aqui), e a S3 tem
  aceleração de AES e SHA em hardware, que o TLS usa (AES-GCM). Sobra folga sobre 1 MB/s de USB.
- Logo, **a velocidade não é o problema**; a latência e a estabilidade são. O que corta a sessão é o silêncio de ~4 s do
  aparelho: um Wi-Fi que trava por esse tempo derruba a sessão, igual na ponte do computador. A ida e volta que a ponte do
  computador mediu no loopback é ≈ 0,4 ms; num Wi-Fi bom, alguns ms, o que dá folga larga.
- Memória: a S3 sem PSRAM tem algumas centenas de KB de heap; uma sessão TLS e as filas de USB cabem (a fila de IN tem 32 × 516
  bytes ≈ 16 KB). O binário ocupa ≈ 0,96 MB dos 1,5 MB da partição.

**O teste barato, antes de comprar placa:** ligar o aparelho por um **hub USB que só fale full speed** (um hub USB 1.1 antigo,
ou um hub 2.0 num computador antigo de controlador USB 1.1) e rodar o `desk status` e o `desk backup` no computador. Se o
aparelho se apresentar, a interface 0 aparecer com os endpoints 0x01/0x81 e o backup passar, a S3 serve. (No Raspberry Pi, o
driver antigo `dwc_otg` aceitava `dwc_otg.speed=1` para forçar full speed; não verificado nos kernels atuais.) Se não passar,
o caminho é uma placa de high speed (abaixo). O próprio firmware loga, ao abrir o aparelho, o tamanho do pacote de cada
endpoint, que diz a que velocidade ele se apresentou.

Esse teste mexe no aparelho real: faça-o só quando nada mais o estiver usando (não no meio de uma instalação de firmware).

## Chips e placas

| Chip | USB host | Rádio | Para nós |
|---|---|---|---|
| ESP32-S3 | só full speed, 12 Mb/s | Wi-Fi 4 e Bluetooth LE | **Alvo do esboço.** O mais barato e fácil de achar; só serve se o teste a full speed passar |
| ESP32-S31 | high speed (480 Mb/s), PHY no chip | Wi-Fi 6 (2,4 GHz) e Bluetooth 5.4 no chip | Compila (`idf.py set-target esp32s31`), **nunca rodou**. Preço do chip US$ 4,51 no lançamento (Hackster); placa "WeAct S31 Core Board" por volta de US$ 11,25 no AliExpress (CNX Software, 7/12/2026), mas **conferir se a tomada USB-C da placa é a OTG de high speed**: a "Waveshare ESP32-S31-Zero" tem a USB-C ligada ao USB Serial/JTAG, não ao OTG. Estoque e preço de placas ainda instáveis |
| ESP32-P4 + ESP32-C6 | high speed no P4 | no C6, ligado por SDIO | Alvo `esp32p4` só como ponto de partida: o Wi-Fi do firmware não foi adaptado (precisa de `esp_wifi_remote`/`esp_hosted`) e não foi compilado. Placa Function-EV: US$ 57,50 na versão que o DigiKey marca como obsoleta, US$ 88,10 na substituta (DigiKey, 23/12/2026); mais cara que a S3 e a S31 |
| ESP32, C3, C6 | não têm host USB | | Não servem |

### E o Raspberry Pi?

O pacote Linux arm64 da ponte de computador (`docs/BRIDGE.md`) deve rodar num Raspberry Pi com sistema de 64 bits; não foi
testado, e **não há serviço nem ajuste de memória para ele**. Para uma ponte deixada no pedalboard o plano é a ESP32. A
comparação, para registro (Pi Zero 2 W: US$ 15 no lançamento, segundo raspberrypi.com; US$ 17,25 numa listagem da SparkFun
vista em 2026, sem data confiável; quad-core Cortex-A53 de 1 GHz e 512 MB de RAM):

| | ESP32-S3 (esboço) | Raspberry Pi Zero 2 W com o pacote arm64 |
|---|---|---|
| Preço | placa de US$ 11 a 17 (acima), mais fonte e tomada | US$ 15 a 17, mais cartão SD, fonte, adaptador OTG |
| USB do host | full speed, 12 Mb/s (incógnita) | USB 2.0 OTG, high speed |
| Energia | não medida; é um microcontrolador | não medida; um computador pequeno rodando Linux e Java |
| Tempo até ficar pronta | firmware próprio: da ordem de poucos segundos (estimativa, não medido) | sistema + Java: dezenas de segundos (estimativa, não medido) |
| Esforço | firmware novo a escrever e testar (este esboço) | quase nenhum: o mesmo programa; cartão SD que pode corromper |

## Estado

**Compilado (verdade):** `idf.py build` passou para `esp32s3` e `esp32s31` com o ESP-IDF v6.1.1 (mbedTLS 4.1 e a biblioteca
`espressif/usb` 1.x do registro de componentes). O `esp32p4` não foi compilado.
Os consertos de 24/12/2026 (prazo para provar o código, envio que não espera para sempre, a corrida entre escrever e o
aparelho sair, nome de rede e chave no tamanho máximo) só foram compilados arquivo por arquivo com o ESP-IDF v5.5.5, para
`esp32s3`: o `tls_identity.c` pede o mbedTLS do v6, então a imagem inteira ainda falta compilar de novo com o v6.

**Rodado: nada em placa.** Isto é, **não testado**, e precisa de uma placa e de uma pessoa: (1) se grava e liga; (2) o
autoteste do pareamento no início (compara a prova HMAC com um valor que o teste do app, `PairingVectorTest`, também fixa);
(3) o handshake TLS com o app de verdade (o app aceita TLS 1.2; a placa aceita 1.2, e 1.3 se estiver ligado no sdkconfig); (4) o host USB achar o HX Stomp
a 12 Mb/s; (5) o `desk rt --bridge` e o app passando pela placa; (6) uma sessão de horas sem cair; (7) memória (heap livre
durante uma sessão); (8) a recuperação quando o aparelho é desligado e ligado; (9) a segunda conexão ser recusada como "ocupada".

**Deliberadamente simples (a revisar):** uma conexão por vez, igual à ponte do computador; quem fica 2,5 s sem dar notícia é
trocado por quem chega. O que o firmware faz com um quadro `OUT` é entregá-lo ao USB sem olhar; um quadro maior que 4096 bytes
encerra a conexão (o protocolo permite 65535; as transferências do aparelho são de 512). Não há o "descarte de dados velhos por
500 ms" que o `UsbLink` faz ao abrir o aparelho: a fila de IN é só esvaziada no início da sessão.

**Fraquezas conhecidas:** sem boot seguro nem criptografia de flash (o código está em claro no NVS); sem OTA; o certificado é
gerado a cada início (como na ponte do computador), então a primeira conexão depois de ligar custa a geração de uma chave
P-256 (não medido); o código também é a senha da rede própria, então quem a vê tem as duas coisas.

## Próximos passos

1. Fazer o teste do hub full speed (acima). É o que decide o chip.
2. Com uma placa na mão: gravar, ver o autoteste, o log do USB (tamanho de pacote), e uma conexão do `desk rt --bridge`.
3. Medir: tempo de boot até aceitar conexão, heap livre, ida e volta no Wi-Fi.
4. Se a S3 falhar: S31 com uma placa de high speed conferida no esquema, com o mesmo firmware.
5. Depois: caixa, LED melhor, OTA assinada, criptografia de flash.
