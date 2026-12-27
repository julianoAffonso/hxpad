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
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    private val model: HxViewModel by viewModels()
    private val pickBackup = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/zip")) { uri -> if (uri != null) model.backup(uri) }
    private val saveHxp = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")) { uri -> model.exportTo(uri) }
    private val openHxp = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri -> model.importPreset(uri) }
    private val pickFile = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenMultipleDocuments()) { uris -> model.importPicked(uris) }
    private val askMicrophone = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { if (it) model.meter.start() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a screen made again after a change of language (the device's, or this app's alone): the unit's texts in the language its own texts are in
        model.labels.use(resources.configuration)
        // an editor sits beside the unit while its owner plays: the screen stays on
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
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
                Surface(Modifier.fillMaxSize()) { App(model, onBackup = { pickBackup.launch("hx-stomp-" + java.time.LocalDate.now() + ".zip") }, onPickFile = { pickFile.launch(arrayOf("*/*")) },
                    onTone = { kind -> runCatching { startActivity(Intent(Intent.ACTION_VIEW, model.tone3000.selectUri(if (kind == "nam") "nam" else "ir"))
                        // a tab over the app, in the browsers that have them (Custom Tabs): the tone picked closes it
                        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })) } },
                    onMeters = { if (model.meter.allowed) model.meter.start() else askMicrophone.launch(android.Manifest.permission.RECORD_AUDIO) }) }
            }
        }
    }

    override fun onStart() { super.onStart(); model.cameToFront() }
    override fun onStop() { if (!isChangingConfigurations) model.leftFront(); super.onStop() }

    // the model outlives a screen made again: it must not keep the old one, nor open a file picker through it
    override fun onDestroy() { model.askSave = {}; model.askOpen = {}; super.onDestroy() }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        val data = intent.data
        if (data?.scheme == "hxpad" && data.host == "tone3000") model.toneCallback(data)       // back from TONE3000's page
        else if (data?.scheme == "hxpad" && data.host == "bridge") model.bridgeOffer.value = Bridges.fromLink(data)       // a bridge's QR code
        else model.connect()          // opened by plugging the unit in
    }
}
