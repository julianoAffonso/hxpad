# Ponte em ESP32: a "antena burra"

> **Retomado em 31/12/2026**, como um adaptador ("dongle") que fica no pedalboard, na USB do HX Stomp, para um tablet com o
> HXpad. Encerrado em 27/12/2026, voltou quatro dias depois. O firmware compila e foi provado no computador; **numa placa,
> nunca rodou**. O primeiro passo com a placa é o diagnóstico (seção "Passo 1").
> · **Resumed on 31/12/2026** as a dongle for a tablet. It builds and was tried on a computer; it has never run on a board.

Uma placa pequena ligada à porta USB do HX Stomp que faz uma coisa só: leva os dois endpoints bulk do aparelho (OUT 0x01 e
IN 0x81 da interface 0) pelo Wi-Fi até o app, nos dois sentidos. Ela **não sabe** o que é um preset, uma sessão, um comando:
não lê o que passa. Toda a inteligência fica no app. O formato no fio é o que o `desk bridge` e o app já falam
(`core/.../Bridge.kt`, `BridgeServer.kt`, `NetLink.kt`), então o app não muda.

"Burra" não quer dizer aberta: o canal é TLS e quem fala com ela precisa provar que sabe o código de pareamento, igual à ponte
de computador (a prova de cada lado é um HMAC-SHA-256 sobre os dois sorteios e a impressão digital do certificado; o código
nunca passa pela rede).

**Estado, com franqueza (31/12/2026).** O firmware em [`firmware/`](firmware/) compila para ESP32-S3 com o ESP-IDF v5.5.5 e
fala o protocolo de hoje. O servidor, o pareamento, o TLS e o código de USB foram compilados no computador e testados contra o
lado do app (`core/.../BoardTest.kt`), com um USB de mentira por baixo. **Nada foi gravado numa placa nem viu o HX Stomp**, e o
Wi-Fi não foi testado de forma nenhuma. Detalhes em "Estado", mais embaixo.

A placa é uma **ESP32-S3 N8R2** (8 MB de flash, 2 MB de PSRAM).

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

LEDs (um LED comum, GPIO 2 por padrão; muda em `idf.py menuconfig` → HXpad bridge. O LED da DevKitC-1 é RGB endereçável, que
este firmware não acende: sem um LED seu no GPIO 2, olhe o log): pisca rápido = rede própria no ar; um piscar curto por segundo
= sem Wi-Fi ainda; dois piscares = Wi-Fi, mas sem HX Stomp na USB; aceso fixo = pronto; aceso com dois apagões = um app
conectado.

Se a rede de casa cair por 30 s, a rede própria sobe; a de casa é procurada de novo a cada 30 s, só enquanto ninguém está na
própria. Quando ela volta e não há ninguém na própria, a própria (e a página de configuração dela) é desligada.

## Compilar e gravar

Precisa do ESP-IDF 5.5 (o que foi usado; o 6 também deve servir, mas as mudanças de 31/12/2026 não foram compiladas nele). A
única biblioteca de fora é o `mdns` da Espressif.

    cd bridge/esp32/firmware
    . ~/esp/esp-idf/export.sh
    # sem baixar nada: o mdns já copiado para uma pasta local, ~/esp/hxpad-components/espressif__mdns
    export IDF_COMPONENT_MANAGER=0
    idf.py -D IDF_TARGET=esp32s3 -D EXTRA_COMPONENT_DIRS=$HOME/esp/hxpad-components build

Sem essas duas coisas, o `idf.py set-target esp32s3 && idf.py build` de sempre baixa o `mdns` do registro de componentes.

A imagem de diagnóstico (passo 1) é outra pasta de build, sem mexer na normal:

    idf.py -B build-diag -D IDF_TARGET=esp32s3 -D EXTRA_COMPONENT_DIRS=$HOME/esp/hxpad-components \
        -D SDKCONFIG=sdkconfig-diag -D "SDKCONFIG_DEFAULTS=sdkconfig.defaults;sdkconfig.diag" build

O alvo vai junto em `-D IDF_TARGET`; os ajustes da N8R2 (8 MB, PSRAM) estão em `sdkconfig.defaults.esp32s3`.

