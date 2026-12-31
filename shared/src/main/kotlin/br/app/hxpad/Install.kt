package br.app.hxpad

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.FirmwareCopy
import br.app.hxpad.core.InstallPhase
import br.app.hxpad.core.Installer
import br.app.hxpad.core.Installer.Kind
import br.app.hxpad.core.PairingCode
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RamRunException
import br.app.hxpad.core.RemoteInstall
import br.app.hxpad.core.RemoteState
import br.app.hxpad.platform.AndroidViewModel
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.deviceName
import br.app.hxpad.platform.lasting
import br.app.hxpad.platform.rememberFilePicker
import br.app.hxpad.platform.stringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/**
 * Whether the app offers to write. The core's install was carried to its end on a unit on 2026-12-23, from a computer; from Android's
 * own USB not yet (a run from memory did go that way, on 30/12/2026).
 */
const val INSTALL_PROVEN = true

/**
 * The user's wish to stop an install, which holds only until the unit begins to be written: from there an install left half way is
 * worse than one gone through, whoever asks (a tap on its way, or Android taking the screen away).
 */
class GiveUp {
    private var writing = false
    @get:Synchronized var asked = false
        private set
    @Synchronized fun ask() { if (!writing) asked = true }
    @Synchronized fun close() { writing = true }
    @Synchronized fun reset() { writing = false; asked = false }
}

enum class InstallEnd { Checked, Installed, NotBack, Failed }

data class InstallState(
    val file: Pair<Uri, String>? = null,
    val busy: Boolean = false,
    val writing: Boolean = false,
    /** 0..4: the file, update mode, the updater, the images, the unit back */
    val step: Int = -1,
    val progress: Float? = null,
    val asking: Boolean = false,
    val end: InstallEnd? = null,
    /** why it stopped, and whether something had been written by then */
    val error: String = "",
    val wrote: Boolean = false,
    /** nothing had reached the unit: the file itself was refused */
    val untouched: Boolean = false,
    /** the install goes on at the bridge, out of this device's sight */
    val lost: Boolean = false,
)

