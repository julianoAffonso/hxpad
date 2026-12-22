package br.app.hxpad

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import br.app.hxpad.core.ControlPort
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RamImage
import br.app.hxpad.core.RamRun
import br.app.hxpad.core.RamRunException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.IOException
import kotlin.concurrent.thread

/** The files a run from RAM takes: the firmware to try, what the unit holds, and the HXtra project's two small programs. */
enum class TrialFile(val label: Int, val optional: Boolean = false) {
    Image(R.string.ram_trial_image), Stock(R.string.ram_trial_stock), Installed(R.string.ram_trial_installed, optional = true),
    Loader(R.string.ram_trial_loader), Hook(R.string.ram_trial_hook),
}

enum class TrialEnd { Running, StartedOnly, Failed }

data class TrialState(
    val files: Map<TrialFile, Pair<Uri, String>> = emptyMap(),
    val busy: Boolean = false,
    /** the step being done, 0..4: the files, update mode, the loader, the firmware, the unit back */
    val step: Int = -1,
    val progress: Float? = null,
    /** Android is asking the user to allow a USB device */
    val asking: Boolean = false,
    val end: TrialEnd? = null,
    val error: String = "",
    val log: List<String> = emptyList(),
) {
    val ready get() = TrialFile.entries.all { it.optional || it in files }
}

/**
 * A firmware tried without installing it: loaded into the unit's RAM and run for one session (core's RamRun, which follows the
 * HXtra project's tools). The unit is three USB devices on the way, and Android asks for each as it appears.
 */
