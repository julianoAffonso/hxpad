package br.app.hxpad.bridge.gui

import br.app.hxpad.bridge.Os
import br.app.hxpad.bridge.UnitProblem
import java.util.Locale

/**
 * Every word the graphical program says, in English and in Brazilian Portuguese side by side, chosen by the system's language.
 * The names of the app's buttons are the app's own.
 */
class Texts(val portuguese: Boolean, /** said by HXpad itself on a computer, whose remote control this is, and not by the Bridge */ remote: Boolean = false, /** HXpad on a phone or tablet, with the unit on its USB */ private val phone: Boolean = false) {
    private fun t(en: String, pt: String) = if (portuguese) pt else en
    private val itself = if (remote) "HXpad" else t("the bridge", "a ponte")
    private val again = if (remote) t("It tries again by itself.", "Ele tenta de novo sozinho.") else t("The bridge tries again by itself.", "A ponte tenta de novo sozinha.")

    val title = "HXpad Bridge"
    val starting = t("Starting", "Abrindo")
    val ready = t("Ready", if (remote) "Pronto" else "Pronta")
    val readySimulated = t("Ready, with a simulated HX Stomp", if (remote) "Pronto, com um HX Stomp simulado" else "Pronta, com um HX Stomp simulado")
    val readyHelp = t("In the app, tap Connect over the network, then Scan QR code.", "No app, toque em Conectar pela rede e depois em Ler QR code.")
    fun connected(who: String) = t("Connected: $who", "Conectado: $who")
    val connectedHelp = t("The app is using the HX Stomp.", "O app está usando o HX Stomp.")
    val installing = t("Installing firmware", "Instalando firmware")
    val installingHelp = if (phone) t("Do not turn off the HX Stomp or this device.", "Não desligue o HX Stomp nem este celular ou tablet.") else t("Do not turn off the HX Stomp or this computer.", "Não desligue o HX Stomp nem este computador.")
    val noUnit = t("No HX Stomp on USB", "Nenhum HX Stomp na USB")
    val noUnitHelp = if (phone) t("Connect the HX Stomp to this device with a USB cable or adapter, and turn it on.", "Ligue o HX Stomp neste celular ou tablet com um cabo ou adaptador USB e ligue o pedal.") else t("Plug the HX Stomp into this computer and turn it on.", "Ligue o cabo USB do HX Stomp neste computador e ligue o aparelho.")
    val waiting = t("Waiting for the HX Stomp", "Aguardando o HX Stomp")
    val waitingHelp = t("$noUnitHelp Remote control starts again by itself.", "$noUnitHelp O controle remoto volta sozinho.")
    val noUsbFlag = t("No HX Stomp (started with --no-usb)", "Sem HX Stomp (aberta com --no-usb)")
    val noUsbFlagHelp = t("The USB port is not used.", "A porta USB não é usada.")
    val unknown = t("Cannot see the USB ports", "Não dá para ver as portas USB")
    val unknownHelp = t("Unplug the HX Stomp and plug it in again.", "Desligue o cabo do HX Stomp e ligue de novo.")

    fun problem(p: UnitProblem): String = when (p) {
        UnitProblem.BUSY -> t("Another program has the HX Stomp", "Outro programa está com o HX Stomp")
        UnitProblem.ACCESS -> t("Access to the HX Stomp was refused", "O acesso ao HX Stomp foi negado")
        UnitProblem.DRIVER -> t("The HX Stomp has no driver $itself can use", "O HX Stomp está sem um driver que $itself use")
        UnitProblem.ABSENT -> noUnit
        UnitProblem.NO_LIBUSB -> t("libusb is missing", "Falta a libusb")
        UnitProblem.OTHER -> t("The HX Stomp did not open", "O HX Stomp não abriu")
    }

    fun problemHelp(p: UnitProblem, os: Os, detail: String): String = when (p) {
        UnitProblem.BUSY -> if (phone) t("Close any other app that uses the HX Stomp, then connect again.", "Feche outro app que use o HX Stomp e conecte de novo.") else t("Quit HX Edit and Line 6 Updater, then connect again from the app.", "Feche o HX Edit e o Line 6 Updater e conecte de novo pelo app.")
        UnitProblem.ACCESS -> if (phone) t("Unlock this device and allow the USB access Android asks for. Then connect again.", "Desbloqueie este celular ou tablet e permita o acesso USB que o Android pede. Depois conecte de novo.") else when (os) {
            Os.LINUX -> t("Install the udev rule (see the guide), then unplug the HX Stomp and plug it in again.", "Instale a regra udev (veja o guia), depois desligue o cabo do HX Stomp e ligue de novo.")
            Os.MAC -> t("Quit HX Edit and any program that uses the HX Stomp, then connect again.", "Feche o HX Edit e qualquer programa que use o HX Stomp e conecte de novo.")
            Os.WINDOWS -> t("Quit HX Edit and Line 6 Updater. If it goes on, see the driver notes in the guide.", "Feche o HX Edit e o Line 6 Updater. Se continuar, veja no guia a parte do driver.")
        }
        UnitProblem.DRIVER -> if (os != Os.WINDOWS) t("See the notes in the guide.", "Veja as notas no guia.") else
            t("Open the icon's menu and choose Prepare Windows.", "Abra o menu do ícone e escolha Preparar o Windows.")
        UnitProblem.ABSENT -> noUnitHelp
        UnitProblem.NO_LIBUSB -> when (os) {
            Os.MAC -> t("In Terminal, run: brew install libusb", "No Terminal, rode: brew install libusb")
            Os.LINUX -> t("In a terminal, run: sudo apt install libusb-1.0-0", "Num terminal, rode: sudo apt install libusb-1.0-0")
            Os.WINDOWS -> t("Install $itself again.", "Instale $itself de novo.")
        }
        UnitProblem.OTHER -> detail
    }

