package br.app.hxpad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    private val model: HxViewModel by viewModels()
    private val pickBackup = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) model.backup(uri) }
    private val saveHxp = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> model.exportTo(uri) }
    private val openHxp = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> model.importPreset(uri) }
    private val pickFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris -> model.importPicked(uris) }
    /** the remote control, once the user has opened it or while it is on (PhoneRemote.kt) */
    private val remote = androidx.compose.runtime.mutableStateOf<PhoneRemote?>(null)
    private fun remote() = remote.value ?: PhoneRemote.of(application).also { it.attach(model); remote.value = it }
    /** Claude by the relay, once the user has opened it or while it is on (PhoneClaude.kt) */
    private val claude = androidx.compose.runtime.mutableStateOf<PhoneClaude?>(null)
    private fun claude() = PhoneClaude.of(application, model).also { claude.value = it }
    private val askMicrophone = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { if (it) model.meter.start() }
    /** the first opening's question: what it opens is asked for where it is used */
    private val firstMicrophone = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a screen made again after a change of language (the device's, or this app's alone): the unit's texts in the language its own texts are in
        model.labels.use(resources.configuration)
        // before anything here may open the unit
        if (PhoneRemote.wanted(this)) remote()
        if (PhoneClaude.wanted(this)) claude()
        // no orientation is asked for: a phone and a tablet are held either way, and the screens lay themselves out by the window
        ErrorWindow.start(application)
        kotlin.concurrent.thread(name = "error-report") { ErrorReports.flush() }      // what an earlier crash left waiting
        model.askSave = { name -> saveHxp.launch(name) }
        model.askOpen = { openHxp.launch(arrayOf("*/*")) }
        if (savedInstanceState == null) intent?.data?.let { data ->
            if (data.scheme == "hxpad" && data.host == "tone3000") model.toneCallback(data)      // back from TONE3000's page after Android ended the app
            else Bridges.fromLink(data)?.let { model.bridgeOffer.value = it }      // opened by a bridge's QR code
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                val remote = remote.value
                var remoteOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                var claudeOpen by androidx.compose.runtime.saveable.rememberSaveable { androidx.compose.runtime.mutableStateOf(false) }
                val away = remote != null && remote.control.away.collectAsState().value
                // an editor sits beside the unit while its owner plays: the screen stays on; not while the unit is edited from another device
                androidx.compose.runtime.LaunchedEffect(away) {
                    val on = android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    if (away) window.clearFlags(on) else window.addFlags(on)
                }
                Surface(Modifier.fillMaxSize()) {
                    if (remote != null && away) Away(remote.control, phoneWords(this))
                    else App(model, onBackup = { pickBackup.launch("hx-stomp-" + java.time.LocalDate.now() + ".zip") }, onPickFile = { pickFile.launch(arrayOf("*/*")) },
                    onTone = { kind -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, model.tone3000.selectUri(if (kind == "nam") "nam" else "ir"))
                        // a tab over the app, in the browsers that have them (Custom Tabs): the tone picked closes it
                        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })) } },
                    onMeters = { if (model.meter.allowed) model.meter.start() else askMicrophone.launch(android.Manifest.permission.RECORD_AUDIO) },
                    onAssistant = { claude(); claudeOpen = true },
                    onRemote = { remote(); remoteOpen = true }, serving = remote != null && remote.control.view.collectAsState().value.serving != null)
                    if (!away) FirstMicrophone { firstMicrophone.launch(android.Manifest.permission.RECORD_AUDIO) }
                    if (remoteOpen) PhoneRemoteDialog(remember { remote() }) { remoteOpen = false }
                    claude.value?.let { c -> if (claudeOpen) ClaudeDialog(c) { claudeOpen = false }; ClaudeAsks(c) }
                    MeasureDialog(model.measure); OwnPlayingDialog(model.recorder)
                    // opened before and made again with the screen: there is one to show
                    androidx.compose.runtime.LaunchedEffect(claudeOpen) { if (claudeOpen && claude.value == null) claude() }
                }
            }
        }
    }

    override fun onStart() { super.onStart(); model.cameToFront(); remote.value?.keepUp(); claude.value?.keepUp() }
    override fun onStop() { if (!isChangingConfigurations) model.leftFront(); super.onStop() }

    // the model outlives a screen made again: it must not keep the old one, nor open a file picker through it
    override fun onDestroy() { model.askSave = {}; model.askOpen = {}; if (!isChangingConfigurations) { remote.value?.detach(model); PhoneClaude.forget(model) }; super.onDestroy() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val data = intent.data
        if (data?.scheme == "hxpad" && data.host == "tone3000") model.toneCallback(data)       // back from TONE3000's page
        else if (data?.scheme == "hxpad" && data.host == "bridge") model.bridgeOffer.value = Bridges.fromLink(data)       // a bridge's QR code
        else model.connect()          // opened by plugging the unit in
    }
}