/** A firmware file checked against the unit and installed in it (core's Installer, which cannot send the bootloader). */
class InstallModel(app: Application,
                   /** the unit's USB devices on the way: the system's own, and a stand-in in the tests */
                   private val hosts: (asking: (Boolean) -> Unit, gaveUp: () -> Boolean) -> Installer.Host = { asking, gaveUp -> UnitUsb(app, asking, gaveUp) }) : AndroidViewModel(app) {
    private val _state = MutableStateFlow(InstallState())
    val state: StateFlow<InstallState> = _state
    private val stop = GiveUp()
    /** where the file waits while an install by this device's own cable works from it: not the cache, which Android empties when it needs room */
    private val copies = File(app.noBackupFilesDir, "install")
    init { FirmwareCopy.sweep(copies) }
    private val told = java.util.concurrent.atomic.AtomicBoolean(false)

    /** True the first time it is asked after an install that went to its end: this object, and how the install ended, outlive the screen. */
    fun justInstalled() = _state.value.end == InstallEnd.Installed && told.compareAndSet(false, true)

    private fun text(id: Int, vararg args: Any) = getApplication<Application>().getString(id, *args)
    override fun onCleared() { stop.ask() }       // the screen is gone: what has not begun to be written is left; the rest goes to its end

    fun pick(uri: Uri) {
        if (_state.value.busy) return
        _state.value = InstallState(file = uri to getApplication<Application>().nameOf(uri))
    }

    private fun why(e: Installer.InstallException) = when (e.kind) {
        Kind.BAD_FILE, Kind.WRONG_IMAGE_COUNT -> text(R.string.install_bad_file)
        Kind.WRONG_PRODUCT -> text(R.string.install_wrong_unit)
        Kind.DAMAGED_FILE -> text(R.string.install_damaged)
        Kind.CANCELLED -> text(R.string.ram_trial_cancelled)
        Kind.DROPPED -> text(R.string.install_dropped)
        Kind.NOT_BEGUN -> text(R.string.install_bridge_closed)
        else -> text(R.string.install_refused, e.message.orEmpty())
    }

    /** write = false: the same way up to the unit's updater, which is only asked what it holds. */
    fun start(write: Boolean, lend: () -> Unit, takeBack: () -> Unit, bridge: Bridges.Bridge? = null) {
        val (uri, name) = _state.value.file ?: return
        if (_state.value.busy || (write && !INSTALL_PROVEN)) return
        stop.reset(); told.set(false)
        _state.update { InstallState(file = it.file, busy = true, writing = write, step = 0) }
        UnitWork.begin(getApplication(), firmware = true)
        thread(name = "install") {
            var lent = false; var end = InstallEnd.Failed; var error = ""; var wrote = false; var untouched = true; var lost = false
            var host: Installer.Host? = null
            try {
                val open = { getApplication<Application>().contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.why_file)) }
                fun goOn() { if (stop.asked) throw RamRunException(text(R.string.ram_trial_cancelled)) }
                if (bridge != null) {
                    Installer.plan(open, name)
                    goOn()
                    lend(); lent = true
                    val far = through(bridge, uri, name, write)
                    untouched = far.phase == InstallPhase.FAILED && far.kind in UNTOUCHED
                    if (far.phase == InstallPhase.FAILED) throw Installer.InstallException(Kind.entries.firstOrNull { it.name == far.kind } ?: Kind.REFUSED, Installer.Step.STOPPED, far.message, wrote = far.wrote)
                    end = when (far.phase) { InstallPhase.CHECKED -> InstallEnd.Checked; InstallPhase.INSTALLED -> InstallEnd.Installed; else -> InstallEnd.NotBack }
                    if (end == InstallEnd.Installed) Thread.sleep(3000)
                    return@thread
                }
                FirmwareCopy.use(copies, open, name, { stop.asked }) { plan ->
                    goOn()
                    lend(); lent = true; untouched = false
                    val usb = hosts({ on -> _state.update { it.copy(asking = on) } }, { stop.asked }).also { host = it }
                    val back = Installer.install(usb, plan, Installer.Options(dryRun = !write, cancelled = { stop.asked }),
                        stage = { s ->
                            if (write && s == Installer.Stage.Write) stop.close()
                            _state.update { it.copy(progress = null, step = when (s) { Installer.Stage.Reboot, Installer.Stage.Dfu -> 1; Installer.Stage.Updater -> 2; Installer.Stage.Write -> 3; Installer.Stage.Back -> 4 }) } },
                        progress = { p -> if (write && p.bytesTotal > 0) _state.update { it.copy(progress = p.bytesDone / p.bytesTotal.toFloat()) } })
                    end = if (!write) InstallEnd.Checked else if (back) InstallEnd.Installed else InstallEnd.NotBack
                }
                if (end == InstallEnd.Installed) Thread.sleep(3000)        // on USB a few seconds before it answers
            } catch (e: Installer.InstallException) { error = why(e); wrote = e.wrote
            } catch (e: BridgeException) {
                error = if (e.reason == BridgeException.Reason.NO_INSTALL) text(R.string.install_bridge_old) else Bridges(getApplication()).said(e, bridge) ?: e.message.orEmpty()
            } catch (e: RemoteInstall.LostSight) { lost = true
            } catch (e: FirmwareCopy.Failed) { error = text(if (e.noRoom) R.string.install_no_room else R.string.why_file)
            } catch (e: RamRunException) { error = e.message.orEmpty(); wrote = write && _state.value.step >= 3
            } catch (e: ProtocolException) { error = e.message.orEmpty(); wrote = write && _state.value.step >= 3
            } catch (e: IOException) { error = if (bridge != null) text(R.string.net_err_lost) else text(R.string.ram_trial_usb_failed, e.message.orEmpty()); wrote = write && _state.value.step >= 3
            } catch (e: OutOfMemoryError) { error = text(R.string.ram_trial_no_memory)
            } catch (e: Exception) {
                ErrorReports.background(e); error = e.message ?: e.toString(); wrote = write && _state.value.step >= 3
            } finally {
                (host as? AutoCloseable)?.close()
                _state.update { it.copy(busy = false, asking = false, progress = null, end = end, error = error, wrote = wrote, untouched = untouched, lost = lost) }
                UnitWork.end(firmware = true)
                // after a check, or a stop, the unit is in its updater until it is turned off and on
                if (lent && end == InstallEnd.Installed) takeBack()
            }
        }
    }

    /** The same through a bridge: the file goes whole to its computer, which installs by its own cable. */
    private fun through(b: Bridges.Bridge, uri: Uri, name: String, write: Boolean): RemoteState {
        val app = getApplication<Application>()
        val code = PairingCode.parse(b.code) ?: throw BridgeException(BridgeException.Reason.CODE, "")
        return RemoteInstall(b.host, b.port, code, deviceName).run({ app.contentResolver.openInputStream(uri) ?: throw IOException(text(R.string.why_file)) }, name, write, { stop.asked },
            sent = { p -> _state.update { it.copy(progress = p) } },
            told = { s ->
                if (write && s.phase == InstallPhase.WRITE) stop.close()
                _state.update { it.copy(
                step = when (s.phase) { InstallPhase.REBOOT -> 1; InstallPhase.UPDATER -> 2; InstallPhase.WRITE -> 3; InstallPhase.BACK -> 4; else -> it.step },
                progress = if (write && s.phase == InstallPhase.WRITE && s.total > 0) s.done / s.total.toFloat() else null) } })
    }

    fun cancel() = stop.ask()

    private companion object {
        /** what stops an install before the unit is touched */
        val UNTOUCHED = listOf(Kind.BAD_FILE, Kind.WRONG_IMAGE_COUNT, Kind.WRONG_PRODUCT, Kind.DAMAGED_FILE, Kind.NOT_BEGUN).map { it.name }
    }
}