class RamTrialModel(app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    private val prefs = app.getSharedPreferences("ram_trial", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(TrialState(files = remembered()))
    val state: StateFlow<TrialState> = _state
    @Volatile private var cancelled = false
    @Volatile private var denied = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) denied = true
        }
    }

    init {
        ContextCompat.registerReceiver(app, receiver, IntentFilter(PERMISSION), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onCleared() {
        cancelled = true
        runCatching { getApplication<Application>().unregisterReceiver(receiver) }
    }

    private fun text(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)

    // ---- the files: chosen once and remembered, by the permission Android gives to read them again

    private fun name(uri: Uri): String = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
    }.getOrNull() ?: uri.lastPathSegment.orEmpty()

    private fun remembered(): Map<TrialFile, Pair<Uri, String>> {
        val held = getApplication<Application>().contentResolver.persistedUriPermissions.filter { it.isReadPermission }.map { it.uri }.toSet()
        return TrialFile.entries.mapNotNull { f -> prefs.getString(f.name, null)?.let(Uri::parse)?.takeIf { it in held }?.let { f to (it to name(it)) } }.toMap()
    }

    fun pick(file: TrialFile, uri: Uri?) {
        if (_state.value.busy) return
        if (uri == null) {
            prefs.edit().remove(file.name).apply()
            return _state.update { it.copy(files = it.files - file) }
        }
        runCatching { getApplication<Application>().contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        prefs.edit().putString(file.name, uri.toString()).apply()
        _state.update { it.copy(files = it.files + (file to (uri to name(uri))), end = null, error = "") }
    }

    private fun open(file: TrialFile): () -> java.io.InputStream {
        val uri = _state.value.files.getValue(file).first
        return { getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException("the file could not be opened") }
    }

    private fun small(file: TrialFile): ByteArray = open(file)().use { s ->
        val b = ByteArray(SMALL + 1)
        var n = 0
        while (n < b.size) { val got = s.read(b, n, b.size - n); if (got < 0) break; n += got }
        if (n > SMALL) throw RamRunException(text(R.string.ram_trial_not_small, text(file.label)))
        b.copyOf(n)
    }

    // ---- the unit's three USB devices

    private inner class Host : RamRun.Host {
        private fun find(id: RamRun.UsbId): UsbDevice? = usb.deviceList.values.firstOrNull { it.vendorId == id.vendor && it.productId == id.product }

        override fun present(id: RamRun.UsbId) = find(id) != null
        override fun cancelled() = cancelled

        /** The device, once the user allowed it: Android's own window asks, and remembers nothing past the device's leaving. */
        private fun allowed(id: RamRun.UsbId): UsbDevice {
            val device = find(id) ?: throw IOException("$id left USB")
            if (usb.hasPermission(device)) return device
            denied = false
            _state.update { it.copy(asking = true) }
            try {
                val app = getApplication<Application>()
                val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                usb.requestPermission(device, PendingIntent.getBroadcast(app, 1, Intent(PERMISSION).setPackage(app.packageName), flags))
                val end = System.currentTimeMillis() + 120_000
                while (true) {
                    val now = find(id) ?: throw IOException("$id left USB")
                    if (usb.hasPermission(now)) return now
                    if (denied) throw RamRunException(text(R.string.ram_trial_denied))
                    if (cancelled) throw RamRunException(text(R.string.ram_trial_cancelled))
                    if (System.currentTimeMillis() > end) throw RamRunException(text(R.string.ram_trial_denied))
                    Thread.sleep(200)
                }
            } finally {
                _state.update { it.copy(asking = false) }
            }
        }

        override fun unit(id: RamRun.UsbId): br.app.hxpad.core.Link = AndroidLink(usb, allowed(id))

        override fun control(id: RamRun.UsbId): ControlPort {
            val device = allowed(id)
            val connection = usb.openDevice(device) ?: throw IOException("$id could not be opened")
            // requests to the device itself need no interface; the DFU loader's go to its interface 0
            val iface = if (device.interfaceCount > 0) device.getInterface(0).takeIf { connection.claimInterface(it, true) } else null
            return object : ControlPort {
                override fun out(requestType: Int, request: Int, value: Int, index: Int, data: ByteArray, timeoutMs: Int) {
                    val n = connection.controlTransfer(requestType, request, value, index, data, data.size, timeoutMs)
                    if (n != data.size) throw IOException("$id: request 0x%02x failed ($n)".format(request))
                }

                override fun into(requestType: Int, request: Int, value: Int, index: Int, length: Int, timeoutMs: Int): ByteArray {
                    val buf = ByteArray(length)
                    val n = connection.controlTransfer(requestType, request, value, index, buf, length, timeoutMs)
                    if (n < 0) throw IOException("$id: request 0x%02x failed".format(request))
                    return buf.copyOf(n)
                }

                override fun close() {
                    iface?.let { runCatching { connection.releaseInterface(it) } }
                    runCatching { connection.close() }
                }
            }
        }
    }

    // ---- the run

    private fun say(line: String) = _state.update { it.copy(log = (it.log + line).takeLast(40)) }

    /**
     * Everything from the files to the unit back on USB. lend gives up the app's own session with the unit for the time of
     * the run; takeBack connects again, to whatever firmware the unit then runs.
     */
    fun start(lend: () -> Unit, takeBack: () -> Unit) {
        if (_state.value.busy || !_state.value.ready) return
        cancelled = false
        _state.update { it.copy(busy = true, step = 0, progress = null, end = null, error = "", log = emptyList()) }
        thread(name = "ram-trial") {
            var lent = false
            var end = TrialEnd.Failed
            var error = ""
            try {
                val hook = small(TrialFile.Hook)
                val loader = small(TrialFile.Loader)
                if (!RamRun.isLoaderImage(loader)) throw RamRunException(text(R.string.ram_trial_not_loader))
                // an .hxf of another product is refused here, before the unit is touched
                val plan = RamImage.plan(open(TrialFile.Image), open(TrialFile.Stock), if (TrialFile.Installed in _state.value.files) open(TrialFile.Installed) else null, hook)
                say("${plan.unit}: ${plan.bytes / 1024} KiB in ${plan.regions.size} regions, ${plan.overlaySectors} overlay sectors, ${plan.checks.sumOf { it.count }} sectors checked in the unit")
                if (cancelled) throw RamRunException(text(R.string.ram_trial_cancelled))
                lend()
                lent = true
                val back = RamRun.run(Host(), plan, loader, object : RamRun.Listener {
                    override fun stage(stage: RamRun.Stage) = _state.update {
                        it.copy(step = when (stage) { RamRun.Stage.Reboot -> 1; RamRun.Stage.Dfu -> 2; RamRun.Stage.Back -> 4; else -> 3 },
                            progress = if (stage == RamRun.Stage.Dfu || stage == RamRun.Stage.Check || stage == RamRun.Stage.Upload) 0f else null)
                    }
                    override fun progress(fraction: Float) = _state.update { it.copy(progress = fraction) }
                    override fun log(text: String) = say(text)
                })
                end = if (back) TrialEnd.Running else TrialEnd.StartedOnly
                if (back) Thread.sleep(3000)        // on USB a few seconds before it answers
            } catch (e: RamRunException) {
                error = e.message.orEmpty()
            } catch (e: ProtocolException) {
                error = e.message.orEmpty()
            } catch (e: IOException) {
                error = text(R.string.ram_trial_usb_failed, e.message.orEmpty())
            } catch (e: OutOfMemoryError) {
                error = text(R.string.ram_trial_no_memory)
            } catch (e: Exception) {
                ErrorReports.background(e)
                error = e.message ?: e.toString()
            } finally {
                _state.update { it.copy(busy = false, asking = false, progress = null, end = end, error = error) }
                if (lent) takeBack()
            }
        }
    }

    fun cancel() { cancelled = true }

    companion object {
        const val PERMISSION = "br.app.hxpad.RAM_TRIAL_USB"
        /** the loader is 4 KB and the hook under 1 KB: a file far larger is not one of them */
        private const val SMALL = 1 shl 20
    }
}

@Composable
fun RamTrialScreen(lend: () -> Unit, takeBack: () -> Unit, onClose: () -> Unit, model: RamTrialModel = viewModel()) {
    val st by model.state.collectAsStateWithLifecycle()
    var picking by remember { mutableStateOf<TrialFile?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> picking?.let { if (uri != null) model.pick(it, uri) }; picking = null }
    BackHandler { if (!st.busy) onClose() }       // a run is not left half way
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(stringResource(R.string.ram_trial_start)) },
        text = { Text(stringResource(R.string.ram_trial_confirm)) },
        confirmButton = { TextButton(onClick = { confirm = false; model.start(lend, takeBack) }) { Text(stringResource(R.string.ram_trial_start)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !st.busy, onClick = onClose).padding(16.dp)) {
            Text("‹  " + stringResource(R.string.ram_trial), style = MaterialTheme.typography.headlineSmall)
        }
        if (st.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TrialBody(st, onPick = { picking = it; picker.launch(arrayOf("*/*")) }, onClear = { model.pick(it, null) }, onStart = { confirm = true }, onCancel = model::cancel)
        }
    }
}