    fun portBusy(port: Int) = t("Port $port is in use", "A porta $port está em uso")
    val portBusyHelp = if (phone) t("Another app on this device uses it. Close that app; HXpad tries again by itself.", "Outro app deste celular ou tablet usa a porta. Feche-o; o HXpad tenta de novo sozinho.") else if (remote) t("HXpad Bridge may be open on this computer. Quit it; it is not needed with HXpad.", "O HXpad Bridge pode estar aberto neste computador. Feche-o: com o HXpad ele não é preciso.")
        else t("Another bridge may be open. Close it; this one tries again by itself.", "Pode haver outra ponte aberta. Feche-a; esta tenta de novo sozinha.")
    val noNetwork = t("No private network", "Sem rede local")
    val noNetworkHelp = if (phone) t("Join your Wi-Fi, or turn on this device's hotspot. $again", "Entre no seu Wi-Fi, ou ligue o roteador Wi-Fi deste celular ou tablet. $again") else t("Join your Wi-Fi or plug in the network cable. $again", "Entre no seu Wi-Fi ou ligue o cabo de rede. $again")
    fun noAddress(a: String) = t("This computer does not have the address $a", "Este computador não tem o endereço $a")
    val noAddressHelp = t("Check the address given with --bind.", "Confira o endereço passado em --bind.")
    val failed = if (remote) t("The remote control could not start", "O controle remoto não abriu") else t("The bridge could not start", "A ponte não abriu")

    val disconnect = t("Disconnect", "Desconectar")
    val code = t("Pairing code", "Código de pareamento")
    val copy = t("Copy", "Copiar")
    val copied = t("Copied", "Copiado")
    val address = t("Address", "Endereço")
    val camera = t("Point the tablet's camera here, on the same Wi-Fi.", "Aponte a câmera do tablet para cá, no mesmo Wi-Fi.")
    val keep = t("Whoever has the code can change everything on the HX Stomp.", "Quem tem o código muda tudo no HX Stomp.")
    val hidden = t("The code is hidden.", "O código está escondido.")
    val showCode = t("Show code", "Mostrar código")
    val startWithComputer = t("Start with the computer", "Abrir junto com o computador")
    val startFailed = t("Could not change what starts with the computer.", "Não deu para mudar o que abre junto com o computador.")
    val moveFirst = t("Move HXpad Bridge to Applications and open it from there first.", "Primeiro leve o HXpad Bridge para Aplicativos e abra de lá.")
    val newCode = t("New code…", "Novo código…")
    val newCodeTitle = t("New pairing code", "Novo código de pareamento")
    val newCodeQuestion = t("Every paired phone and tablet will need the new code. Make a new one?", "Todos os celulares e tablets pareados vão precisar do código novo. Criar outro?")
    val newCodeYes = t("New code", "Criar código")
    val cancel = t("Cancel", "Cancelar")
    val quit = t("Quit", "Sair")
    val closeKeeps = t("Closing this window leaves the bridge running, in the bar.", "Fechar esta janela deixa a ponte funcionando, na barra.")
    /** Windows puts a new program's icon behind the arrow by the clock */
    val closeKeepsWindows = t("Closing this window leaves the bridge running. Its icon is by the clock, behind the ^ arrow: drag it out to keep it in sight.",
        "Fechar esta janela deixa a ponte funcionando. O ícone fica perto do relógio, na setinha ^: arraste para fora para deixar à vista.")
    val closeStops = t("Keep this window open while you use the app.", "Deixe esta janela aberta enquanto usar o app.")
    val quitQuestion = t("Stop the bridge? The app loses the HX Stomp.", "Parar a ponte? O app perde o HX Stomp.")
    val stop = t("Stop the bridge", "Parar a ponte")
    val wait = t("A firmware is being installed. Wait for it to finish.", "Um firmware está sendo instalado. Espere terminar.")
    val open = t("Open", "Abrir")
    fun newVersion(v: String) = t("New version $v", "Nova versão $v")
    val update = t("Update", "Atualizar")
    fun updateTo(v: String) = t("Update to $v…", "Atualizar para $v…")
    val updating = t("Updating the bridge", "Atualizando a ponte")
    val updatingHelp = t("It opens again by itself in a moment.", "Ela abre de novo sozinha em instantes.")
    fun updateQuestion(v: String) = t("Update the bridge to version $v? The app loses the HX Stomp for a moment, while the bridge opens again. The pairing code stays the same.",
        "Atualizar a ponte para a versão $v? O app perde o HX Stomp por um momento, enquanto a ponte abre de novo. O código de pareamento continua o mesmo.")
    val updateFailed = t("The bridge was not updated: the new version could not be downloaded or installed. This version goes on working. Check the internet and try again.",
        "A ponte não foi atualizada: não deu para baixar ou instalar a versão nova. Esta versão continua funcionando. Confira a internet e tente de novo.")
    /** the last version of this program says what goes on in its place: in the window and in the menu, never in a window of its own */
    val ended = t("The Bridge became Remote control in HXpad for computers. This one keeps working, with the same pairing.",
        "O Bridge virou o Controle remoto do HXpad para computadores. Este continua funcionando, com o mesmo pareamento.")
    val endedOpen = t("See it", "Conhecer")
    val endedMenu = t("The Bridge became Remote control in HXpad…", "O Bridge virou o Controle remoto do HXpad…")

    companion object {
        fun system(locale: Locale = Locale.getDefault()) = Texts(locale.language == "pt")
    }
}
