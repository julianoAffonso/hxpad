package br.app.hxpad

import android.app.Application
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import br.app.hxpad.core.Mp
import br.app.hxpad.core.Preset
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread

enum class Link { NoUnit, NeedsPermission, Connecting, Connected, Failed }

data class UiState(
    val link: Link = Link.NoUnit,
    val error: String = "",
    val preset: Int = 0,
    val name: String = "",
    val modified: Boolean = false,
    /** the unit's own count of the preset's DSP, hundredths of a per cent */
    val dsp: Int = 0,
    val names: List<String> = emptyList(),
    val blocks: List<Preset.Block> = emptyList(),
    /** the grid cell of the block whose knobs show: 1..8 row A, 11..18 row B; 0 none */
    val selected: Int = 0,
    val snapshots: List<Preset.Snapshot> = emptyList(),
    val snapshot: Int = 0,
    /** the cell of the block waiting for a free cell to move to; 0 none */
    val moving: Int = 0,
    /** what the unit refused, to tell the user once */
    val message: String = "",
    /** Global Settings read so far, by ID */
    val settings: Map<Int, Mp> = emptyMap(),
    val settingsLoading: Boolean = false,
)

/**
 * The session with the unit. Everything that touches USB runs on one thread, one command at a time (commands sent on top of each
 * other have frozen a unit); between commands that thread reads the unit's notifications, which keeps the streams' heartbeats
 * going and tells of changes made on the unit itself.
 */