/** The screen's content, apart from what needs an activity: shown as it is in the previews and pictures. */
@Composable
fun TrialBody(st: TrialState, onPick: (TrialFile) -> Unit, onClear: (TrialFile) -> Unit, onStart: () -> Unit, onCancel: () -> Unit) {
    Text(stringResource(R.string.ram_trial_what))
    Text(stringResource(R.string.ram_trial_lost), fontWeight = FontWeight.SemiBold)
    Text(stringResource(R.string.ram_trial_usb), Modifier.alpha(0.7f))
    HorizontalDivider()
    for (file in TrialFile.entries) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(file.label))
            Text(st.files[file]?.second ?: stringResource(if (file.optional) R.string.ram_trial_none else R.string.ram_trial_not_chosen), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
        }
        if (file.optional && file in st.files) TextButton(enabled = !st.busy, onClick = { onClear(file) }) { Text(stringResource(R.string.ram_trial_clear)) }
        OutlinedButton(enabled = !st.busy, onClick = { onPick(file) }) { Text(stringResource(R.string.ram_trial_choose)) }
    }
    Text(stringResource(R.string.ram_trial_files_note), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(enabled = st.ready && !st.busy, onClick = onStart) { Text(stringResource(R.string.ram_trial_start)) }
        if (st.busy) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
    if (st.step >= 0) {
        HorizontalDivider()
        val steps = listOf(R.string.ram_trial_step_files, R.string.ram_trial_step_reboot, R.string.ram_trial_step_loader, R.string.ram_trial_step_firmware, R.string.ram_trial_step_back)
        steps.forEachIndexed { i, label ->
            val done = i < st.step || st.end == TrialEnd.Running
            val now = i == st.step && st.busy
            val stopped = i == st.step && !st.busy && st.end != TrialEnd.Running
            Text((if (done) "✓  " else if (now) "▸  " else if (stopped) "✕  " else "○  ") + stringResource(label),
                Modifier.alpha(if (done || now || stopped) 1f else 0.5f), fontWeight = if (now) FontWeight.SemiBold else null,
                color = if (stopped) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (now) st.progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
        }
        if (st.asking) Text(stringResource(R.string.ram_trial_allow), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    }
    when (st.end) {
        TrialEnd.Running -> Text(stringResource(R.string.ram_trial_done), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        TrialEnd.StartedOnly -> Text(stringResource(R.string.ram_trial_started), color = MaterialTheme.colorScheme.error)
        TrialEnd.Failed -> {
            Text(stringResource(R.string.ram_trial_failed, st.error), color = MaterialTheme.colorScheme.error)
            Text(stringResource(R.string.ram_trial_recover))
        }
        null -> {}
    }
    for (line in st.log) Text(line, Modifier.alpha(0.6f), style = MaterialTheme.typography.bodySmall)
}
