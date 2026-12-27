package br.app.hxpad.desktop

import android.app.Application
import androidx.activity.compose.Back
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.ViewModelStore
import br.app.hxpad.App
import br.app.hxpad.HxViewModel

/** HXpad on a computer: the app's own screens over the computer's USB. */
fun main() {
    val app = Application()
    val model = HxViewModel(app)
    val owned = ViewModelStore().apply { put("hx", model) }       // cleared as Android clears it: the session ends in order
    application(exitProcessOnExit = false) {
        Window(onCloseRequest = ::exitApplication, title = "HXpad", state = rememberWindowState(width = 1180.dp, height = 780.dp),
            onKeyEvent = { it.type == KeyEventType.KeyDown && it.key == Key.Escape && Back.go() }) { Content(app, model) }
    }
    owned.clear()
    model.awaitEnd()
    kotlin.system.exitProcess(0)
}

@Composable
internal fun Content(app: Application, model: HxViewModel) {
    remember(model) {
        val save = ActivityResultContracts.CreateDocument(""); val open = ActivityResultContracts.OpenDocument()
        model.askSave = { name -> model.exportTo(save.ask(name)) }
        model.askOpen = { model.importPreset(open.ask(emptyArray())) }
    }
    CompositionLocalProvider(LocalContext provides app) {
        MaterialTheme(colorScheme = darkColorScheme()) {
            Surface(Modifier.fillMaxSize()) {
                App(model, onBackup = { ActivityResultContracts.CreateDocument("").ask("hx-stomp-" + java.time.LocalDate.now() + ".zip")?.let(model::backup) },
                    onPickFile = { model.importPicked(ActivityResultContracts.OpenMultipleDocuments().ask(emptyArray())) }, onTone = {}, onMeters = { model.meter.start() })
            }
        }
    }
}