Para gravar, ligue a tomada **"UART"** da placa ao computador (a "USB" são os pinos do aparelho) e ache a porta com
`ls /dev/cu.usb*` (antes e depois de plugar, para saber qual é).

Atualizar é o mesmo comando pelo cabo; o código e o Wi-Fi gravados ficam. **Atualização pelo ar (OTA) não existe**, e quando
existir tem que ser assinada. Criptografia de flash e boot seguro também não estão ligados: quem tem a placa lê o código do NVS.

## Sem o ESP-IDF: o programa pronto

O workflow **Board firmware** (`.github/workflows/board-firmware.yml`) compila esta pasta no contêiner `espressif/idf:v5.5.5`,
confere com `tools/package.py` que as imagens não levam código nem chave e que nada é escrito sobre a NVS, e guarda o
`hxpad-bridge-board.zip` como artefato. Rodado à mão na `main` com **publish** marcado, publica o zip no pré-lançamento
`bridge-board`, que é o que a página https://hxpad.app.br/esp32/ aponta. No zip, `tools/flash.py` grava o programa e um
código novo só com Python (`esptool` e `esp-idf-nvs-partition-gen`, em `tools/requirements.txt`); `--update` troca o
programa e mantém o código e o Wi-Fi; `--dry-run` confere tudo sem placa. `python3 tools/package_test.py` testa os dois.
**Nem as imagens do workflow nem o `flash.py` foram gravados numa placa.**

## Passo 1: o HX Stomp aparece e responde?

1. Gravar o diagnóstico, com a porta achada acima:

       idf.py -B build-diag -p /dev/cu.usbserial-XXXX flash monitor

2. Ligar o HX Stomp (fonte dele) e o cabo USB dele à tomada ligada aos GPIO19/20, com 5 V no VBUS. Nada mais deve estar
   usando o aparelho. Ele não precisa de Wi-Fi nem de código.
3. Esperar a linha `RESULT`, repetida a cada 5 s (sair do monitor: Ctrl+]):

| Linha | Quer dizer | O que fazer |
|---|---|---|
| `enumerated=YES answered=YES` | A S3 serve: o aparelho se apresentou a 12 Mb/s e respondeu | Passo 2 |
| `enumerated=YES answered=NO` | Apareceu, mas não respondeu ao primeiro pacote | Guardar o log inteiro; tirar e pôr o cabo e repetir |
| `enumerated=NO (...)` | Não apareceu, ou apareceu sem a interface do editor (a frase diz) | Conferir VBUS, D−/D+ e GND antes de concluir; guardar o log |

O que ele manda ao aparelho é o começo de uma sessão (o SYN do canal do editor) e, logo depois, o fechamento dele. Não lê nem
grava preset.

## Passo 2: com o app

1. Gravar a imagem normal e o código (e a rede, se quiser):

       idf.py -p /dev/cu.usbserial-XXXX flash
       python tools/provision.py --ssid MINHA_REDE --password SENHA --flash /dev/cu.usbserial-XXXX

2. `idf.py -p ... monitor` mostra `pairing self-test ok`, o endereço e `listening on port 4246`.
3. No app: conectar pela rede, escolher a ponte, digitar o código.
4. Antes do app, se quiser, os testes que não escrevem no aparelho:
   `HXPAD_BOARD=endereço:4246 HXPAD_BOARD_CODE=CÓDIGO ./gradlew :core:test --tests '*BoardTest' --rerun`

## O que mudou no protocolo desde o esboço, e o que o firmware faz agora

O formato dos quadros e o pareamento são os mesmos (versão 1). O que mudou foi o que o app espera de quem serve o aparelho:

| No app (Kotlin) | No firmware |
|---|---|
| `ABOUT`, o primeiro quadro depois do `READY`, diz a versão. Sem ele o app acha que é uma ponte antiga e oferece atualizar | Manda `ESP32.1`, que não é comparado com as versões da ponte de computador, e sem `update` |
| Versão 3 (atualizar a ponte) e versão 2 (instalar firmware) no `HELLO` | Recusa as duas com a frase exata de onde o app lê a versão |
| Antes da prova do código, quadro de no máximo 1024 bytes | Igual |
| O app reconhece o motivo de "sem aparelho" pelas palavras (`no HX Stomp on USB`, `left the USB port`) | Usa essas palavras |
| "Ocupado" diz quem está conectado | Igual |
| `GONE` diz `the unit left the bridge's USB (...)` | Igual |
| Quem tem o cabo acorda um aparelho cuja USB parou (`Waker.kt`: escrita presa há 1 s → `GET_STATUS`) | Igual; se não voltar em 5 s, encerra, e desliga e religa a porta USB. Enquanto espera, continua mandando `PING` |
| Ao abrir o aparelho, o computador joga fora 500 ms de dados velhos | Igual, no começo de cada sessão |
| Tipo de quadro desconhecido é ignorado | Igual, mesmo maior que 4096 bytes (um `OUT` maior que isso encerra) |