@Composable
fun InstallScreen(bridge: Bridges.Bridge?, lend: () -> Unit, takeBack: () -> Unit, onClose: () -> Unit, model: InstallModel = lasting { InstallModel(it) }, edits: String = "",
                  /** the file the unit now runs: its names are the app's to read (see [Learned]) */
                  onInstalled: (Uri) -> Unit = {}) {
    val st by model.state.collectAsStateWithLifecycle()
    androidx.compose.runtime.LaunchedEffect(st.end) { if (st.end == InstallEnd.Installed && model.justInstalled()) st.file?.first?.let(onInstalled) }
    var confirm by remember { mutableStateOf(false) }
    val picker = rememberFilePicker { uri -> uri?.let(model::pick) }
    // leaving after a check or a stop: the app looks for the unit again
    val leave = { if (st.end != null && st.end != InstallEnd.Installed && (!st.untouched || bridge != null)) takeBack(); onClose() }
    BackHandler { if (!st.busy) leave() }
    if (confirm) AppDialog(onDismissRequest = { confirm = false }, title = { Text(stringResource(R.string.install_confirm_title)) },
        text = { SaidBody(Said.of(stringResource(if (bridge != null) R.string.install_confirm_bridge else R.string.install_confirm) + edits), Modifier.rolling()) },
        confirmButton = { TextButton(onClick = { confirm = false; model.start(true, lend, takeBack, bridge) }) { Text(stringResource(R.string.install_go)) } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.cancel)) } })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().clickable(enabled = !st.busy, onClick = leave).padding(16.dp)) { Text("‹  " + stringResource(R.string.install_title), style = MaterialTheme.typography.headlineSmall) }
        if (st.busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else HorizontalDivider()
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            InstallBody(st, onPick = { picker() }, onCheck = { model.start(false, lend, takeBack, bridge) }, onInstall = { confirm = true }, onCancel = model::cancel, bridge = bridge?.address)
        }
    }
}

/** The screen's content, apart from what needs an activity. */
@Composable
fun InstallBody(st: InstallState, onPick: () -> Unit, onCheck: () -> Unit, onInstall: () -> Unit, onCancel: () -> Unit, proven: Boolean = INSTALL_PROVEN, bridge: String? = null) {
    Text(if (bridge != null) stringResource(R.string.install_what_bridge, bridge) else stringResource(R.string.install_what))
    // before anything is sent; once it is under way the steps need the room
    if (st.step < 0) StandingAlert(stringResource(R.string.install_warning))
    if (!proven) Text(stringResource(R.string.install_locked), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.install_file))
            Text(st.file?.second ?: stringResource(R.string.ram_trial_not_chosen), Modifier.alpha(0.7f), style = MaterialTheme.typography.bodySmall)
        }
        OutlinedButton(enabled = !st.busy, onClick = onPick) { Text(stringResource(R.string.ram_trial_choose)) }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(enabled = st.file != null && !st.busy, onClick = onCheck) { Text(stringResource(R.string.install_check)) }
        Button(enabled = proven && st.file != null && !st.busy, onClick = onInstall) { Text(stringResource(R.string.install_go)) }
        // once images are on their way there is no good moment to stop
        if (st.busy && !(st.writing && st.step >= 3)) TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
    if (st.step >= 0) {
        HorizontalDivider()
        val steps = listOf(if (bridge != null) R.string.install_step_send else R.string.ram_trial_step_files, R.string.ram_trial_step_reboot, R.string.install_step_updater) +
            if (st.writing) listOf(R.string.install_step_write, R.string.ram_trial_step_back) else listOf(R.string.install_step_read)
        val well = st.end == InstallEnd.Checked || st.end == InstallEnd.Installed
        steps.forEachIndexed { i, label ->
            val done = i < st.step || well
            val now = i == st.step && st.busy
            val stopped = i == st.step && !st.busy && !well
            Text((if (done) "✓  " else if (now) "▸  " else if (stopped) "✕  " else "○  ") + stringResource(label), Modifier.alpha(if (done || now || stopped) 1f else 0.5f),
                fontWeight = if (now) FontWeight.SemiBold else null, color = if (stopped) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            if (now) st.progress?.let { p -> LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth()) }
        }
        if (st.busy && st.writing && st.step >= 3) Text(stringResource(R.string.install_keep_on), color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.SemiBold)
        if (st.busy && st.writing && st.step >= 3 && bridge != null) Text(stringResource(R.string.install_bridge_goes_on))
        if (st.asking) Text(stringResource(R.string.ram_trial_allow), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    }
    when (st.end) {
        InstallEnd.Checked -> Text(stringResource(R.string.install_checked), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        InstallEnd.Installed -> Text(stringResource(R.string.install_done), color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        InstallEnd.NotBack -> Text(stringResource(R.string.install_not_back), color = MaterialTheme.colorScheme.error)
        InstallEnd.Failed -> if (st.lost) Text(stringResource(R.string.install_bridge_lost), color = MaterialTheme.colorScheme.error) else {
            Text(stringResource(R.string.install_stopped, st.error), color = MaterialTheme.colorScheme.error)
            Text(stringResource(if (st.untouched) R.string.install_untouched else if (st.wrote) R.string.install_half else R.string.install_nothing_written))
        }
        null -> {}
    }
}
