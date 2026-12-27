# A ponte: o HX Stomp pela rede

[English](BRIDGE.md) · **Português (Brasil)**

O HX Stomp não tem rádio. A ponte é um programa pequeno num computador que tem o aparelho na porta USB; o app, num celular
ou tablet na mesma rede, chega ao aparelho por ela, e tudo funciona como pelo cabo. Ela vem como programa para macOS,
Linux (x64 e arm64) e Windows, sem precisar de Java, com um ícone na barra e uma janela que mostra o código, e também roda
no terminal. É ainda um comando da ferramenta de desenvolvimento.

**O HXpad para computadores já traz a ponte.** Se você usa o [HXpad no próprio computador](../README.pt-BR.md#no-computador),
ligue o **Controle remoto** (menu ⋮): a mesma função, a mesma porta e o mesmo código de pareamento, sem precisar deste
programa. O HXpad precisa ficar aberto. O programa desta página continua para o computador que só atende o aparelho.

**Para que ela existe.** A ponte nasceu para o desenvolvimento do HXpad: com ela o app roda num tablet ou no emulador
enquanto o aparelho fica ligado no computador de quem programa. Nada impede o uso no dia a dia, e ela pode funcionar assim
(por exemplo um notebook ou um computador sobrando perto do pedalboard); só não é o caminho principal, que continua sendo o
cabo USB direto no celular ou tablet.

**O que vem depois.** O plano é uma pequena ponte sem fio, dedicada, sem computador: uma placa ESP32 ligada ao HX Stomp que
só leva a USB do aparelho pelo Wi-Fi, uma "antena burra", com o mesmo pareamento e o mesmo app. Ainda não existe: o plano e
um primeiro esboço de firmware estão em [bridge/esp32/PROJETO.md](../bridge/esp32/PROJETO.md).

O que não vem pela rede: os medidores de nível, que o app lê do áudio USB do aparelho (um firmware customizado que
informa os níveis continua mostrando).

## O que já foi testado

Vale saber antes de instalar: os pacotes são novos.

| | Montado | Rodado |
|---|---|---|
| macOS, Apple silicon | sim | sim: o programa empacotado, na barra de menus, com um HX Stomp de verdade (24/12/2026); um tablet Android pareou lendo o QR code com a câmera e depois editou pelo Wi-Fi. A ponte no terminal também com um aparelho de verdade (23/12/2026) |
| macOS, Intel | pelo workflow | não rodado |
| Linux x64 e arm64 | pelo workflow | só aberto nas máquinas de teste do GitHub; nenhuma pessoa usou |
| Windows x64 | pelo workflow | só aberto nas máquinas de teste do GitHub; nenhuma pessoa usou |

O ícone na barra ainda não foi visto no Linux nem no Windows. Em todos os sistemas fora o Apple silicon, a parte da USB em
si (abrir o HX Stomp pela libusb) ainda precisa ser testada com um aparelho.

## Instalando

### macOS e Linux, um comando

    curl -fsSL https://hxpad.app.br/bridge.sh | sh

Ele escolhe o pacote do seu sistema e processador, baixa do [release da
ponte](https://github.com/julianoAffonso/hxpad/releases/tag/bridge), confere o SHA-256 com as somas publicadas e instala na
sua pasta, sem `sudo`: no Mac em `~/Applications/HXpad Bridge.app`, no Linux em `~/.local/share/hxpad-bridge`, e nos dois o
comando `~/.local/bin/hxpad-bridge`. No fim ele diz como abrir e, no Linux, o que só um administrador pode fazer (libusb,
regra do udev, `avahi-utils`), sem fazer por você. Rode de novo para atualizar, ou use o [Atualizar](#atualizando) da própria ponte: a cópia nova só toma o lugar da antiga depois
de inteira e funcionando, e uma atualização interrompida deixa a antiga. Uma ponte que estava aberta continua na versão
antiga: feche e abra de novo. Para remover:

    curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall

O código de pareamento fica em `~/.config/hxpad`, então uma nova instalação mantém os aparelhos pareados. O script é o
[bridge.sh](bridge.sh): pode ler antes de rodar.

### Atualizando

Quando sai uma versão nova da ponte, a janela e o menu do ícone oferecem **Atualizar**, o programa de terminal diz isso numa
linha, e o app avisa ao conectar numa ponte antiga. Uma cópia instalada pelo comando acima troca a si mesma, pela janela dela ou
pelo app, que pode pedir porque tem o código de pareamento, e só consegue pôr a versão publicada: ela roda o mesmo script, que vai dentro do programa e confere o SHA-256, e abre de novo. Se o download falhar ou não conferir, nada é trocado.
No
Windows a pasta descompactada é trocada do mesmo jeito: a versão nova é conferida, entra quando a antiga fecha e, se der errado,
a antiga volta (não testado num PC com Windows). Qualquer outra cópia (o `.deb`, um zip aberto em outro lugar no Mac ou Linux,
uma pasta do Windows com outros arquivos) abre a página de ajuda, e você troca à mão. A atualização
nunca começa durante a instalação de um firmware, e nenhuma instalação começa durante a atualização.

O aviso só vem quando a própria ponte mudou desde a última versão anunciada, e não a cada versão do app: do que ela é feita está
em [bridge/sources.txt](../bridge/sources.txt). Para saber, a ponte lê um arquivo pequeno do GitHub ao abrir e uma vez por dia, e
não envia nada. `--no-update-check` desliga isso. As pontes até a 0.1.343 não têm nada disso: atualize-as uma vez com o comando
acima.

Se um app e uma ponte ficarem distantes demais para trabalhar juntos, o app diz ao conectar qual dos dois é o antigo e oferece a
atualização dele. Esse pedido não depende do resto do protocolo, então passa mesmo assim.

### macOS, à mão

1. Descompacte `hxpad-bridge-mac-arm64.zip` (Apple silicon) ou `-mac-x64.zip` (Intel) e, se quiser, leve o
   `HXpad Bridge.app` para Aplicativos.
2. Abra. Na primeira vez o macOS bloqueia, porque ele não é assinado. Feche o aviso, vá em Ajustes do Sistema → Privacidade
   e Segurança, role até Segurança e clique em **Abrir Mesmo Assim**. No macOS 14 ou mais antigo, botão direito → Abrir
   também funciona. Se continuar bloqueado, uma vez, no Terminal:
   `xattr -dr com.apple.quarantine "<caminho do HXpad Bridge.app>"`.
3. Feche o HX Edit e o Line 6 Updater (só um programa por vez fala com o aparelho) e ligue o HX Stomp no Mac.

A ponte fica na barra de menus, sem ícone no Dock. A libusb já vem dentro do pacote
(`HXpad Bridge.app/Contents/app/libusb-1.0.dylib`). Se o macOS perguntar se o programa pode aceitar conexões ou procurar
aparelhos na rede local, permita. O áudio USB do aparelho continua funcionando no Mac enquanto a ponte roda.

### Linux (x64 e arm64), à mão

Com o `.deb` (Debian, Ubuntu, Raspberry Pi OS):

    sudo apt install ./hxpad-bridge-linux-x64.deb      # ou -linux-arm64.deb

Depois abra **HXpad Bridge** no menu de aplicativos, ou rode `hxpad-bridge`. O pacote depende de `libusb-1.0-0` e de
`avahi-utils` (é por ele que o app acha a ponte sozinho), instala uma regra do udev
(`/etc/udev/rules.d/60-hxpad-bridge.rules`, para o fabricante `0e41`) para não precisar de root, e coloca `hxpad-bridge` no
caminho. Depois de instalar, tire o aparelho da USB e ligue de novo. Quem está sentado no computador abre o aparelho
direto; outro usuário precisa estar no grupo `plugdev`.

Com o `.tar.gz` (qualquer distribuição com glibc): descompacte, `sudo apt install libusb-1.0-0` (ou o pacote de mesmo nome
do seu sistema), copie `60-hxpad-bridge.rules` para `/etc/udev/rules.d/`, rode
`sudo udevadm control --reload && sudo udevadm trigger`, tire o aparelho e ligue de novo, e rode
`hxpad-bridge/bin/hxpad-bridge`.

Se aparecer "O acesso ao HX Stomp foi negado", é a regra do udev ou o grupo. `hxpad-bridge --check-libusb` diz se a libusb
foi achada.

### Windows (x64)

1. Descompacte `hxpad-bridge-windows-x64.zip` e abra `hxpad-bridge\hxpad-bridge.exe`. O Windows pode avisar de editor
   desconhecido: o programa não é assinado. Se o firewall perguntar, permita redes privadas.
2. Feche o HX Edit e o Line 6 Updater e ligue o HX Stomp.

No terminal, use o `hxpad-bridge-cli.exe`, ao lado (o outro não tem console).

A libusb (`libusb-1.0.dll`) já vem no pacote. **Não foi testado num PC com Windows e um aparelho**, então nada disto é
promessa.

**O driver.** O HX Stomp é um dispositivo composto (o Windows lista as interfaces como `USB\VID_0E41&PID_4246&MI_xx`), e cada
uma tem o seu driver. A ponte usa a interface de controle, `MI_00`, que a libusb abre pelo WinUSB da Microsoft.

- **Com o driver da Line 6 instalado** (vem com o HX Edit) não deve haver nada a mudar: os arquivos INF dele, lidos e não
  testados, ligam o WinUSB à `MI_00`. Feche o HX Edit antes: o WinUSB deixa um programa por vez.
- **Sem ele, Preparar o Windows.** O menu do ícone oferece, ou rode `hxpad-bridge-cli.exe --prepare-windows`. Ele dá a essa
  única interface o driver WinUSB que o Windows já tem (`winusb.inf`): o que o Gerenciador de Dispositivos faz à mão em
  [Dispositivos de barramento serial universal > Dispositivo WinUsb](https://learn.microsoft.com/en-us/windows-hardware/drivers/usbcon/winusb-installation). Só age quando
  a `MI_00` não tem driver nenhum, pede um administrador uma vez, não adiciona arquivo de driver nem certificado, e não mexe
  em áudio nem MIDI.
- **Para desfazer:** `hxpad-bridge-cli.exe --undo-windows`, com o aparelho ligado. Remove só o que o HXpad ligou. Uma nota do
  que foi feito fica em `%APPDATA%\hxpad\windows-driver-note.txt`.
- **Instalar o driver da Line 6 depois** deve substituir, porque o Windows
  [põe o pacote feito para o aparelho exato](https://learn.microsoft.com/en-us/windows-hardware/drivers/install/how-windows-ranks-driver-packages) acima deste. Se ele
  faz isso numa interface que já tem driver, não se sabe: se o HX Edit não enxergar o aparelho, rode `--undo-windows` e ligue
  o cabo de novo.
- O Windows não tem como escolher o WinUSB sozinho para este aparelho: ele não tem descritores Microsoft OS.
- **Áudio e MIDI** são de classe padrão. O Windows 10 1703 ou mais novo tem um
  [driver USB Audio 2.0](https://learn.microsoft.com/en-us/windows-hardware/drivers/audio/usb-2-0-audio-drivers) próprio; não testado com o HX Stomp.

**Não use o Zadig, nem troque driver de outra forma, onde o driver da Line 6 está instalado:** isso pode quebrar o que já
funciona.

**Quando não funciona:** rode `hxpad-bridge-cli.exe --windows-check` e cole o que sair numa issue. Ele só lê: a versão do
Windows, se o aparelho aparece, que driver está em cada interface e se a libusb o abre. Não traz número de série, nome de
usuário nem do computador.

### A partir de uma cópia do repositório (quem desenvolve)

1. Java 21 (`brew install openjdk@21` no Mac) e, no Mac, `brew install libusb`.
2. `./gradlew :desk:installDist` e depois `desk/build/install/desk/bin/desk bridge` (sempre no terminal); ou só a ponte,
   `./gradlew :bridge:installDist` e `bridge/build/install/bridge/bin/bridge`, que tem o ícone e a janela.

A libusb é procurada onde o sistema a guarda (a do Homebrew, a da distribuição); outro arquivo pode ser indicado com
`-Dhxpad.libusb=ARQUIVO` ou com a variável de ambiente `HXPAD_LIBUSB`.

### Experimentando sem aparelho

`hxpad-bridge --fake` atende um aparelho simulado (o mesmo que os testes do projeto usam): dá para parear o app e passear
por ele sem nenhum HX Stomp, e nada na USB é tocado. `--no-usb` não atende nada, para ver a mensagem de "sem aparelho" do app.

## O programa

Ele fala inglês ou português do Brasil, conforme o idioma do sistema, e fica claro ou escuro como o sistema.

O ícone na barra (barra de menus no Mac, perto do relógio no Windows e no Linux) mostra o estado: bloco vazio é pronta,
bloco cheio é um aparelho conectado, bloco riscado é sem HX Stomp, e ponto de exclamação é um problema. O menu tem o
estado, quem está conectado e **Desconectar**, **Mostrar código**, **Abrir junto com o computador**, **Novo código…** e
**Sair**. Enquanto um firmware é instalado a ponte não fecha, seja qual for o jeito de pedir (no Mac, também Cmd-Q e
encerrar a sessão): ela avisa e continua.

A janela mostra o QR code, o código de pareamento com **Copiar**, o endereço, o estado do HX Stomp, quem está conectado e o
que está errado quando algo está: sem HX Stomp, outro programa está com ele (HX Edit), a porta está em uso, sem rede local,
sem libusb. Ela abre junto com o programa, e **Mostrar código** a traz de volta. Quando a ponte abre junto com o computador,
só o ícone aparece. Fechar a janela deixa a ponte funcionando. O Windows guarda o ícone novo atrás da setinha **^**, perto do
relógio: arraste para fora para deixar sempre à vista. Num sistema sem lugar para ícones na barra (o GNOME, muitas vezes) ela é uma janela
comum: deixe aberta (pode minimizar); ao fechar, ela pergunta antes de parar a ponte.

Que outro programa está com o HX Stomp só se descobre quando o app conecta, pois só aí o aparelho é aberto.

**Abrir junto com o computador** usa um LaunchAgent no Mac (`~/Library/LaunchAgents/br.app.hxpad.bridge.plist`), uma entrada
em `~/.config/autostart` no Linux e a chave `Run` do usuário no registro do Windows. Se você mudar o programa de lugar, a opção aparece desligada: ligue de
novo a partir do lugar novo.

Sem tela (um servidor, SSH num Mac, um Raspberry Pi sem área de trabalho) ela roda no terminal sozinha; `--terminal` pede
isso.

## No app

Na versão de computador o mesmo botão conecta a uma ponte de outro computador; ela não lê QR code, então o código é digitado.

Com nada na porta USB do próprio celular ou tablet, a primeira tela tem **Conectar pela rede**. Uma ponte na mesma rede
aparece ali sozinha: toque nela e digite o código de pareamento, uma vez. Ou digite o endereço que a ponte mostra. Ou toque
em **Ler QR code** e aponte a câmera para a tela do computador (tocar numa ponte da lista também abre a câmera;
**Cancelar** volta para digitar). Dali em diante a ponte fica na lista, a um toque;
**Esquecer** tira a ponte e o código do aparelho. **Sobre → Desconectar** deixa a ponte livre para outro aparelho (um de
cada vez).

O Android 17 pergunta se o HXpad pode acessar dispositivos da rede local: para isso ele precisa de um sim.

## O que a ponte conta no terminal

Depois do endereço e do código, uma linha a cada mudança: `unit: HX Stomp is on USB` / `unit: no HX Stomp on USB (off or
unplugged?)` (ela só olha a lista de dispositivos USB; o aparelho é aberto quando o app conecta, então o HX Edit pode ficar
com ele nesse meio-tempo), `connected: <aparelho>` e `disconnected: <aparelho> ... after N s`, e o que deu errado, em
palavras: "interface 0 is taken: quit HX Edit and Line 6 Updater", "USB access refused" (com o que fazer naquele sistema),
"no libusb". Ctrl-C (ou fechar a janela) para a ponte: o app conectado é despachado e o aparelho é solto.

(As mensagens da ponte saem em inglês.)

## Um celular Android antigo como ponte

Um estudo, não um recurso: [BRIDGE-ANDROID.md](BRIDGE-ANDROID.md) (em inglês). O app já tem quase todas as peças.

## Num Raspberry Pi

O pacote Linux arm64 (um Raspberry Pi com sistema de 64 bits, como um Pi 4 ou Pi 5) deve rodar como qualquer Linux; não foi
testado em um. Não há arquivo de serviço nem ajuste de memória para ele: o plano para um aparelho deixado no pedalboard é o
do ESP32 (acima), não um Pi.

## Instalar um firmware por ela

No app, Sobre → Instalar firmware também funciona pela ponte. O app manda o arquivo inteiro; o computador da ponte confere e
grava pelo próprio cabo. Por isso, se o Wi-Fi cair, o firmware não fica pela metade: a gravação continua e o app volta a
acompanhar. Enquanto grava, a ponte não aceita outro aparelho, e o Ctrl-C espera terminar.

- Faça um backup antes e ligue o HX Stomp na fonte dele.
- Não desligue o aparelho nem o computador, e não deixe o computador dormir (no Mac e no Windows a ponte cuida disso; no
  Linux, cuide você). No Windows, também não desligue nem faça logoff: a ponte não consegue segurar isso.
- Se parar no meio: desligue o aparelho, ligue segurando PAGE > e instale de novo.
- O bootloader nunca é enviado. Uma ponte iniciada com `--no-install` recusa qualquer instalação.
- **Conferir** faz o mesmo caminho e não grava nada: depois, desligue e ligue o aparelho.
- Uma ponte em ESP32 não fará isso: ela não tem onde guardar o arquivo, e a gravação dependeria do Wi-Fi.

## Opções

    hxpad-bridge [--terminal] [--port N] [--bind ENDEREÇO] [--name NOME] [--new-code] [--no-announce] [--hide-code] [--no-install] [--no-update-check] [--config PASTA] [--fake | --no-usb]
    hxpad-bridge code [--config PASTA]
    hxpad-bridge --check-libusb | --version
    hxpad-bridge --windows-check | --prepare-windows | --undo-windows

(O `desk bridge` aceita as mesmas.)

- `--terminal`: sem ícone e sem janela, só o terminal (é o que acontece de qualquer jeito sem tela).
- `--port N`: outra porta que não a 4246.
- `--bind ENDEREÇO`: o endereço em que escutar. Por padrão a ponte acha o endereço do computador na rede privada (10.x,
  172.16-31.x, 192.168.x) e escuta só ali: nunca num endereço público, no de uma VPN ou em todos.
- `--name NOME`: o nome que o app mostra para esta ponte (o nome do computador, por padrão).
- `--new-code`: joga o código de pareamento fora e faz outro. Todo aparelho pareado antes precisa receber o novo.
- `--no-announce`: não anuncia a ponte na rede; o app então precisa do endereço digitado. (O anúncio usa o `dns-sd` no Mac e
  o `avahi-publish-service` no Linux; no Windows a própria ponte se anuncia, o que não foi testado.)
- `--hide-code`: não mostra o código nem o QR code até você pedir (para uma ponte cuja tela outras pessoas veem): **Mostrar
  código** no programa, `hxpad-bridge code` no terminal.
- `--config PASTA`: onde o código de pareamento fica guardado (`~/.config/hxpad` no Mac e no Linux, `%APPDATA%\hxpad` no
  Windows).
- `--no-install`: nenhum firmware pode ser instalado por esta ponte.
- `--no-update-check`: ela não pergunta ao GitHub se há versão mais nova, e não se atualiza quando o app pede.
- `--fake`, `--no-usb`: veja acima. `--check-libusb`: diz qual arquivo da libusb foi carregado e a versão, sem tocar na USB.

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
- Um QR code ou link de outra pessoa pareia o app com a ponte *dela*, não com a sua: o app pergunta antes de seguir um
  e avisa quando isso encerraria a conexão que existe.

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
- **Acesso ao HX Stomp negado**: no Linux, falta a regra do udev ou você não está no grupo `plugdev` (tire o aparelho da
  tomada USB e ligue de novo depois de instalar a regra); no Mac, outro programa está com o aparelho; no Windows, veja [as
  notas sobre o driver](#windows-x64).
- **Falta a libusb**: `hxpad-bridge --check-libusb` mostra onde ela procurou. No Linux: `sudo apt install libusb-1.0-0`.
- **O app não acha a ponte sozinho** (mas digitando o endereço funciona): o anúncio precisa do `dns-sd` (Mac) ou do
  `avahi-publish-service` (Linux, pacote `avahi-utils`); no Windows o firewall precisa liberar a ponte em redes
  privadas. Ou o Wi-Fi bloqueia multicast.
- **A ponte mostra outro endereço que o de ontem**: o roteador deu outro ao computador. O programa na barra recomeça no
  novo sozinho quando o antigo some e não há ninguém conectado; o do terminal precisa ser reiniciado. Fixar o endereço no
  roteador evita isso.
- **Sem ícone na barra no Linux**: o sistema não tem lugar para ele; a janela é o programa, então.