## Memória e limites (lido no código e no build; não medido numa placa)

- Imagem: ≈ 1,0 MB dos 1,5 MB da partição (36% livre). RAM interna estática: 121 KB de 342 KB (o resto é pilha, Wi-Fi,
  filas e sessões).
- PSRAM de 2 MB: os buffers do TLS (16 KB de entrada, 4 KB de saída), o quadro de cada conexão e parte do Wi-Fi vão para
  ela. Se ela não responder, a placa liga assim mesmo.
- Maior mensagem: do aparelho para o app, 512 bytes; do app para o aparelho o firmware aceita 4096 (o app escreve no máximo o
  que o aparelho anuncia, 512). O protocolo permite 65535.
- Um app por vez; até 4 conexões ainda provando o código (12 KB de pilha cada, mais o TLS), com 10 s para provar. Quem fica
  2,5 s sem dar notícia é trocado por quem chega; 6 s de silêncio encerra.
- Fila de entrada da USB: 32 transferências (16 KB). Se a rede não der conta, a sessão é encerrada, não a placa.
- Aparelho tirado ou desligado: a sessão recebe `GONE`; o aparelho que volta é aberto em até 1 s. Wi-Fi caído: a sessão
  acaba pelo silêncio e a placa fica pronta para a próxima.
- No fim de cada sessão o log diz o heap livre e o menor já visto: é a medida a fazer no passo 2.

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

**Compilado (verdade):** as duas imagens para `esp32s3` com o ESP-IDF v5.5.5 (mbedTLS 3.6.6), sem avisos no código do
firmware. `esp32s31` passou em 23/12/2026 com o v6.1.1, antes das mudanças; `esp32p4` nunca.

**Testado no computador** (`IDF_PATH=~/esp/esp-idf firmware/host/run.sh`): o C do firmware (servidor, quadros, pareamento,
certificado, USB host e diagnóstico) com o mbedTLS e o código de sockets do ESP-IDF, FreeRTOS imitado por threads e um USB de
mentira que ecoa, sai da porta, trava uma escrita e enche a fila. Do outro lado, o `NetLink` do app: 12 testes.

**Não testado, precisa da placa:** ligar; a PSRAM; o host USB de verdade (inclusive desligar e religar a porta); o HX Stomp a
12 Mb/s; o Wi-Fi inteiro (rede de casa, rede própria, volta da rede, mDNS, página de configuração); o app num tablet; horas sem
cair; o heap.

**Riscos conhecidos:**

- A 12 Mb/s o pacote tem 64 bytes. A placa lê transferências de 512, que terminam num pacote curto: uma resposta de exatamente
  64, 128… bytes sem o pacote vazio no fim ficaria presa até vir mais alguma coisa. O log do diagnóstico mostra os tamanhos.
- A placa diz ao app que a transferência é de 512 (como o computador). Se o aparelho não gostar disso a 12 Mb/s, testar 64.
- Sem boot seguro, sem criptografia de flash, sem OTA. O código é também a senha da rede própria.
- O certificado é gerado a cada início, como na ponte de computador.

## Próximos passos

1. Fotos da placa (as duas faces) e de como o USB do aparelho vai ser ligado, para conferir a fiação e o VBUS.
2. Passo 1 (acima). Se for `YES`/`YES`, passo 2.
3. Medir: tempo de boot até aceitar conexão, heap livre, ida e volta no Wi-Fi, uma sessão de horas.
4. Se a S3 falhar: S31 com uma placa de high speed conferida no esquema.
5. Depois: caixa, LED melhor, OTA assinada, criptografia de flash.