class HxViewModel(app: Application) : AndroidViewModel(app) {
    private val usb = app.getSystemService(Context.USB_SERVICE) as UsbManager
    val catalog = Catalog.load(app)
    val settingDefs = Settings.load(app)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    private val jobs = LinkedBlockingQueue<(Session) -> Unit>()
    @Volatile private var worker: Thread? = null
    @Volatile private var running = false

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                PERMISSION -> connect()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> disconnect(Link.NoUnit)
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> connect()
            }
        }
    }

    init {
        val filter = IntentFilter().apply { addAction(PERMISSION); addAction(UsbManager.ACTION_USB_DEVICE_DETACHED); addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED) }
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) else @Suppress("UnspecifiedRegisterReceiverFlag") app.registerReceiver(receiver, filter)
        connect()
    }

    fun connect() {
        if (running) return
        val device = AndroidLink.find(usb) ?: return _state.update { it.copy(link = Link.NoUnit) }
        if (!usb.hasPermission(device)) {
            _state.update { it.copy(link = Link.NeedsPermission) }
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(PERMISSION).setPackage(getApplication<Application>().packageName)
            usb.requestPermission(device, PendingIntent.getBroadcast(getApplication(), 0, intent, flags))
            return
        }
        start(device)
    }

    private fun start(device: UsbDevice) {
        running = true
        jobs.clear()
        _state.update { it.copy(link = Link.Connecting, error = "") }
        worker = thread(name = "hx") {
            var session: Session? = null
            try {
                session = Session(AndroidLink(usb, device))
                val s = session
                refresh(s)
                val names = s.presetNames()
                _state.update { it.copy(link = Link.Connected, names = names) }
                while (running) {
                    val job = jobs.poll()
                    if (job != null) try { job(s) } catch (e: RefusedException) {
                        // the unit said no (a full DSP, a wrong value): the session goes on, the screen shows what the unit holds
                        _state.update { it.copy(message = e.message ?: e.toString(), moving = 0) }
                        runCatching { refresh(s) }
                    }
                    else if (s.notifications(150).isNotEmpty() && jobs.isEmpty()) refresh(s)      // something changed on the unit
                }
            } catch (e: Exception) {
                if (running) _state.update { it.copy(link = Link.Failed, error = e.message ?: e.toString()) }
            } finally {
                running = false
                runCatching { session?.close() }
            }
        }
    }

    private fun disconnect(to: Link) {
        running = false
        _state.update { UiState(link = to) }
    }

    private fun refresh(s: Session) {
        val raw = s.currentRaw()
        val preset = s.preset()
        _state.update { st ->
            val blocks = preset.blocks
            st.copy(
                preset = raw[108]?.long?.toInt() ?: 0,
                name = (raw[109] as? Mp.Str)?.text?.substringBefore('\u0000') ?: "",
                modified = (raw[117] as? Mp.Bool)?.value ?: false,
                dsp = raw[83]?.list?.firstOrNull()?.long?.toInt() ?: 0,
                blocks = blocks,
                snapshots = preset.snapshots,
                snapshot = raw[92]?.long?.toInt() ?: preset.snapshot,
                selected = st.selected.takeIf { c -> blocks.any { cell(it) == c } } ?: 0,
            )
        }
    }

    fun select(cell: Int) = _state.update { it.copy(selected = if (it.selected == cell) 0 else cell, moving = 0) }

    fun clearMessage() = _state.update { it.copy(message = "") }

    /** A model into a cell: a new block in an empty one, another model in a taken one. */
    fun setModel(cell: Int, model: Int) {
        _state.update { it.copy(selected = cell, moving = 0) }
        jobs += { s -> s.setModel(cell, model); refresh(s) }
    }

    /** Takes the block out: the edit buffer goes back with its cell empty (and every other value as the unit gave it). */
    fun remove(cell: Int) {
        _state.update { it.copy(selected = 0, moving = 0) }
        jobs += { s -> s.write(s.preset().withoutBlock(cell)); refresh(s) }
    }

    fun startMove(cell: Int) = _state.update { it.copy(moving = if (it.moving == cell) 0 else cell) }

    /** Only to a free cell: a move onto a taken one has left a unit's live state broken until a power cycle. */
    fun moveTo(to: Int) {
        val st = _state.value
        val from = st.moving
        if (from == 0 || st.blocks.any { cell(it) == to }) return _state.update { it.copy(moving = 0) }
        _state.update { it.copy(moving = 0, selected = to) }
        jobs += { s -> s.move(from, to); refresh(s) }
    }

    fun save(slot: Int, name: String) {
        jobs += { s ->
            s.save(slot, name)
            val names = s.presetNames()
            _state.update { it.copy(names = names) }
            refresh(s)
        }
    }

    fun recallSnapshot(index: Int) {
        _state.update { it.copy(snapshot = index) }
        jobs += { s -> s.recallSnapshot(index); refresh(s) }
    }

    fun renameSnapshot(index: Int, name: String) {
        jobs += { s -> s.renameSnapshot(index, name); refresh(s) }
    }

    /** Reads every Global Setting the catalog names, one command at a time; the screen fills as they come. */
    fun loadSettings() {
        if (_state.value.settingsLoading) return
        _state.update { it.copy(settingsLoading = true) }
        jobs += { s ->
            try {
                for (d in settingDefs) {
                    val v = s.global(d.id) ?: continue
                    _state.update { it.copy(settings = it.settings + (d.id to v)) }
                }
            } finally { _state.update { it.copy(settingsLoading = false) } }
        }
    }

    fun setSetting(id: Int, value: Mp) {
        val before = _state.value.settings[id]
        _state.update { it.copy(settings = it.settings + (id to value)) }
        val key = -1 to id
        latest[key] = value
        jobs += { s ->
            latest.remove(key)?.let { v ->
                try { s.setGlobal(id, v) } catch (e: RefusedException) {
                    _state.update { it.copy(settings = if (before != null) it.settings + (id to before) else it.settings - id) }
                    throw e
                }
            }
        }
    }

    fun selectPreset(n: Int) {
        _state.update { it.copy(selected = 0) }
        jobs += { s -> s.select(n); refresh(s) }
    }

    fun setOn(cell: Int, on: Boolean) {
        _state.update { st -> st.copy(modified = true, blocks = st.blocks.map { if (cell(it) == cell) it.copy(on = on) else it }) }
        jobs += { s -> s.setOn(cell, on) }
    }

    /** A knob moved: the screen follows at once; of the values waiting to go for the same knob only the last is sent. */
    fun setValue(cell: Int, index: Int, value: Mp) {
        _state.update { st ->
            st.copy(modified = true, blocks = st.blocks.map { b ->
                if (cell(b) == cell) b.copy(values = b.values.toMutableList().also { it[index] = value }) else b
            })
        }
        val key = cell to index
        latest[key] = value
        jobs += { s -> latest.remove(key)?.let { s.setValue(cell, index, it) } }
    }

    private val latest = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, Mp>()

    override fun onCleared() {
        running = false
        runCatching { getApplication<Application>().unregisterReceiver(receiver) }
    }

    companion object {
        const val PERMISSION = "br.app.hxpad.USB_PERMISSION"
        fun cell(b: Preset.Block) = (if (b.row == 0) 1 else 11) + b.column
    }
}
