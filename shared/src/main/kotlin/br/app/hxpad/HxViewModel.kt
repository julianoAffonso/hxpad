package br.app.hxpad

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import br.app.hxpad.core.Keeper
import br.app.hxpad.core.emptied
import br.app.hxpad.core.wiring
import br.app.hxpad.core.Wiring
import br.app.hxpad.core.Models
import br.app.hxpad.core.route
import br.app.hxpad.core.ours
import br.app.hxpad.core.withTwoLines
import br.app.hxpad.core.irClash
import br.app.hxpad.core.jackClash
import br.app.hxpad.core.Blocks
import br.app.hxpad.core.BridgeException
import br.app.hxpad.core.Firmware
import br.app.hxpad.core.History
import br.app.hxpad.core.Hls
import br.app.hxpad.core.Hlx
import br.app.hxpad.core.Hxb
import br.app.hxpad.core.HxbRestore
import br.app.hxpad.core.LackingBlockException
import br.app.hxpad.core.SnapshotCommandException
import br.app.hxpad.core.Mp
import br.app.hxpad.core.OwnBlock
import br.app.hxpad.core.Preset
import br.app.hxpad.core.ProtocolException
import br.app.hxpad.core.RamRun
import br.app.hxpad.core.RamRunException
import br.app.hxpad.core.RefusedException
import br.app.hxpad.core.Session
import br.app.hxpad.core.hasMoreSnapshots
import br.app.hxpad.core.openingFirst
import br.app.hxpad.core.secondBank
import br.app.hxpad.core.thirdBank
import br.app.hxpad.core.withoutOwnKeys
import br.app.hxpad.platform.AndroidViewModel
import br.app.hxpad.platform.Application
import br.app.hxpad.platform.Context
import br.app.hxpad.platform.Uri
import br.app.hxpad.platform.deviceName
import br.app.hxpad.platform.followLanguage
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.onMain
import br.app.hxpad.platform.openPage
import br.app.hxpad.platform.warn
import java.lang.ref.WeakReference
import java.util.concurrent.LinkedBlockingQueue
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Link { NoUnit, NeedsPermission, Connecting, Connected, Failed }

data class UiState(
    val link: Link = Link.NoUnit,
    /** the session is with the app's own made-up unit (Demo.kt): nothing leaves this device */
    val demo: Boolean = false,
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
    /** which end of the chain shows its values: 0 none, IN the input, OUT the output */
    val end: Int = 0,
    val input: List<Mp> = emptyList(),
    val output: List<Mp> = emptyList(),
    /** the VOLUME knob's level, 0..1, or -1 while unknown */
    val volume: Float = -1f,
    /** what the VOLUME knob controls: 0 the phones, 1 the main outputs and the phones, 2 nothing (a customised firmware's), -1 unknown */
    val volumeControls: Int = -1,
    /** the unit takes writes of its customised firmware's own settings */
    val writesOwnSettings: Boolean = false,
    /** what the unit's customised firmware says it has; null on one that does not tell (stock, or an older build) */
    val firmware: br.app.hxpad.core.BuildInfo? = null,
    /**
     * the firmware the unit runs, as the session's first answers tell it: Line 6's own until a unit proves otherwise. It
     * decides the catalogs and what is offered; see core's Firmware.
     */
    val runs: Firmware = Firmware(Firmware.Kind.STOCK, version = Firmware.KNOWN_VERSION, device = Firmware.KNOWN_DEVICE),
    /** a backup being written: presets read so far of how many; null when none runs */
    /** how many blocks a preset may hold: 8, or 16 with a customised firmware's More Blocks on */
    val maxBlocks: Int = 8,
    /** the preset asked for while this one has edits, until the user says what becomes of them; -1 none */
    val pendingPreset: Int = -1,
    /** the preset on its way, from the tap until the unit has it; -1 none. Meanwhile nothing on the screen may be edited: it is still the last one */
    val target: Int = -1,
    /** counts the presets the screen has been on: an edit asked for on one is not made to the next. Here, so that it changes with the screen and never a moment before or after */
    val visits: Int = 0,
    /** a copy of what was to be written over could not be made: the screen asks ([HxViewModel.allowNoCopy]) */
    val noCopy: Boolean = false,
    /** something would drop edits of snapshots 4 to 9, which no copy holds: asked first ([HxViewModel.answerDrop]) */
    val dropAsk: Boolean = false,
    /** an IR or capture just stored for the block whose list is open, in words; empty otherwise */
    val irArrived: String = "",
    /** goes up when the kept copies may be others */
    val keptChanged: Int = 0,
    /** a kept copy is on its way back */
    val puttingBack: Boolean = false,
    /** a command is with the unit, or waits for its turn; a knob being turned is none: it answers on the screen at once */
    val busy: Boolean = false,
    /** the User IR slots in use (a NAM A2 Lite capture is one too) */
    val irs: List<Session.Ir> = emptyList(),
    /** an IR or a capture on its way to the unit: its name; empty when none */
    val importing: String = "",
    /** the tone the user picked at TONE3000, while one of its models is to be chosen */
    val tone: Tone3000.Tone? = null,
    /** the code to type at tone3000.com/activate while a pairing waits; empty otherwise */
    /** the preset picked to be copied (its number), or -1 */
    /** the split and the merge, while the second row is in use */
    val split: Preset.Routing? = null,
    val merge: Preset.Routing? = null,
    /** what moves a value in this preset: pedals, footswitches, the snapshots */
    val controllers: List<Preset.Controller> = emptyList(),
    /** where the split leaves the first row and the merge comes back (before the cell of that number; 9 after the last) */
    val splitAt: Int = 0,
    val mergeAt: Int = 9,
    /** path B goes out by the Send jacks, a chain of its own, and not back at the mixer */
    val ownSend: Boolean = false,
    /** a shape of two lines asked for while path B holds nothing, written with its first block; null: not asked */
    val wish: br.app.hxpad.core.Shape? = null,
    /** where both paths come in and go out; null until a preset was read */
    val route: RouteState? = null,
    /** how the two rows run (core's `Preset.rows`): HXtra's More Blocks may put the second after the first */
    val rows: Int = Preset.PARALLEL,
    /** the unit answered for its More Blocks setting: a build that does not name its features has it then */
    val moreBlocks: Boolean = false,
    /** something done that the user should be told, once */
    val notice: String = "",
    /** the presets of a backup that was opened, for one to be picked: its name in the zip and its bytes */
    /** the app's own update: what its window shows (null: no window) */
    val update: UpdateOffer? = null,
    val updateChecking: Boolean = false,
    /** the bridge in use is older than the published one */
    val bridgeUpdate: BridgeUpdate? = null,
    val restore: List<Pair<String, ByteArray>> = emptyList(),
    /** the opened backup goes back whole, Global Settings and all (the app's own zip); HX Edit's .hxb gives every preset but not its settings */
    val restoreWhole: Boolean = false,
    /** the list is of a setlist or bundle file of HX Edit, not of a backup */
    val restoreList: Boolean = false,
    /** the backup of HX Edit that is open has Global Settings for this unit */
    val restoreSettings: Boolean = false,
    /** only one preset of the list may be taken: its file holds more than one setlist, which would be written one over the other */
    val restoreOne: Boolean = false,
    /** the progress on the screen is of a setlist being exported */
    val listing: Boolean = false,
    /** the progress on the screen is a restore's, not a backup's */
    val restoring: Boolean = false,
    val inputSource: Int = 1,
    val commands: List<Preset.Command> = emptyList(),
    /** there is a step to take back, or to bring again, in this preset */
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    /** Command Center commands copied: one, or all thirteen slots as they were; kept from preset to preset */
    val commandClip: List<Preset.Command> = emptyList(),
    /** the cells whose on and off the snapshots leave alone (Snapshot Bypass) */
    val apart: Set<Int> = emptySet(),
    val copied: Int = -1,
    /** the tempo in use, as the unit tells it; null until it did */
    val tempo: Float? = null,
    /** the unit uses one tempo for every preset (its Tempo Select) */
    val tempoGlobal: Boolean = false,
    /** the preset picked to be moved to another position, or -1 */
    val carried: Int = -1,
    /** the progress on the screen is of presets changing places */
    val reordering: Boolean = false,
    /** a move of presets was cut short: how many positions it was changing; 0 none */
    val unfinishedMove: Int = 0,
    /** nothing on the unit says that the move is its own */
    val moveUnsure: Boolean = false,
    /** the move asked for, or half done, would lose snapshots this firmware does not have: asked first */
    val moveLoses: MoveLoss? = null,
    /** the snapshot the unit holds as copied (its number), or -1; a preset change forgets it here */
    val snapCopied: Int = -1,
    /**
     * HXtra's More Snapshots: the names of snapshots 4 to 6 when the preset has them (null: it has not, or the firmware has no
     * such thing), and whether one of them plays. While one does, the blocks shown are as that snapshot plays them, and
     * the snapshots' own records ([snapshots]) are still the first three's (core's `Session.preset`).
     */
    val secondBank: List<String>? = null,
    /** the same of snapshots 7 to 9, on a build with nine */
    val thirdBank: List<String>? = null,
    /** the LED colours of all the snapshots as the unit's banks command gives them; null on a build that does not */
    val bankColours: List<Int>? = null,
    val otherBank: Boolean = false,
    /** the first (3 or 6) of the next three snapshots the firmware can give this preset ([HxViewModel.makeSnapshots]); null: none to give */
    val snapsToMake: Int? = null,
    /** the names read from the user's own firmware file (see [Learned]), the reading under way, and why one failed */
    val learned: Learned.What? = null,
    /** what the unit in the session has of it; null before one is there */
    val learnedUse: Learned.Use? = null,
    val learning: Boolean = false,
    val learnError: String = "",
    /** what the footswitches do in this preset */
    val switches: List<Preset.Switch> = emptyList(),
    val toneCode: String = "",
    /** the page where that code is typed */
    val toneAddress: String = "",
    val toneSigned: Boolean = false,
    val toneSearching: Boolean = false,
    /** the user's favourite and downloaded tones at TONE3000, of the kind the open list takes */
    val toneMine: List<Tone3000.Tone> = emptyList(),
    /** what that list is: null the user's own, "" what is trending, or the text it was looked up by */
    val toneFound: String? = null,
    /** a slot's list that a file or a tone came back to, after the app or the session it was opened in had ended: to be opened again */
    val pickAgain: PickAgain? = null,

    val backup: Pair<Int, Int>? = null,
    /** how the last backup ended: "ok", an error's text, or empty */
    val backupResult: String = "",
) {
    /**
     * The ways the unit can run the two rows of this preset, for the output's panel; none on a firmware without More Blocks.
     * With a tail only where the unit has it: the split and the merge there, and the merge after column 4 to 7.
     */
    val rowChoices: List<Int> get() = when {
        !runs.has(Firmware.MORE_BLOCKS) || runs.kind != Firmware.Kind.HXTRA && !moreBlocks -> emptyList()
        rows == Preset.TAIL || rows == Preset.PARALLEL && split != null && merge != null && mergeAt in 5..8 -> listOf(Preset.PARALLEL, Preset.SERIAL, Preset.TAIL)
        else -> listOf(Preset.PARALLEL, Preset.SERIAL)
    }

    /** The LED colour of snapshot 1..9 by its number less one, or null where the unit gives none. */
    fun snapshotColour(index: Int): Int? = bankColours?.getOrNull(index) ?: snapshots.getOrNull(index)?.colour?.takeIf { index < 3 }
    /** The name of snapshot 1..9 by its number less one, as the unit has it; null where there is none. */
    fun snapshotName(index: Int): String? = if (index < 3) snapshots.getOrNull(index)?.name else if (index < 6) secondBank?.getOrNull(index - 3) else thirdBank?.getOrNull(index - 6)
}

/** What a session was in the middle of, let go: its windows close and its questions are withdrawn when it ends, however it ends. */
/** a block is waiting for the free cell it goes to; the split and the merge (cells 10 and 19) wait for a gap instead */
/** Edits not saved in a preset with snapshots after the third: what was edited in those, no document shows and no copy holds. */
internal val UiState.editsHidden get() = modified && (secondBank != null || thirdBank != null || otherBank)

internal val UiState.movesBlock get() = moving % 10 in 1..8

/** The value of a block whose list of IRs or captures is open, and whether at TONE3000's side. */
data class PickAgain(val cell: Int, val index: Int, val kind: String, val tones: Boolean)

/** A move not begun, or not finished, because the presets [names] have snapshots 4 to 9 that the unit's firmware would drop. [from] below 0: the one cut short. */
data class MoveLoss(val names: String, val from: Int = -1, val to: Int = -1, val swap: Boolean = false)

internal fun UiState.idle() = copy(moveLoses = null, backup = null, restoring = false, reordering = false, importing = "", settingsLoading = false, moving = 0, pendingPreset = -1, target = -1, busy = false)

/**
 * The session with the unit. Everything that touches USB runs on one thread, one command at a time (commands sent on top of each
 * other have frozen a unit); between commands that thread reads the unit's notifications, which keeps the streams' heartbeats
 * going and tells of changes made on the unit itself.
 */
class HxViewModel @JvmOverloads constructor(app: Application, /** what Android gives back when it ended the app and the user returns */ private val saved: SavedStateHandle = SavedStateHandle(),
    /** this device's own USB, or a test's */ private val cable: Cable = cableOf(app)) : AndroidViewModel(app) {
    /** Line 6's catalogs and a customised firmware's, as the tools read them from each image */
    // read when first asked for, and before that on a thread of their own (at the end of this class): the first screen needs none of them
    private val stockCatalog by lazy { Catalog.load(app, Catalog.STOCK) }
    private val customCatalog by lazy { Catalog.load(app, Catalog.CUSTOM) }
    private val stockSettings by lazy { Settings.load(app, Settings.STOCK) }
    private val customSettings by lazy { Settings.load(app, Settings.CUSTOM) }
    private val firstCatalog by lazy { stockCatalog.on(UiState().runs, customCatalog) }
    /** those of the unit in the session, once it told what it runs */
    @Volatile private var itsCatalog: Catalog? = null
    @Volatile private var itsSettings: List<Settings.Def>? = null
    /** the models and the Global Settings of the unit in the session: Line 6's own until the unit proves it runs something else */
    val catalog get() = itsCatalog ?: firstCatalog
    val settingDefs get() = itsSettings ?: stockSettings

    /**
     * Takes the catalogs of that firmware. The session does it once, from the unit's first answers, before anything of the
     * unit is on the screen; the settings read for another firmware are dropped with it.
     */
    internal fun use(firmware: Firmware) = synchronized(naming) {
        its = firmware
        nameFor(firmware)
        _state.update { it.copy(runs = firmware, settings = if (it.runs == firmware) it.settings else emptyMap()) }
    }

    /**
     * Held while the catalogs change, which a session that begins and a firmware file just read both do, each on a thread of
     * its own: what is in use at the end is of the firmware the last session found, with the file kept last.
     */
    private val naming = Any()
    /** what the unit of the last session runs; under [naming] */
    private var its: Firmware? = null

    /** The catalogs of a unit on that firmware, with what is kept of the user's file; under [naming]. */
    private fun nameFor(firmware: Firmware) {
        val plain = stockCatalog.on(firmware, customCatalog)
        // a customised firmware whose own file was read (Learned): its models and settings are that build's own
        val kept = learned.kept()
        val place = kept?.place(firmware, stockCatalog, customCatalog, stockSettings, customSettings)
        val own = kept?.takeIf { place!!.used }
        val models = own?.catalog?.learnedFor(firmware, listOf(stockCatalog, customCatalog), plain.takeIf { place == Learned.Place.OURS }) ?: plain
        val settings = Settings.on(firmware, stockSettings, own?.settings ?: customSettings)
        itsCatalog = models; itsSettings = settings
        // counted as the screens have them, without the Global EQ, which is the app's own list
        val use = place?.let { Learned.Use(it, models.size, if (own?.settings == null) 0 else settings.count { d -> !Settings.isGlobalEq(d.id) }) }
        _state.update { it.copy(learned = kept?.what, learnedUse = use) }
        // the copied block as the new catalog reads it: one of a model this unit lacks stays stored and is not offered
        _clip.value = blockPrefs.clip?.let { Blocks.decodeClip(it, catalog::id, ::knobKeys) }
    }

    /**
     * True, with the reason on the screen, on a firmware the catalogs were not read from (another version, another device):
     * there the app does not know the unit's models or its settings, so it writes nothing it would have to take from them
     * (a model by its number, a setting by its ID, a file's values by their place).
     */
    private fun unknownFirmware(): Boolean {
        val f = _state.value.runs
        if (f.known) return false
        _state.update { it.copy(notice = getApplication<Application>().getString(R.string.firmware_unknown_write, f.versionText.ifEmpty { "?" })) }
        return true
    }
    val meter = Meter(app)
    /** measuring a preset's sound against a recording, for the AI assistant */
    internal val measure = Measure(this)
    /** the person's own playing, recorded for it */
    internal val recorder = Recorder(this)
    /** the presets' volumes matched (EqualizeScreen.kt) */
    internal val equalizer = Equalizer(this)
    /** the made-up unit of the demonstration that is on, whose sound is measured there */
    @Volatile internal var demoUnit: br.app.hxpad.core.FakeUnit? = null
        private set
    /** the screens as the unit is now, after work done on it from outside this file; on the session's thread */
    internal fun seen(s: Session) = refresh(s)
    /** one instrument taken out of a song, where the person turned it on; null: not on this device */
    internal var separator: Separator? = separatorOf(app)
    /**
     * The DSP's measured load in per cent, from a customised firmware; -1 without one. Out of [UiState], like the meters' levels: it
     * changes several times a second, and only its own number on the screen is to be made again for that.
     */
    val load = MutableStateFlow(-1)
    val labels = Labels.load(app)
    // this object outlives the screen: when the reader changes the language with the app alive, the unit's texts change with it
    private val stopFollowing = app.followLanguage(labels::use)
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state

    /**
     * One session: what was asked of it and is not done yet, and of each knob the last value waiting to go. Every session has
     * its own, so nothing asked of one is done by the next, and the end of one never ends another.
     */
    private class Run(/** until when one that began by itself, after a silence, is tried again; 0 for one the user asked for */ val until: Long = 0, /** the unit left the other device's USB, and is waited for */ val unitBack: Boolean = false) {
        val jobs = LinkedBlockingQueue<(Session) -> Unit>()
        /** how many of [jobs], the one being done included, are a backup, a restore or another that is not to be cut ([long]) */
        val long = java.util.concurrent.atomic.AtomicInteger()
        /** how many of [jobs], the one being done included, the screen waits for */
        val awaited = java.util.concurrent.atomic.AtomicInteger()
        val latest = java.util.concurrent.ConcurrentHashMap<Pair<Int, Int>, Mp>()
        /** the preset asked for last and not loaded yet; read and written under this object's lock */
        var next: Int? = null
        /** this session's steps of the preset in use; the session's thread alone touches it */
        val history = History()
        /** when the edit buffer is to be read for a step (0: nothing to read), and whether something asked for here came before it */
        var due = 0L
        var asked = false
        /** the knob whose value the job just done sent, if it was one, and the one before it: a value more of the same is the same turn */
        var turning: Pair<Int, Int>? = null
        var turned: Pair<Int, Int>? = null
        /** when to look whether an "edited" preset is the stored one again (0: nothing to look at): put off while things move */
        var lookAt = 0L
        /** what ended a [long] job before its time: with the session ended by it, the user is to know */
        var cut: Exception? = null
        /** the job just done left the history as the edit buffer is: nothing of it is a step, and no reading is due */
        var settled = false
        /** a measurement is turning knobs (Measure.kt): nothing is a step until it lets go */
        var holding = false
    }

    /** the session that is wanted; one that is no longer this ends as soon as what it is doing is done */
    @Volatile private var live: Run? = null
    /** the thread of the last session begun, which may still be finishing after another is wanted */
    @Volatile private var worker: Thread? = null
    @Volatile private var gone = false  // this object was let go: nobody is left to connect for
    private val turn = Any()            // held to begin or end a session
    /** where the next thing to do is put; with no session it goes nowhere */
    private val jobs = Asked()
    private inner class Asked { operator fun plusAssign(job: (Session) -> Unit) { live?.let { awaited(it, job) } } }

    /** Something to do that the screen waits for: it says so until this and all others like it are done. */
    private fun awaited(run: Run, job: (Session) -> Unit) {
        synchronized(run.awaited) { run.awaited.incrementAndGet(); if (live === run) _state.update { it.copy(busy = true) } }
        run.jobs += { s ->
            try { job(s) } finally { synchronized(run.awaited) { if (run.awaited.decrementAndGet() == 0) _state.update { it.copy(busy = false) } } }
        }
    }

    /**
     * A value about to show: known to be on its way before the screen has it. Shown first, a reading of the unit that ended just
     * between the two put the old value back on the screen, with the new one on the unit.
     */
    internal var sendPauseMs = 0L       // more than 0 only in a test, to widen that moment
    internal var arrivalPauseMs = 0L    // the same, for the moment between another preset read and the screen being on it
    private fun coming(key: Pair<Int, Int>, value: Mp) { live?.latest?.set(key, value) }

    /**
     * A value moved on the screen: of those waiting for the same place only the last is sent. One for a block is of the preset the
     * hand was on ([on]: [visits], taken before that was looked at): with the screen on another by then, it is let go.
     */
    private fun send(key: Pair<Int, Int>, value: Mp, on: Int = visits, how: (Session, Mp) -> Unit) {
        if (sendPauseMs > 0) Thread.sleep(sendPauseMs)
        val run = live ?: return
        run.latest[key] = value
        val many = Grip.many        // as it is now: the unit takes the last values after the hands have let go
        run.jobs += job@{ s ->
            if (key.first >= 0 && on != visits) {
                // only this very value: one moved since, on the preset there now, has its own turn
                if (run.latest.computeIfPresent(key) { _, v -> if (v === value) null else v } == null) refresh(s)
                return@job
            }
            run.latest[key]?.let {
                // another knob, taken before the last one's rest was read: the last one's turn is a step of its own first
                val there = run.due == 0L || run.turned == null || run.turned == key || key.first < 0 || changing || many || step(run, s)
                // the unit is on another preset (a foot, while a hand turned): a value for a block of the last one is not for a block of this one
                if (!there || key.first >= 0 && s.noticed() && left(s)) { refresh(s); if (key.first >= 0 && on != visits) return@job }
                run.latest.remove(key)?.let { last -> how(s, last) }
            }
            // one whose value went with a later one before it is of the same turn: a finger is faster than the unit
            run.turning = key
        }
    }

    /** What the unit took and then did not show done is told on the screen; the session goes on. A lost link shows at what follows. */
    private fun saying(work: () -> Unit) = try { work() } catch (e: ProtocolException) { _state.update { it.copy(message = why(e)) } }

    /** True while another preset is on its way: what the screen still shows is the last one, and an edit of it would land in the next. */
    private val changing get() = _state.value.target >= 0
    private fun edit(job: (Session) -> Unit) { if (!changing) jobs += job }
    /** An [edit] of a block, a slot or a snapshot of the preset on the screen: done only if the unit is still on it when its turn comes ([still]). */
    private fun here(job: (Session) -> Unit) { val on = visits; edit { s -> if (still(s, on)) job(s) } }

    /**
     * Something long, or asked for in a window of its own that was open meanwhile: [begin] puts it on the screen and [end]
     * takes it away, whatever became of it. With no unit connected it is not begun, and the user is told. Without [keepAlive]
     * it is only a reading: the user may leave it for a bridge.
     */
    private fun long(begin: (UiState) -> UiState = { it }, end: (UiState) -> UiState = { it }, keepAlive: Boolean = true, work: (Session) -> Unit) {
        val run = live
        if (run == null || _state.value.link != Link.Connected) return _state.update { it.copy(notice = getApplication<Application>().getString(R.string.not_connected)) }
        if (keepAlive) run.long.incrementAndGet()
        _state.update(begin)
        run.jobs += { s ->
            if (keepAlive) UnitWork.begin(getApplication())
            try { work(s) } catch (e: Exception) { if (keepAlive) run.cut = e; throw e } finally {
                if (keepAlive) run.long.decrementAndGet()
                _state.update { if (keepAlive || live === run) end(it) else it }       // a reading let go says nothing of the next session's
                if (keepAlive) UnitWork.end()
            }
        }
        if (live !== run) _state.update { it.idle() }        // the session ended just now: nobody is left to do it
    }

    /** the bridges this device was paired with, those announced on the network, and one a link asks to pair with */
    val bridges = Bridges(app)
    val bridgeFinder = BridgeFinder(app)
    val bridgeOffer = MutableStateFlow<Bridges.Bridge?>(null)
    /** the bridge the session goes through, or last went through; null with the cable */
    @Volatile var bridge: Bridges.Bridge? = null
        private set(b) {
            field = b
            // for the app started again after Android ended it: which one, never its code, which stays with the paired bridges
            val keep = { saved[BRIDGE] = bridge?.id?.takeIf { it.isNotEmpty() } }
            onMain(keep)
        }

    /** true while something else talks to the unit on USB in the session's place (a firmware run from RAM) */
    @Volatile private var lent = false

    /** how long lend() waits for the session to let the unit go */
    internal var lendWaitMs = 10_000L
    /** how long a unit that left the other device's USB is waited for there */
    internal var unitBackMs = RemoteControl.AWAY_MS

    /**
     * Ends the session and leaves the unit's USB alone until takeBack(). Waits for the session's thread: not for the main one.
     * Throws, with the reason in the user's words, when the session is still at work on the unit: nobody else may talk to it then.
     */
    fun lend() {
        lent = true
        val last = synchronized(turn) { live = null; worker }
        last?.join(lendWaitMs)
        if (last?.isAlive == true) {
            _state.update { ended(Link.NoUnit) }
            takeBack()
            throw RamRunException(getApplication<Application>().getString(R.string.unit_busy))
        }
        _state.update { UiState(link = Link.NoUnit, visits = it.visits).reading(it) }
    }

    fun takeBack() {
        lent = false
        givenAway = false
        connect()
    }

    /** Whether the unit is not to be asked of this app now: long work on it, or another computer's unit being edited here. */
    val occupied: Boolean get() = UnitWork.running.value > 0 || _state.value.working || bridge != null && _state.value.link.let { it == Link.Connected || it == Link.Connecting }

    /** What of this session keeps the remote control from being turned on: a unit that is not on this device's own USB. */
    val barsRemote: Blocked? get() = if (demo) Blocked.DEMO else if (bridge != null && _state.value.link.let { it == Link.Connected || it == Link.Connecting }) Blocked.ELSEWHERE else null

    /** whether this device's own remote control is served now: it then goes to nobody else's */
    @Volatile internal var serves: () -> Boolean = { false }

    /** [lend] for the remote control: out of a demonstration first, so the session that begins when the unit comes back is the real one's. */
    fun lendAway() { if (_state.value.demo) leaveDemo(); givenAway = true; lend() }

    /** from the moment another device asks for the unit until it is back here */
    @Volatile internal var givenAway = false
        private set

    /** No session may begin: there is one, this object is gone, or a firmware, or a device through the remote control, has the unit's USB (for a screen made again meanwhile, another's). */
    private val busy get() = live != null || lent || gone || UnitWork.firmware.value > 0 || UnitWork.away.value

    /** "Try again" on the screen: with no firmware on its way the unit is nobody else's, whatever became of who had it. */
    fun retry() {
        if (UnitWork.firmware.value == 0) lent = false
        demo = false
        connect()
    }

    /** The cable first; with no unit on this device's USB, the bridge that was in use, if any. */
    fun connect() {
        if (busy) return
        val unit = cable.find() ?: return bridge?.let(::connectBridge) ?: _state.update { it.copy(link = Link.NoUnit, error = cable.trouble ?: it.error) }
        bridge = null
        if (!unit.allowed) {
            _state.update { it.copy(link = Link.NeedsPermission) }
            return askPermission(unit)
        }
        start { unit.open() }
    }

    /** The system's own window; a test counts how often it is asked for. */
    internal var askPermission: (Cable.Plugged) -> Unit = { it.ask() }

    /** The unit on a computer's USB, through the bridge running there (core's Bridge.kt). Remembered once its code was proved. */
    fun connectBridge(b: Bridges.Bridge) = connectBridge(b, until = 0)
    private fun connectBridge(b: Bridges.Bridge, until: Long) {
        if (busy) return
        // two devices that point at each other would never end
        if (serves()) return _state.update { it.copy(link = Link.NoUnit, error = getApplication<Application>().getString(R.string.net_serving)) }
        demo = false
        bridge = b
        start(until) { val run = live; bridges.open(b, deviceName) { run != null && live === run }.also(::askBridge) }
    }

    /**
     * The bridge a link asked for ([bridgeOffer]), accepted by the user, who was told what it ends: the demonstration, or the
     * session there is. False, and the question stays, while work that must not be cut is under way.
     */
    fun connectOffered(b: Bridges.Bridge): Boolean = synchronized(turn) {
        val run = live
        if (gone || UnitWork.running.value > 0 || serves()) return false
        // as with "Try again": with no firmware on its way the unit is nobody else's, whatever became of who had it
        if (lent) { if (UnitWork.firmware.value > 0) return false; lent = false }
        if (run != null) {
            if (run.long.get() > 0 || run.awaited.get() > 0 || _state.value.working) return false
            demo = false
            live = null
            _state.update { ended(Link.NoUnit) }
        }
        bridgeOffer.value = null
        connectBridge(b)
        true
    }

    /** The bridge a firmware install goes through: the one in use, unless an HX Stomp (running or in update mode) is on this device's own USB. */
    fun installBridge(): Bridges.Bridge? = bridge?.takeIf { !cable.any(listOf(RamRun.UNIT, RamRun.UNIT_XL, RamRun.DFU)) }

    /** Whether the unit is reached through the ESP32 board (bridge/esp32) and by nothing better: it carries the editor's channel alone, no sound and no firmware. */
    val onBoard: Boolean get() = isBoard(lastBridge?.bridgeVersion) && installBridge() != null

    /** A paired bridge no longer known: with no session through it, "Try again" does not look for it either. */
    fun forgetBridge(b: Bridges.Bridge) {
        bridges.forget(b)
        if (live == null && bridge?.code == b.code) bridge = null
    }

    /** Leaves the bridge, which is then free for another device. */
    fun leaveBridge() {
        if (bridge == null) return
        bridge = null
        disconnect(Link.NoUnit)
    }

    /** true from "Try without a unit" until the demonstration is left */
    @Volatile private var demo = false

    /**
     * A session with a unit that is none (Demo.kt): the app as it is with an HX Stomp, for whoever wants to see it first.
     * What is changed there lasts until the demonstration is left.
     */
    fun connectDemo() {
        if (busy) return
        bridge = null
        demo = true
        val unit = Demo.unit(catalog, settingDefs)
        Demo.more(unit)
        demoUnit = unit
        Demo.copies(kept)
        start { unit.also { it.again() } }
    }

    /** Out of the demonstration, to the screen that waits for a unit; a unit on the cable is then looked for. */
    fun leaveDemo() {
        if (!demo) return
        demo = false
        disconnect(Link.NoUnit)
        if (cable.find() != null) connect()
    }

    /** the copy the last drop of edits made */
    @Volatile internal var keptEdits: java.io.File? = null

    /**
     * The open preset's edits not saved, kept as a copy: every way this app has of dropping them comes here first. Null: there
     * were none. With the mark off nothing is asked of the unit; with it on, the edit buffer is read and compared with the one
     * the app holds from when the unit last called it not edited, and only where that tells nothing, or no edit was seen (a
     * snapshot recalled), is it compared with the slot. [sure]: the caller looked already. On the session's thread.
     */
    internal fun keepOpenEdits(s: Session, sure: Boolean = false): java.io.File? {
        val st = _state.value
        keptEdits = null
        if (!sure && !st.modified) return null
        val read = s.preset()
        val doc = read.encode()
        if (!sure) {
            if (asLoaded?.encode()?.contentEquals(doc) == true) return null
            val seen = touched || live?.history?.let { it.canUndo || it.canRedo } == true
            if ((!seen || asLoaded == null) && onlyRecalled(s, read = read)) return null
        }
        return kept.edits(st.preset, st.name, doc).also { keptEdits = it }
    }

    /** What a notice adds when edits were dropped and kept; empty when none were. [was]: the screen before the drop. */
    private fun keptNote(was: UiState, copy: java.io.File?): String {
        val app = getApplication<Application>()
        if (copy == null) return ""
        return "\n\n" + app.getString(R.string.kept_edits_note, was.name) + if (was.editsHidden) " " + app.getString(R.string.kept_edits_45) else ""
    }

    private var dropping: (() -> Unit)? = null

    /** The answer to [UiState.dropAsk]. */
    fun answerDrop(go: Boolean) {
        val then = dropping
        dropping = null
        _state.update { it.copy(dropAsk = false) }
        if (go) then?.invoke()
    }

    /** A preset put into the edit buffer by [put], asked about first where edits of snapshots 4 to 9 would be dropped. */
    private fun opening(s: Session, put: (Session) -> String): String {
        val app = getApplication<Application>()
        fun now(s: Session): String {
            val was = _state.value
            keptEdits = null
            val said = put(s)
            return said + keptNote(was, keptEdits)
        }
        // a snapshot recalled lights the mark too, and is nothing to ask about
        val history = live?.history
        if (!_state.value.editsHidden || history?.canUndo != true && history?.canRedo != true && !touched && onlyRecalled(s)) return now(s)
        dropping = {
            jobs += { s ->
                val said = try { now(s) } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
                _state.update { it.copy(notice = said, selected = 0, end = 0) }
                refresh(s)
            }
        }
        _state.update { it.copy(dropAsk = true) }
        return ""
    }

    /**
     * The unit given to an install or a trial of a firmware, which restarts it: the edits not saved are kept first, before the
     * first step. A unit that does not answer is let be, so that it can still be recovered; a copy that cannot be written ends it.
     */
    fun lendForFirmware() {
        val run = live
        if (run != null && _state.value.modified) {
            val done = java.util.concurrent.CountDownLatch(1)
            var refused: ProtocolException? = null
            run.jobs += { s ->
                try { keepOpenEdits(s) } catch (e: ProtocolException) { if (e.limit == ProtocolException.Limit.NO_COPY) refused = e } catch (_: RefusedException) {
                } finally { done.countDown() }
            }
            done.await(lendWaitMs, java.util.concurrent.TimeUnit.MILLISECONDS)
            refused?.let { throw RamRunException(why(it)) }
        }
        lend()
    }

    /** what was replaced or erased from this device, kept: every session of this app asks it before it writes ([Session.keeper]) */
    internal val kept: Kept = Kept(app, { demo }) { _state.update { it.copy(noCopy = true) } }

    /** The answer to "no copy could be made": written without one the next time it is asked, this once; or not. */
    fun allowNoCopy(yes: Boolean) { if (yes) kept.allow() else kept.forgetRefused(); _state.update { it.copy(noCopy = false) } }

    internal fun keptCopies(): List<Kept.Copy> = kept.list()
    /** Not while one is on its way back: it is read when its turn comes. */
    internal fun deleteKept(copies: List<Kept.Copy>) { if (_state.value.puttingBack) return; kept.delete(copies); _state.update { it.copy(keptChanged = it.keptChanged + 1) } }

    /**
     * A kept copy back into the unit: a preset or a preset's edits into the position [to], an IR into the slot [to], counted
     * from 1. It is written the way anything is, so what is there is kept in turn; the open preset's edits not saved, which a
     * write into a position drops, are kept too.
     */
    internal fun putBack(copy: Kept.Copy, to: Int) {
        val app = getApplication<Application>()
        if (changing || unknownFirmware()) return
        long({ it.copy(restoring = true, puttingBack = true, selected = 0, end = 0) }, { it.copy(restoring = false, puttingBack = false, keptChanged = it.keptChanged + 1) }) { s ->
            val said = try {
                val bytes = copy.file.readBytes()
                val name = AssistantStore.plain(copy.name, if (copy.ir) IR_NAME_MAX else AssistantStore.PRESET_NAME)
                if (copy.ir) {
                    val samples = Kept.samples(bytes) ?: throw java.io.IOException(app.getString(R.string.why_file))
                    if (putIr(s, to - 1, name.ifEmpty { "IR" }, samples)) app.getString(R.string.kept_done_ir, copy.name, to) else app.getString(R.string.kept_already_ir, to)
                } else {
                    val preset = Preset.decode(bytes)
                    _state.value.runs.require(preset)
                    val arrived = putPreset(s, to, name.ifEmpty { "Preset" }, bytes)
                    app.getString(if (arrived) R.string.kept_done else R.string.kept_unsure, copy.name, "%03d".format(to))
                }
            } catch (e: Exception) {
                if (e is ProtocolException && (e.limit == ProtocolException.Limit.SILENT || e.limit == ProtocolException.Limit.GONE)) throw e
                app.getString(R.string.kept_failed, why(e))
            }
            _state.update { it.copy(notice = said) }
        }
    }

    /** [samples] into the IR slot [slot] (from 0) under [name]; false: it held that already and nothing was written. */
    internal fun putIr(s: Session, slot: Int, name: String, samples: ByteArray): Boolean {
        val there = s.irsRead() ?: throw ProtocolException("the unit did not give its User IR list")
        val old = there.firstOrNull { it.slot == slot }
        if (old != null && old.name.trim() == name && s.irSum(slot) == s.irSumOf(samples)) return false
        try {
            if (old != null) s.deleteIr(slot)
            s.sendIr(slot, name, samples)
            if (s.irSum(slot) != s.irSumOf(samples)) throw ProtocolException("the unit holds something else in slot ${slot + 1}")
        } finally { s.irsRead()?.let(::irsSeen) }
        return true
    }

    /** How a session is made over a link; a test gives one that does not wait on a unit that is none. */
    internal var newSession: (br.app.hxpad.core.Link) -> Session = { Session(it) }

    /** A session over whatever link is given: what a test connects its fake unit with. */
    internal fun connectTo(open: () -> br.app.hxpad.core.Link) {
        if (busy) return
        bridge = null
        start(open = open)
    }

    /** how long a session must have gone well for a silence to be tried again by itself */
    internal var steadyMs = 10_000L

    private fun start(until: Long = 0, unitBack: Boolean = false, open: () -> br.app.hxpad.core.Link) {
        synchronized(turn) {
            if (busy) return
            val run = Run(until, unitBack)
            val before = worker
            live = run
            // what the window says of a bridge is of that one alone
            _state.update { it.idle().copy(link = Link.Connecting, error = if (unitBack) getApplication<Application>().getString(R.string.net_unit_back) else "", bridgeUpdate = it.bridgeUpdate?.takeIf { u -> u.step == BridgeUpdate.Step.WORKING || u.bridge == bridge }) }
            worker = thread(name = "hx") {
                // the session before this one may still be at something: the unit takes one at a time
                before?.join()
                if (until > 0) Thread.sleep(AGAIN_WAIT_MS)
                serve(run, open)
            }
        }
    }

    /** A session from its first question to its end, on its own thread. */
    private fun serve(run: Run, open: () -> br.app.hxpad.core.Link) {
        var session: Session? = null
        var link: br.app.hxpad.core.Link? = null
        var since = 0L                      // when it was connected; 0 before that
        var again = 0L                      // until when it is to be opened again by itself; 0: not
        var unitBack = false                // and that is for a unit that left the other device
        try {
            if (live !== run) return
            extras = true; touched = false; clean = null; asLoaded = null; asStored = null; lastRead = null
            meter.reset()
            link = open()
            session = newSession(link).also { kept.newSession(); it.keeper = kept }
            opened = null; openedHxb = null      // the list of a backup was of the session before, and so what it would write
            val s = session
            // what the unit runs, before anything of it is shown: its catalogs depend on it
            val unit = s.running()
            val built = unit.build
            firmwareSays = built?.let { "HXtra build: " + it.features.joinToString(" ") }
            extras(s, unit.extras)
            val runs = unit.firmware
            use(runs)
            if (!runs.known) {
                firmwareSays = (firmwareSays ?: if (extras) "HXtra" else "stock") + ", unknown version ${runs.versionText} ${runs.device}"
                ErrorReports.unit = firmwareSays!!
                _state.update { it.copy(notice = getApplication<Application>().getString(R.string.firmware_unknown, runs.versionText.ifEmpty { "?" }, runs.device.ifEmpty { "?" })) }
            }
            refresh(s)
            _state.update { it.copy(firmware = built) }
            val names = s.presetNames()
            _state.update { it.copy(link = Link.Connected, error = "", names = names, demo = demo) }
            since = System.currentTimeMillis()
            runCatching { seeIrs(s) }
            // a unit may already call the preset edited, with nothing to hear or ask that would have it compared
            lookLater(run)
            if (!demo) lookForUnfinishedMove(s)      // a made-up unit has no presets of anybody's
            if (visible) meter.start()
            if (!demo) measure.recover()      // a measurement the app was killed in
            while (live === run) {
                // held by the system for some seconds (another app in front, the screen off): the unit has ended this session
                if (s.hushed && !demo) throw ProtocolException("the app was held, and the unit ended the session", ProtocolException.Limit.SILENT)
                val job = run.jobs.poll()
                if (job != null) try { job(s); wished(s) } catch (e: RefusedException) {
                    // the unit said no (a full DSP, a wrong value): the session goes on, the screen shows what the unit holds
                    _state.update { it.copy(message = why(e), moving = 0) }
                    runCatching { refresh(s) }
                } catch (e: br.app.hxpad.core.NotTakenException) {
                    // the unit dropped a whole preset it had said yes to, twice: the session goes on, and the user is told
                    _state.update { it.copy(message = why(e), moving = 0) }
                    runCatching { refresh(s) }
                } catch (e: ProtocolException) {
                    // the unit is there, and this one thing was not done: a question it did not answer, a foot on a switch in the middle of a save
                    if (!e.goesOn) throw e
                    _state.update { it.copy(message = why(e), moving = 0) }
                    runCatching { refresh(s) }
                } catch (e: br.app.hxpad.core.NotAppliedException) {
                    // the unit said yes and kept the preset it had: the screen goes back to that one, and the user is told
                    _state.update { it.copy(message = why(e), moving = 0) }
                    runCatching { refresh(s) }
                }
                // a write that could not keep a snapshot's own values: said beside what the job itself had to say
                if (job != null && s.laterLost()) laterLost()
                if (job != null) { calm.asked(); if (run.settled) run.settled = false else { run.asked = true; if (run.turning != null && run.turning == run.turned) run.due = 0L; read(run); edited() }; run.turned = run.turning; run.turning = null; lookLater(run) }
                else if (run.due != 0L && System.currentTimeMillis() >= run.due) { if (Grip.on) { run.due = 0L; read(run) } else step(run, s) }      // what was being turned has come to rest
                else if (news(s, run)) {
                    val before = reads; refresh(s, light = true)
                    val changed = reads != before && !sameAsLast
                    calm.read(changed)
                    if (changed) run.due = 0L       // a knob of the unit's own still being turned: its whole turn is a step, as of one turned here
                    read(run)
                    lookLater(run)
                }
                else if (run.lookAt != 0L && System.currentTimeMillis() >= run.lookAt && run.due == 0L && !calm.owed && !Grip.on) { run.lookAt = 0L; asStored(run, s) }
                else if (!visible) continue                                                   // nobody looks: the knob and the levels wait
                else if (System.currentTimeMillis() - volumeRead > if (metersSeen) 700 else 2000) volume(s)             // the knob tells nobody when it turns
                else if (extras && System.currentTimeMillis() - extrasRead > if (metersSeen) 120 else 1000) extras(s)             // the knob tells nobody when it turns
            }
        } catch (e: Exception) {
            val pulled = (e as? ProtocolException)?.limit == ProtocolException.Limit.GONE
            val said = if (pulled) "" else bridges.said(e, bridge) ?: why(e)
            // work that was cut is told, also when the session comes back by itself; a restore or a move has already said where it stopped
            if (run.cut === e) _state.update { if (it.notice.isEmpty() && it.backupResult.isEmpty()) it.copy(notice = getApplication<Application>().getString(R.string.cut_off)) else it }
            if (session?.laterLost() == true) laterLost()
            val held = !pulled && since > 0 && session?.hushed == true
            val wanted = synchronized(turn) {
                if (live !== run) return@synchronized false
                live = null
                // one answer that did not come (the Wi-Fi held for some seconds, a phone out of a pocket): the user's own Try again is
                // done for him, once. A unit that is silent again so soon is told, as is one that never connected
                val now = System.currentTimeMillis()
                val silent = (e as? ProtocolException)?.limit == ProtocolException.Limit.SILENT
                if (held || since > 0 && now - since > steadyMs && silent) again = now + AGAIN_MS
                // on the way back: the network may take a while, and the bridge may not have noticed yet that the last session is over
                else if (since == 0L && now < run.until && (silent || (e as? BridgeException)?.reason in COMING_BACK)) again = run.until
                // the unit left the other device's USB: a cable, or a stage's power that blinked. That one keeps the way open for as long
                else if (since > 0 && (e as? BridgeException)?.reason == BridgeException.Reason.UNIT_GONE) { again = now + unitBackMs; unitBack = true }
                else if (since == 0L && run.unitBack && now < run.until && (e as? BridgeException)?.reason == BridgeException.Reason.NO_UNIT) again = run.until
                if (again > 0 && since == 0L) unitBack = run.unitBack
                if (again > 0) { _state.update { it.idle().copy(link = Link.Connecting, error = if (unitBack) getApplication<Application>().getString(R.string.net_unit_back) else "") }; return@synchronized false }
                // a session through a bridge that ends by the unit or the network going away is the cable pulled
                _state.update { if (pulled) ended(Link.NoUnit) else if (bridges.gone(e) && it.link == Link.Connected) ended(Link.NoUnit).copy(error = said) else it.idle().copy(link = Link.Failed, error = said) }
                true
            }
            // the app and the bridge do not understand each other: whichever is old, its update is put in front of the user
            if (wanted) when ((e as? BridgeException)?.reason) {
                BridgeException.Reason.BRIDGE_OLD -> _state.update { if (it.bridgeUpdate?.needed == true && it.bridgeUpdate.step != BridgeUpdate.Step.OFFER) it else it.copy(bridgeUpdate = BridgeUpdate("", "", needed = true, bridge = bridge)) }
                BridgeException.Reason.APP_OLD -> checkUpdate(needed = true)
                else -> Unit
            }
            // a cable that fails with the unit still on it is opened again without a word to the user, but the maker is to know.
            // An app the system held is no failure
            if (again > 0 && !held && bridge == null && !demo) ErrorReports.background(e)
            // a cable pulled is not news; anything else that ends the session is
            if (wanted && !pulled && e !is java.io.IOException) ErrorReports.background(e)
        } finally {
            synchronized(turn) { if (live === run) live = null }
            _state.update { it.idle() }
            meter.stop(); load.value = -1
            runCatching { session?.close() }
            if (session == null) runCatching { link?.close() }      // a link whose session never opened: a bridge would stay taken
            if (again > 0) start(again, unitBack, open)
        }
    }

    /**
     * Whether the edit buffer is to be read now for something that changed on the unit. While [calm] waits the reading is owed, and
     * the levels and the knob go on being asked for. Another preset is never the same reading again and is read at once: where the
     * unit is, is asked only when it said something, for over a bridge every question takes its time.
     */
    private fun news(s: Session, run: Run): Boolean {
        // with HXtra's banks, also what came while a command waited: another reading may not tell it from a recall
        val said = s.notifications(150).isNotEmpty() || s.banks != null && s.unread().isNotEmpty()
        if (!said && !calm.owed) return false
        // something waits to be done here, a knob being turned most of all: what was said is read after it, but for another preset,
        // where what waits was meant for a block of the last one
        if (run.jobs.isNotEmpty()) {
            if (said && left(s)) return true
            if (said) calm.owed = true
            return false
        }
        if (!calm.waits() || said && s.current().preset != _state.value.preset) return true
        calm.owed = true
        return false
    }

    /** Whether the unit went to another preset by itself, and the screen does not know yet. */
    private fun left(s: Session) = !changing && s.current().preset != _state.value.preset

    /** How long after the last thing done the edit buffer is read for a step: a knob dragged is one step, not one a value. */
    internal var stepPauseMs = 700L

    private fun lookLater(run: Run) { run.lookAt = System.currentTimeMillis() + stepPauseMs }

    /** Said by a job that asks nothing of the unit but what it holds: the preset is as it was, and Save stays as it is. */
    private fun onlyRead() { live?.settled = true }

    /** Something was asked of the unit: what was found to be as stored may not be any more, and is marked until looked at again. */
    private fun edited() {
        lastRead = null
        if (asStored != null) { asStored = null; _state.update { it.copy(modified = true) } }
    }

    /**
     * The unit calls a preset edited after any footswitch, also one pressed twice, or a snapshot gone to and back. Once things are
     * still it is compared with its slot, as the question on leaving does ([onlyRecalled]), and the mark goes off when nothing a
     * player sets differs. Not while a snapshot after the third plays, where a read is heard and no document shows its edits.
     */
    private fun asStored(run: Run, s: Session) {
        val st = _state.value
        if (!st.modified || touched || changing || run.holding || st.link != Link.Connected) return
        // with snapshots after the third in the preset, an edit made here may be in one of them, which no document shows: only what a foot
        // did (no step, or one the unit was followed into) is taken back
        if (s.banks != null && s.snapBanks().let { it == null || it.other || it.more && run.history.askedHere }) return
        val raw = s.currentRaw()
        if (raw[108]?.long?.toInt() != st.preset) return
        // the one a step or the screen just read, when nothing has been asked or heard since: no reading more
        val read = lastRead ?: s.preset()
        if (!onlyRecalled(s, kept = true, read = read)) return
        val found = read.encode() to (s.banks?.current ?: raw[92]?.long?.toInt() ?: read.snapshot)
        // something asked meanwhile is on the screen already, and not yet on the unit
        _state.update { if (run.jobs.isNotEmpty() || run.latest.isNotEmpty() || it.preset != st.preset || it.target >= 0) it.also { lookLater(run) } else { asStored = found; it.copy(modified = false) } }
    }

    private fun read(run: Run) { if (run.due == 0L) run.due = System.currentTimeMillis() + stepPauseMs }

    /** The edit buffer read now: what differs from the last reading is a step to undo. False, and nothing is a step, where the unit is on another preset: that is to be read. */
    private fun step(run: Run, s: Session): Boolean {
        val asked = run.asked
        run.due = 0L; run.asked = false
        if (run.holding) return true
        val raw = s.currentRaw()
        if (raw[108]?.long?.toInt() != _state.value.preset) { calm.owed = true; return false }      // another preset: the screen's next reading starts over
        // which snapshot plays is asked once, and again after a reading: a foot may come between any two questions
        val banks = if (s.banks != null) s.snapBanks() else null
        val at = banks?.current ?: raw[92]?.long?.toInt()
        fun left(now: Int?, light: Boolean) = crossed(run, now, asked).also { if (it) { refresh(s, light = light); steps(run) } }
        if (left(at, light = true)) return true
        // the second bank plays: no read (see refresh); the preset the screen follows is what is heard
        if (banks?.other == true) { shown?.let { run.history.see(banks.current, it, onUnit = !asked, mark = put) }; steps(run); return true }
        val held = s.preset()
        lastRead = held
        // the reading took with it what the unit said of the snapshot it went to: that one is read, not followed
        if (banks != null && left(s.snapBanks()?.current, light = false)) return true
        run.history.see(at ?: held.snapshot, held, onUnit = !asked, mark = put)
        steps(run)
        return true
    }

    /**
     * The unit went to a snapshot of another bank with a foot while a change made in the one before was not a step yet: it
     * becomes one now, as that snapshot was last heard, and is not taken for the other's. True when that is so.
     */
    private fun crossed(run: Run, to: Int?, asked: Boolean): Boolean {
        val h = run.history
        if (to == null || !h.crosses(to)) return false
        shown?.let { p -> h.see(h.at, p, onUnit = !asked, mark = put) }
        return true
    }

    /** Snapshots 4 to 9 may have values that are not theirs: said once, beside what there is to say. */
    private fun laterLost() = getApplication<Application>().getString(R.string.later_values_lost).let { l -> _state.update { if (l in it.notice) it else it.copy(notice = if (it.notice.isEmpty()) l else it.notice + "\n\n" + l) } }

    private fun steps(run: Run) = _state.update { it.copy(canUndo = run.history.canUndo, canRedo = run.history.canRedo) }

    /** What is still waiting to be a step becomes one, before something that is not an edit takes the edit buffer elsewhere. */
    private fun flush(s: Session) { live?.let { if (it.due != 0L) step(it, s) } }

    /**
     * For the assistant (AssistantTools.kt): [then] runs on the session's thread after everything asked so far. With [step],
     * what was changed until then becomes an undo step of its own at once, not after [stepPauseMs]. False with no session.
     */
    internal fun afterAsked(step: Boolean, then: () -> Unit): Boolean {
        val run = live ?: return false
        run.jobs += { s -> if (step) flush(s); run.settled = true; then() }
        return true
    }

    /**
     * For the assistant: [work] on the session's thread, after what was asked before, and its result here. A [writes] one is
     * long work (the unit is kept, the app is not ended under it). Throws what [work] threw, or [NoSession] when there is no
     * session, it ended first, or it did not get to it in [ms]: then it does not run later either. With [at], it is done only in
     * that very session and while its preset was not left, else [Elsewhere].
     */
    internal fun <T> onSession(writes: Boolean, ms: Long, at: Visit? = null, work: (Session) -> T): T {
        val run = live ?: throw if (at == null) NoSession() else Elsewhere()
        if (at != null && at.run !== run) throw Elsewhere()
        val done = java.util.concurrent.CountDownLatch(1)
        val begun = java.util.concurrent.atomic.AtomicBoolean(false)      // by the job, or by giving up: whoever is first
        var out: Result<T>? = null
        if (writes) run.long.incrementAndGet()
        run.jobs += { s ->
            var ran = false
            try {
                if (begun.compareAndSet(false, true)) {
                    ran = true
                    flush(s)
                    if (at != null && !stillAt(at)) throw Elsewhere()
                    // a read makes no undo step of its own; what a write changes in the preset is one, as for any job
                    if (!writes) run.settled = true
                    if (writes) UnitWork.begin(getApplication())
                    try { out = Result.success(work(s)) } finally { if (writes) UnitWork.end() }
                }
            } catch (e: Exception) {
                out = Result.failure(e)
                // a unit that stopped answering ends the session, as for any work; a refusal is only the asker's matter
                if (e is ProtocolException && !e.goesOn) { if (writes) run.cut = e; throw e }
                if (e is RefusedException && ran) runCatching { refresh(s) }
            } finally {
                if (writes) run.long.decrementAndGet()
                done.countDown()
            }
        }
        val until = System.currentTimeMillis() + ms
        while (!done.await(50, java.util.concurrent.TimeUnit.MILLISECONDS)) {
            val gone = live !== run
            if ((gone || System.currentTimeMillis() > until) && begun.compareAndSet(false, true)) throw NoSession()
            // begun and the session over: it ends by itself, with its own failure
            if (System.currentTimeMillis() > until + ms) throw NoSession(begun = true)
        }
        return (out ?: throw NoSession(begun = true)).getOrThrow()
    }

    /** No session with the unit to do it on, or none left; [begun]: it ended with the work under way, else nothing of it was done. */
    internal class NoSession(val begun: Boolean = false) : Exception("The session with the unit ended.")

    /** What was asked was asked in another session, or of a preset that was left since, even if the same number is open again. */
    internal class Elsewhere : Exception("The session ended or the preset was left.")

    /** One stay on a preset, in one session: what is asked of the person about it holds while it lasts. */
    internal class Visit(internal val run: Any, internal val number: Int)
    internal fun visit(): Visit? = live?.let { Visit(it, visits) }
    internal fun stillAt(v: Visit) = live === v.run && visits == v.number
    internal fun sameSession(v: Visit) = live === v.run

    /** From here until [releaseSteps], nothing changed is a step to undo: a measurement's tries are not the person's edits. */
    internal fun holdSteps() { live?.let { run -> run.jobs += { s -> flush(s); run.holding = true; run.settled = true } } }

    /** The end of [holdSteps]. With [record], what differs from before it is one step; without, it is taken as how things are. */
    internal fun releaseSteps(record: Boolean = true) {
        val run = live ?: return
        run.jobs += job@{ s ->
            if (!run.holding) return@job
            run.holding = false; run.settled = true
            if (record) { run.asked = true; step(run, s) }
            else { run.due = 0L; run.asked = false; s.preset().let { run.history.rebase(it.snapshot, it) } }
        }
    }

    /** What is said on the screen, taken off it so that what the next thing asked says can be told apart; [giveBack] puts it back. */
    internal fun takeSaid(): Pair<String, String> {
        var was = "" to ""
        _state.update { was = it.message to it.notice; it.copy(message = "", notice = "") }
        return was
    }
    internal fun giveBack(was: Pair<String, String>) = _state.update { it.copy(message = it.message.ifEmpty { was.first }, notice = it.notice.ifEmpty { was.second }) }

    /** One step back, or forward again: the whole preset as it was then is written to the edit buffer. Nothing is saved. */
    fun undo() = travel(back = true)
    fun redo() = travel(back = false)

    private fun travel(back: Boolean) {
        val on = visits
        edit { s ->
            val run = live ?: return@edit
            if (!still(s, on)) return@edit
            step(run, s)      // what was done since the last reading, here or on the unit, is a step of its own first: nothing is lost unseen
            val h = run.history
            val to = (if (back) h.undo() else h.redo()) ?: return@edit
            _state.update { it.copy(wish = null) }      // two lines asked for are not written over what comes back
            // the unit did not take the step: that is said, and the ones behind it are not kept waiting for it
            fun refused() { if (h.pass(back)) getApplication<Application>().getString(if (back) R.string.undo_passed else R.string.redo_passed).let { m -> _state.update { it.copy(message = it.message + "\n\n" + m) } } }
            try { saying {
                val banks = if (s.banks != null) s.snapBanks() else null
                val second = to.snapshot >= 3
                if (second && banks?.has(to.snapshot) != true) { h.clear(); return@saying }      // the snapshot it was made in is no more
                // made in the other bank, or in another snapshot of the second: back there first, or it would go over what plays now
                if (banks != null && second != banks.other || second && banks!!.current != to.snapshot) {
                    s.selectSnapshot(to.snapshot)
                    shown = s.preset(asPlayed = true).also { h.rebase(to.snapshot, it) }
                }
                val bank = if (second) s.banks else null
                // the preset its snapshots 4 to 9 go by, and its own edits over that. An older HXtra takes no preset over one that has
                // a block under another: then from where this began, with the edits whole and those snapshots' values not sure
                fun overBase(base: Preset) { val began = s.preset(); try { s.write(base, whole = true); s.write(to.preset.withoutOwnKeys()) } catch (e: br.app.hxpad.core.NotAppliedException) {
                    s.write(began.withoutOwnKeys(), whole = true); s.write(to.preset, back = true)
                    laterLost()
                } }
                fun go() = if (bank == null) { to.base?.let(::overBase) ?: s.write(to.preset, back = true); s.preset() } else secondBankTo(s, to.preset.withoutOwnKeys())
                val turns = _state.value.let { it.rowChoices.isNotEmpty() && it.rows != to.preset.rows }
                val held = if (turns) rowsTo(to.preset.rows) { go() } ?: return@saying refused() else go()
                if (back) h.undone(to, held) else h.redone(to, held)
                if (bank != null) h.rebase(bank.current, held)
                // whose a Pan there is goes back with it: one that comes back may be the player's own
                @Suppress("UNCHECKED_CAST")
                ours = h.mark as? Set<Int> ?: emptySet(); oursOn = visits
                if (back && to.onUnit) _state.update { it.copy(notice = getApplication<Application>().getString(R.string.undone_unit)) }
            } } catch (e: Exception) {
                if (e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException && e !is br.app.hxpad.core.NotTakenException) throw e
                _state.update { it.copy(message = why(e)) }; refused()
            }
            refresh(s, light = true)
            steps(run)
        }
    }

    private fun disconnect(to: Link) = synchronized(turn) {
        live = null
        _state.update { ended(to) }
    }

    /** The screen with no session: nothing of the unit's, only how what was under way ended, for the user to read. */
    private fun ended(to: Link) = _state.value.let { UiState(link = to, visits = it.visits, notice = it.notice, backupResult = it.backupResult).reading(it) }
    /** With what [was] said of the user's firmware file, which is this device's and not the session's. */
    private fun UiState.reading(was: UiState) = copy(learned = was.learned, learning = was.learning, learnError = was.learnError)

    private val learned = Learned(app)
    /** true while a file is read, or what was read is forgotten: one at a time, whatever the screen shows; also the lock it changes under */
    private val learnBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    private fun learnBegins(show: (UiState) -> UiState): Boolean = synchronized(learnBusy) { learnBusy.compareAndSet(false, true).also { if (it) _state.update(show) } }
    private fun learnEnds(show: (UiState) -> UiState) = synchronized(learnBusy) { _state.update(show); learnBusy.set(false) }

    /** What is kept of the user's file, changed, and in use at once. */
    private fun rename(change: () -> Unit) = synchronized(naming) {
        change()
        its?.let(::nameFor)
        _state.update { it.copy(learned = learned.what) }
    }

    /**
     * The names of the unit's build read from its firmware file, which the user picks: off the main thread (the file is some
     * 45 MB), and in use at once. A file that cannot be read is said, and what was in use stays.
     */
    fun learn(uri: Uri) {
        if (!learnBegins { it.copy(learning = true, learnError = "") }) return
        val app = getApplication<Application>()
        thread(name = "learn") {
            var error = ""
            try {
                val read = learned.read(app.nameOf(uri)) { app.contentResolver.openInputStream(uri) ?: throw java.io.IOException(app.getString(R.string.why_file)) }
                rename { learned.keep(read) }
            } catch (e: OutOfMemoryError) { error = app.getString(R.string.learn_no_memory)
            } catch (e: Exception) { error = if (e is br.app.hxpad.core.CatalogException) app.getString(R.string.learn_not_firmware) else why(e)
            } finally { learnEnds { it.copy(learning = false, learnError = error) } }
        }
    }

    /** Back to the names the app ships. */
    fun forgetLearned() {
        if (!learnBegins { it.copy(learnError = "") }) return
        thread(name = "forget") { try { rename { learned.forget() } } finally { learnEnds { it } } }
    }

    /** The firmware file a unit was just given (an install from this app): its names are read without asking. */
    fun learnQuietly(uri: Uri) = learn(uri)

    /** the edit buffer as last read, and whether that reading was the same document as the one before; how many readings */
    private var lastDoc: ByteArray? = null
    @Volatile private var sameAsLast = false
    @Volatile private var reads = 0
    private val calm = Calm()

    @Volatile private var volumeRead = 0L
    @Volatile private var extrasRead = 0L
    /** the features the firmware named when the session opened, for an error report; null when it did not tell */
    @Volatile private var firmwareSays: String? = null
    /** false once the unit said it has no such command: a stock firmware is asked once */
    @Volatile private var extras = true
    /** the levels and the VOLUME are on the screen; behind another one they are asked for seldom, and the screen is not drawn again for them */
    @Volatile internal var metersSeen = true

    private fun extras(s: Session, told: Session.Extras? = s.extras()) {
        extrasRead = System.currentTimeMillis()
        val e = told ?: run { extras = false; ErrorReports.unit = firmwareSays ?: "no editor extras (stock, or a build without them)"; return }
        ErrorReports.unit = firmwareSays ?: "HXtra editor extras ${e.version}"
        if (e.input != null || e.output != null) meter.feed(e.input, e.output)
        load.value = e.load ?: -1
        if (_state.value.writesOwnSettings != e.writesOwnSettings) _state.update { it.copy(writesOwnSettings = e.writesOwnSettings) }
    }

    /** The VOLUME knob's level and what it controls: Global Settings the unit keeps outside its menu's store. */
    private fun volume(s: Session) {
        volumeRead = System.currentTimeMillis()
        if (live?.latest?.containsKey(-1 to VOLUME) == true) return
        val level = (s.global(VOLUME) as? Mp.F32)?.value ?: return
        // a customised firmware has a third choice, Off, in a setting of its own; the stock one then reads Phones. Line 6's
        // firmware is not asked for a setting it does not have, nor a build for one of a feature it said it lacks
        val runs = _state.value.runs
        val custom = if (runs.has(Firmware.VOLUME_OFF)) s.global(VOLUME_CONTROLS_CUSTOM)?.long?.toInt() else null
        val controls = custom ?: when (s.global(VOLUME_CONTROLS)?.long?.toInt()) { 1 -> 0; 2 -> 1; else -> -1 }
        val more = if (runs.has(Firmware.MORE_BLOCKS)) s.global(MORE_BLOCKS)?.long else null
        val tempo = if (live?.latest?.containsKey(-1 to TEMPO) == true) _state.value.tempo else (s.global(tempoSetting(s)) as? Mp.F32)?.value
        _state.update { it.copy(volume = level, volumeControls = controls, maxBlocks = if (more == 1L) 16 else 8, moreBlocks = more != null, tempo = tempo) }
    }

    fun setVolume(level: Float) {
        if (unknownFirmware()) return
        val v = level.coerceIn(0f, 1f)
        coming(-1 to VOLUME, Mp.F32(v))
        _state.update { it.copy(volume = v) }
        send(-1 to VOLUME, Mp.F32(v)) { s, last -> s.setGlobal(VOLUME, last) }
    }

    /**
     * Phones only (0), main outputs and phones (1), or nothing (2). A stock unit takes the first two over USB; one whose
     * firmware answers for its own settings takes all three, in the setting it keeps for this.
     */
    /**
     * The tempo in use from now on: the preset's, which a save keeps in it, or the one for every preset when the unit's Tempo
     * Select says Global.
     */
    private fun tempoSetting(s: Session): Int {
        val everywhere = s.global(TEMPO_SELECT)?.long == 2L
        if (_state.value.tempoGlobal != everywhere) _state.update { it.copy(tempoGlobal = everywhere) }
        return if (everywhere) TEMPO_GLOBAL else TEMPO
    }

    fun setTempo(bpm: Float) {
        if (changing) return
        if (unknownFirmware()) return
        val v = bpm.coerceIn(TapTempo.LOW, TapTempo.HIGH)
        coming(-1 to TEMPO, Mp.F32(v))
        _state.update { it.copy(tempo = v) }
        send(-1 to TEMPO, Mp.F32(v)) { s, last -> s.setGlobal(tempoSetting(s), last) }
    }

    fun setVolumeControls(choice: Int) {
        if (unknownFirmware()) return
        jobs += { s ->
            val own = (if (_state.value.runs.has(Firmware.VOLUME_OFF)) s.global(VOLUME_CONTROLS_CUSTOM) as? Mp.Int else null)?.takeIf { _state.value.writesOwnSettings }
            if (own != null) s.setGlobal(VOLUME_CONTROLS_CUSTOM, Mp.Int(choice.toLong(), own.format))
            else if (choice < 2) s.setGlobal(VOLUME_CONTROLS, Mp.Int(if (choice == 0) 1 else 2))
            volume(s)
        }
    }

    /** Reads everything from the unit into a zip at the place the user picked (the tablet's storage, Google Drive…). */
    fun backup(uri: Uri) = onceThere(uri) {
        long({ it.copy(backup = 0 to it.names.size, backupResult = "") }, { it.copy(backup = null) }) { s ->
            onlyRead()
            val app = getApplication<Application>()
            val made = isEmpty(uri)
            val result = try {
                val out = app.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(app.getString(R.string.why_file))
                val w = out.use { Backup.write(s, _state.value.names, BuildConfig.VERSION_NAME, it) { done, of -> _state.update { st -> st.copy(backup = done to of) } } }
                if (w.presetsMissed.isNotEmpty()) "${Backup.MISSED_PRESETS}\n" + (w.presetsMissed.map { "preset $it" } + w.missed.map { "IR $it" }).joinToString("\n")
                else if (w.missed.isEmpty()) "ok" else "ok\n" + w.missed.joinToString("\n")
            } catch (e: Exception) { if (made) delete(uri); bridges.said(e, bridge) ?: why(e) }
            _state.update { it.copy(backupResult = result) }
        }
    }

    fun clearBackupResult() = _state.update { it.copy(backupResult = "") }

    fun selectEnd(end: Int) = _state.update { it.copy(end = if (it.end == end) 0 else end, selected = 0, moving = 0) }

    /** A value of the input (grid cell 0) or of the output (cell 9), live. */
    fun setEndValue(end: Int, index: Int, value: Mp, of: Int = _state.value.preset) {
        val on = visits
        if (elsewhere(of)) return
        val cell = endCell(end)
        val now = _state.value.let { when (end) { IN -> it.input; OUT -> it.output; SPLIT -> it.split?.values; else -> it.merge?.values } }
        if (index !in now.orEmpty().indices) return
        coming((ENDS + cell) to index, value)
        _state.update { st ->
            fun List<Mp>.put() = with(index, value)
            when (end) {
                IN -> st.copy(modified = true, input = st.input.put())
                OUT -> st.copy(modified = true, output = st.output.put())
                SPLIT -> st.copy(modified = true, split = st.split?.let { it.copy(values = it.values.put()) })
                else -> st.copy(modified = true, merge = st.merge?.let { it.copy(values = it.values.put()) })
            }
        }
        send((ENDS + cell) to index, value, on) { s, last -> s.setValue(cell, index, last); played(s) { it.withPathValue(cell, index, last) }; rerouted() }
    }

    private fun List<Mp>.with(index: Int, value: Mp) = if (index in indices) toMutableList().also { it[index] = value } else this

    /** An edit from a screen that was drawn for the preset [of]: with another there now, or on its way, it is nobody's. */
    private fun elsewhere(of: Int) = changing || of != _state.value.preset

    private val visits get() = _state.value.visits

    /**
     * Whether the unit is still on the preset the user saw ([on]: [visits] then). It may have left it by a footswitch a moment ago,
     * and the preset there now is another's to write over: the screen goes there, and the user is told nothing was done.
     */
    private fun still(s: Session, on: Int): Boolean {
        if (on == visits && s.current().preset == _state.value.preset) return true
        refresh(s)
        editElsewhere()
        return false
    }

    /** What was open, or asked for, was about a preset the unit has left: it was not done, and the user is told. */
    fun editElsewhere() = _state.update { it.copy(notice = getApplication<Application>().getString(R.string.edit_elsewhere)) }

    /** What was asked while the unit was on another preset was not done, and the user is told. */
    fun presetChanged() = _state.update { it.copy(notice = getApplication<Application>().getString(R.string.preset_changed)) }

    /**
     * The screen as the unit is now. A knob turned meanwhile stays where the finger has it: its value is still on its way, and
     * the unit's answer is from before. On another preset ([renumbered]: the same one under another number, after a save) what
     * was waiting belongs to the one that is gone, and is let go.
     */
    private fun refresh(s: Session, renumbered: Boolean = false, /** after a value, an on and off or another snapshot: nothing else can have changed */ light: Boolean = false) {
        val raw = s.currentRaw()
        val number = raw[108]?.long?.toInt() ?: 0
        // HXtra's second snapshot bank: while one of its snapshots plays, a read of the edit buffer is heard (the unit recalls
        // the first bank and comes back) and takes its time. The unit says every value and every on and off that changes, a
        // snapshot's own included, so after those the preset on the screen follows what it said and is not read again. What
        // may have changed more (a block put, moved or taken out, here or on the unit) is read, as the snapshot plays it.
        val banks = if (s.banks != null) s.snapBanks() else null
        var said = if (s.banks != null) s.said() else emptyList()
        // a foot between two questions: the unit already answers with the other snapshot, and what it says of it is still on its way
        if (light && banks?.other == true && banks.current != heardIn) for (n in 1..6) {
            if (said.any { it.map?.get(0x69)?.long == 0x2eL }) break
            if (s.notifications(150).isEmpty()) break
            said = said + s.said()
        }
        val held = shown
        val follows = light && held != null && banks?.other == true && number == _state.value.preset && _state.value.link == Link.Connected && !renumbered &&
            said.all { it.map?.get(0x69)?.long?.toInt() in FOLLOWED }
        // a snapshot of another bank came by itself: what was changed in the one left is a step of that one ([crossed])
        val now = banks?.current ?: raw[92]?.long?.toInt()
        val left = live?.takeIf { banks != null && number == _state.value.preset && !renumbered && crossed(it, now, it.asked) }
        val preset = if (follows) held!!.following(said) else s.preset(asPlayed = true)
        shown = preset
        lastRead = preset.takeUnless { follows }
        if (left != null) { left.history.rebase(now!!, preset); left.asked = false }
        val doc = preset.encode()
        sameAsLast = lastDoc?.contentEquals(doc) == true; lastDoc = doc; reads++
        val waiting = live?.latest
        val another = number != _state.value.preset && !renumbered
        if (another) {
            touched = false; ours = emptySet()      // what this app put was in the preset that is gone
            asStored = null; s.forgetKept()
            waiting?.keys?.removeAll { it.first >= 0 }
            if (_state.value.pendingPreset >= 0) { _state.update { it.copy(pendingPreset = -1) }; presetChanged() }
        }
        if (another) { clean = null; asLoaded = null }
        // in a snapshot after the third, what the unit says with no other snapshot recalled was turned there: no document would show it later
        if (banks?.other == true && banks.current == heardIn && turned(said, preset)) clean = null
        heardIn = banks?.current ?: -1
        val marked = (raw[117] as? Mp.Bool)?.value ?: false
        // not edited by the unit's word: saved, maybe on the unit itself, or loaded again
        if (!marked) { asStored = null; s.forgetKept() }
        val playing = banks?.current ?: raw[92]?.long?.toInt() ?: preset.snapshot
        // still what was compared with the slot and found the same
        asStored = asStored?.takeIf { it.first.contentEquals(doc) && it.second == playing }
        if (raw[117].let { it is Mp.Bool && !it.value } && !touched) asLoaded = preset
        if (raw[117].let { it is Mp.Bool && !it.value } && !touched) clean = banks?.let(::told)
        val history = live?.history
        if (renumbered) history?.moved(number)
        history?.on(number, banks?.takeIf { it.other }?.current ?: raw[92]?.long?.toInt() ?: preset.snapshot, preset)
        if (another && arrivalPauseMs > 0) Thread.sleep(arrivalPauseMs)
        _state.update { st ->
            // what is given while this is read was for the preset that is gone
            val waiting = waiting.takeIf { !another }
            fun onItsWay(base: Int, values: List<Mp>) = waiting?.entries?.fold(values) { l, (key, v) -> if (key.first == base) l.with(key.second, v) else l } ?: values
            val blocks = preset.blocks.map { b -> b.cell.let { c ->
                b.copy(values = onItsWay(c, b.values), second = onItsWay(SECOND + c, b.second), on = (waiting?.get(ON + c to 0) as? Mp.Bool)?.value ?: b.on) } }
            st.copy(
                preset = number,
                visits = if (another) st.visits + 1 else st.visits,
                moving = if (another) 0 else st.moving,
                wish = if (another) null else st.wish,
                pickAgain = if (another) null else st.pickAgain,
                name = (raw[109] as? Mp.Str)?.text?.substringBefore('\u0000') ?: "",
                modified = marked && asStored == null || touched,
                dsp = raw[83]?.list?.firstOrNull()?.long?.toInt() ?: 0,
                blocks = blocks,
                snapshots = preset.snapshots,
                apart = blocks.map { it.cell }.filterNot { preset.snapshotFollows(it) }.toSet(),
                switches = preset.switches,
                controllers = preset.controllers,
                inputSource = preset.inputSource,
                commands = preset.commands,
                splitAt = preset.routingPosition(Preset.SPLIT),
                mergeAt = preset.routingPosition(Preset.MERGE),
                ownSend = preset.ownSend,
                route = routeState(preset, st, raw[83]?.list?.firstOrNull()?.long?.toInt() ?: 0),
                // Line 6's firmware, and a build without More Blocks, play the rows as they always did whatever the preset holds
                rows = if (_state.value.runs.has(Firmware.MORE_BLOCKS)) preset.rows else Preset.PARALLEL,
                split = preset.routing(Preset.SPLIT)?.takeIf { blocks.any { it.row == 1 } }?.let { it.copy(values = onItsWay(ENDS + Preset.SPLIT, it.values)) },
                merge = preset.routing(Preset.MERGE)?.takeIf { blocks.any { it.row == 1 } }?.let { it.copy(values = onItsWay(ENDS + Preset.MERGE, it.values)) },
                input = onItsWay(ENDS, preset.endValues(0)),
                output = onItsWay(ENDS + 9, preset.endValues(9)),
                snapshot = banks?.current ?: raw[92]?.long?.toInt() ?: preset.snapshot,
                secondBank = banks?.takeIf { it.second }?.names?.drop(3)?.take(3),
                thirdBank = banks?.takeIf { it.third }?.names?.drop(6),
                bankColours = banks?.colours?.takeIf { it.size == 6 || it.size == 9 && banks.names.size == 9 },
                otherBank = banks?.other == true,
                snapsToMake = banks?.toMake,
                selected = st.selected.takeIf { c -> blocks.any { it.cell == c } } ?: 0,
                canUndo = history?.canUndo == true,
                canRedo = history?.canRedo == true,
            )
        }
    }

    /**
     * A step back or forward while a snapshot of HXtra's second bank plays. The step is the preset as that snapshot played
     * it, and the edit buffer is the first bank's: what differs only in values and on and off goes by the blocks' own
     * commands, into the snapshot that plays; anything more is written whole, with what a snapshot keeps of its own as the
     * first bank has it now, and the values and on and off follow by their commands. Gives the preset as it plays then.
     */
    private fun secondBankTo(s: Session, want: Preset): Preset {
        val now = shown?.following(s.said()) ?: s.preset(asPlayed = true)        // what the unit said before this is older than it
        val got = if (want.withPlayOf(now).encode().contentEquals(now.encode())) now
            else { s.write(want.withOwnOf(s.preset()), back = true); s.preset(asPlayed = true) }
        for (b in want.blocks) {
            val c = got.blocks.firstOrNull { it.cell == b.cell && it.model == b.model && it.secondModel == b.secondModel } ?: continue
            if (c.on != b.on) s.setOn(b.cell, b.on)
            b.values.forEachIndexed { i, v -> if (c.values.getOrNull(i).let { it != null && it != v && it::class == v::class }) s.setValue(b.cell, i, v) }
            b.second.forEachIndexed { i, v -> if (c.second.getOrNull(i).let { it != null && it != v && it::class == v::class }) s.setValue(b.cell, i, v, 1) }
        }
        for (c in listOf(0, 9, Preset.SPLIT, Preset.MERGE)) if (got.routing(c)?.model == want.routing(c)?.model) want.pathValues(c).forEachIndexed { i, v ->
            if (got.pathValues(c).getOrNull(i).let { it != null && it != v && it::class == v::class }) s.setValue(c, i, v) }
        return got.withPlayOf(want).also { shown = it }
    }

    /** The preset as the screen last had it from the unit, for [refresh] to follow; what the user changes since is put in it too. */
    private var shown: Preset? = null
    private fun played(s: Session, change: (Preset) -> Preset) { shown = shown?.let { p -> (if (s.banks != null) p.following(s.said()) else p).let { q -> runCatching { change(q) }.getOrDefault(q) } } }     // what the unit said before this is older than it

    /** What is at a cell on the editor's panel, whatever was there: a block, or an end of the path. */
    fun show(cell: Int) = _state.update { val end = listOf(IN, OUT, SPLIT, MERGE).firstOrNull { e -> endCell(e) == cell } ?: 0; it.copy(selected = if (end == 0) cell else 0, end = end, moving = 0) }
    fun select(cell: Int) = _state.update { it.copy(selected = if (it.selected == cell) 0 else cell, moving = 0, end = 0) }

    fun clearMessage() = _state.update { it.copy(message = "") }

    /** A model into a cell of the preset [of], the one the list was opened on: a new block in an empty one, another model in a taken one. */
    fun setModel(cell: Int, model: Int, of: Int = _state.value.preset) {
        if (changing) return
        if (elsewhere(of)) return editElsewhere()
        if (unknownFirmware()) return
        _state.update { it.copy(selected = cell, moving = 0) }
        here { s -> if (modelled(s, cell, model)) { theirs(cell); startWithDefault(s, cell, model, 0) }; refresh(s) }
    }

    /** Takes the block out: the edit buffer goes back with its cell empty (and every other value as the unit gave it). */
    fun remove(cell: Int) {
        if (changing) return
        _state.update { it.copy(selected = 0, moving = 0) }
        val on = visits
        jobs += { s -> if (still(s, on)) { saying { s.write(s.preset().withoutBlock(cell)); theirs(cell) }; refresh(s) } }
    }

    /** Every block out, in one write: the split, the ends and the snapshots' names stay. One undo brings them all back. */
    fun clearBlocks() {
        if (changing) return
        _state.update { it.copy(selected = 0, moving = 0) }
        val on = visits
        jobs += { s -> if (still(s, on)) { saying { s.write(s.preset().let { p -> p.blocks.fold(p) { q, b -> q.withoutBlock(b.cell).withSnapshotFollows(b.cell, true) } }); ours = emptySet() }; refresh(s) } }
    }

    /** The block's on and off given to a footswitch (0..4), or to none (-1). The whole preset is written back. */
    fun setBypassSwitch(cell: Int, switch: Int, momentary: Boolean = false, /** the footswitch's own name and colour; null leaves them to the unit */ look: Pair<String, Int>? = null) {
        val b = _state.value.blocks.firstOrNull { it.cell == cell } ?: return
        val m = catalog[b.model]
        rewrite { p ->
            val q = p.withBypass(cell, switch, m?.name ?: "Block", Preset.switchColour(m?.category ?: ""), momentary)
            if (switch >= 0 && look != null) q.withSwitchLook(switch, look.first, look.second) else q
        }
    }

    /** Another kind of split (Y, A/B, crossover, dynamic), with that kind's own starting values. The whole preset is written back. */
    fun setSplitModel(model: Int) {
        if (unknownFirmware()) return
        val knobs = catalog[model]?.knobs ?: return
        val values = knobs.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } }
        rewrite { it.withSplit(model, values) }
    }

    /**
     * What moves the block's value `index`: nothing (0), EXP 1 or 2, a footswitch (3..7) or the snapshots (9), between the two
     * ends given. The whole preset is written back; every snapshot starts with the value the block has now.
     */
    fun setController(cell: Int, index: Int, source: Int, min: Mp, max: Mp, /** a footswitch's own name and colour, when they change too */ look: Pair<String, Int>? = null) {
        val (knobs, values) = valuesAt(_state.value, cell) ?: return
        val current = values.getOrNull(index) ?: return
        val label = knobs.getOrNull(index)?.name ?: "Value"
        rewrite { p ->
            // the same pedal or footswitch with other ends keeps the rest: its name, its colour, what each snapshot holds
            val now = p.controllers.firstOrNull { it.cell == cell && it.param == index && it.part == 0 && !it.bypass }
            val q = if (now != null && now.source == source && source in 1..7) p.withControllerRange(cell, index, 0, min, max)
                else p.withController(cell, index, source, min, max, current, label)
            if (look != null && source in 3..7) q.withSwitchLook(source - 3, look.first, look.second) else q
        }
    }

    /** The knobs and the values of what is at a cell: a block, or the input, the output, the split or the mixer. */
    fun valuesAt(st: UiState, cell: Int) = valuesAt(st, catalog, cell)

    /** A preset from a file or a backup as this unit takes it; one with a block its firmware does not list is not written. */
    private fun taken(p: Preset): Preset { _state.value.runs.require(p); return catalog.fit(p) }

    private fun why(e: Exception) = why(e, brief = false)
    private fun why(e: Exception, brief: Boolean) = Why.of(getApplication(), e, brief)

    /** The preset the unit holds, changed and written back whole; what the change refuses is said on the screen. */
    private fun rewrite(change: (Preset) -> Preset) {
        val on = visits
        edit { s ->
            if (!still(s, on)) return@edit
            saying { s.write(change(s.preset())) }
            refresh(s)
        }
    }

    /** A Command Center slot's command, by the unit's own command for it: the unit checks it and makes a footswitch's node itself. */
    /** A value a held footswitch steps between two ends (null: an on/off, which has only its two): the MIDI CC a customised firmware presses that footswitch through moves it. */
    fun setHeldController(cell: Int, index: Int, cc: Int, ends: Pair<Mp, Mp>?) {
        here { s ->
            saying {
                s.assignController(cell, index, 8, cc); touched = true
                if (ends != null) s.write(s.preset().withControllerRange(cell, index, 0, ends.first, ends.second))
            }
            refresh(s)
        }
    }

    /** A value moved by a MIDI CC, by the unit's own command for it. */
    fun setMidiController(cell: Int, index: Int, cc: Int) { here { s -> s.assignController(cell, index, if (cc > 0) 8 else 0, cc); touched = true; refresh(s) } }

    /**
     * The unit does not mark a preset as edited after a command, a held footswitch's block or a MIDI controller is set by its
     * own commands: remembered here, so the save and undo icons know there is something to save, until the preset is saved
     * or loaded again.
     */
    @Volatile private var touched = false
    /** the names and colours of the snapshots 1 to 9 when the unit last called the preset in use not edited; null: it has not, in this session */
    /** the edit buffer as it was read when the unit called it not edited: see [Session.overSlot] */
    private var asLoaded: Preset? = null
    private var clean: Triple<List<String>, List<Int>, Pair<Boolean, Boolean>>? = null
    /** with which banks there are: snapshots just made have no names, as ones that are not there have none, and are something to save */
    private fun told(b: Session.SnapBanks) = Triple(b.names, b.colours, b.second to b.third)
    /** the edit buffer and the snapshot playing when it was last found to be what its slot holds, though the unit calls it edited */
    @Volatile private var asStored: Pair<ByteArray, Int>? = null
    /** the edit buffer as last read from the unit, while nothing has been asked of it since; the session's thread alone touches it */
    private var lastRead: Preset? = null
    /** the snapshot, 0..8, that played at the last reading */
    private var heardIn = -1
    /** whether a value or an on and off is in what the unit said, but for what a pedal or a MIDI CC moves */
    private fun turned(said: List<Mp>, of: Preset?): Boolean {
        val played = of?.controllers.orEmpty().filter { it.source in listOf(1, 2, Preset.MIDI_CC) }
        return said.any { n ->
            val what = n.map?.get(0x6a)?.map?.get(0x6a)?.map; val cell = what?.get(0x62)?.long?.toInt()
            when (n.map?.get(0x69)?.long?.toInt()) {
                0x1e -> played.none { !it.bypass && it.cell == cell && it.param.toLong() == what?.get(0x1c)?.long }
                0x31 -> played.none { it.bypass && it.cell == cell }
                else -> false
            }
        }
    }

    fun setBypassCc(cell: Int, cc: Int) { here { s -> s.setBypassCc(cell, cc); touched = true; refresh(s) } }

    fun setCommand(slot: Int, type: Int, values: List<Int>) {
        if (Preset.pastSnapshots(type, values)) return _state.update { it.copy(message = why(SnapshotCommandException())) }
        here { s -> s.setCommand(slot, type, values); touched = true; refresh(s) }
    }
    fun copyCommand(slot: Int) {
        val c = _state.value.commands.getOrNull(slot)?.takeIf { it.type != 0 } ?: return
        _state.update { it.copy(commandClip = listOf(c)) }
        tellCopied(Commands.name(c.type))
    }
    fun copyCommands() { _state.update { it.copy(commandClip = it.commands) }; tellCopied("Command Center") }

    /** The one command copied, into [slot]; not a kind the slot does not offer. A snapshot's own values of it are not carried. */
    fun pasteCommand(slot: Int) {
        val c = _state.value.commandClip.singleOrNull() ?: return
        if (c.type in Commands.offered(slot)) setCommand(slot, c.type, c.values)
    }

    /** Every slot as it was copied, or emptied: the unit's own command for each slot that differs, one after another. */
    fun pasteCommands() { _state.value.commandClip.takeIf { it.size > 1 }?.let { slots(it) } }
    fun clearCommands() = slots(_state.value.commands.map { Preset.Command(it.slot, 0, emptyList()) })

    private fun slots(all: List<Preset.Command>) = here { s ->
        val wanted = all.filter { !it.pastSnapshots }
        if (wanted.size < all.size) _state.update { it.copy(message = why(SnapshotCommandException())) }
        try {
            val now = s.preset().commands.associateBy { it.slot }
            for (c in wanted) if (now[c.slot]?.let { it.type == c.type && (c.type == 0 || it.values == c.values) } != true) { s.setCommand(c.slot, c.type, c.values); touched = true }
        } finally { refresh(s) }
    }

    /** How the two rows run ([Preset.PARALLEL], SERIAL or TAIL), on a firmware with HXtra's More Blocks. */
    fun setRows(rows: Int) {
        val st = _state.value
        if (rows == st.rows || rows !in st.rowChoices) return
        val on = visits
        edit { s ->
            if (!still(s, on)) return@edit
            saying { rowsTo(rows) { s.write(s.preset().runningRows(rows)) } }
            refresh(s)
        }
    }

    /**
     * A write that changes how the rows run: the firmware may keep the preset it has (see core's `Session.write`), and only the
     * unit's own knob does it then. That is said, and null is what comes of it.
     */
    private fun <T> rowsTo(rows: Int, write: () -> T): T? = try { write() } catch (e: Exception) {
        if (e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException) throw e
        val app = getApplication<Application>()
        val how = app.getString(when (rows) { Preset.SERIAL -> R.string.rows_unit_serial; Preset.TAIL -> R.string.rows_unit_tail; else -> R.string.rows_unit_parallel })
        _state.update { it.copy(message = app.getString(R.string.rows_not_taken, how)) }
        null
    }

    /** Path B out by the Send jacks, or back into path A at the mixer. */
    fun setOwnSend(on: Boolean) { if (on != _state.value.ownSend) rewrite { if (it.blocks.any { b -> b.row == 1 }) it.withOwnSend(on) else it } }

    /** One line, or the two rows as one of sixteen, as the Routing window asks ([Lines]): how the rows run is [setRows]. */
    fun setLines(lines: Lines) {
        val st = _state.value
        // one line leaves no block behind, and takes none away
        if (lines == Lines.ONE && st.blocks.any { it.row == 1 }) return
        _state.update { it.copy(wish = null) }
        setRows(if (lines == Lines.LONG) Preset.SERIAL else Preset.PARALLEL)
    }

    /**
     * One of the five shapes the Routing window shows. Two lines over an empty path B are only remembered ([UiState.wish]), and
     * written with the first block put there.
     */
    fun setShape(shape: br.app.hxpad.core.Shape) {
        val st = _state.value
        if (shape == br.app.hxpad.core.Shape.ONE) return setLines(Lines.ONE)
        if (st.rows != Preset.PARALLEL) {
            setRows(Preset.PARALLEL)
            // how the lines go is known only once the rows run side by side, which the unit may not take
            if (st.blocks.any { it.row == 1 }) return here { s ->
                if (_state.value.rows != Preset.PARALLEL) return@here
                flush(s)
                saying { s.preset().wiring(::symbolOf)?.shaped(shape)?.let { routed(s, it) } }
                refresh(s)
            }
        }
        if (st.blocks.any { it.row == 1 }) st.route?.wiring?.shaped(shape)?.let { setWiring(it) }
        else _state.update { it.copy(wish = shape) }
    }

    /** After something asked here: the first block of path B brings with it the two lines that were asked for. */
    private fun wished(s: Session) {
        val st = _state.value
        val wish = st.wish ?: return
        if (st.rows != Preset.PARALLEL || st.blocks.none { it.row == 1 }) return
        _state.update { it.copy(wish = null) }
        saying {
            val p = s.preset(); val one = p.wiring(::symbolOf)?.a?.from?.side == br.app.hxpad.core.Side.BOTH
            val to = p.withTwoLines(one && (wish == br.app.hxpad.core.Shape.TWO_IN || wish == br.app.hxpad.core.Shape.APART), ::symbolOf)
            if (to !== p) s.write(to)
            s.preset().wiring(::symbolOf)?.shaped(wish)?.let { routed(s, it, whole = true) }
        }
        refresh(s)
    }

    /** The catalog's name of a model: what tells a Send or a Return from any other block. */
    private fun symbolOf(model: Int): String? = catalog[model]?.symbol

    /** The Pans and mono Gains this app put at the start of a line since the preset came, by their cells: see core's `Models.ours`. */
    private var ours = emptySet<Int>(); private var oursOn = -1
    private val put get() = if (oursOn == visits) ours else emptySet()
    /** What the player puts in a cell, or brings there from another, is theirs; a block of this app's stays its own where it is moved to. */
    private fun theirs(cell: Int, from: Int = 0) { ours = if (from in ours) ours - from + cell else ours - cell }
    private fun models(st: UiState, dsp: Int) = Models(::symbolOf, { catalog.id(it) },
        { id -> catalog[id]?.knobs?.map { k -> when (k.type) { "bool" -> Mp.Bool(k.default != 0f); "int" -> Mp.Int(k.default.toLong()); else -> Mp.F32(k.default) } } },
        { name -> catalog.id(name)?.let { catalog[it]?.cost } ?: 0 }, st.maxBlocks, dsp, st.runs.dspLimit,
        // what the snapshots 4 to 9 do to a block no document says
        certain = st.secondBank == null && st.thirdBank == null, ours = put)
    private fun routeState(p: Preset, st: UiState, dsp: Int) = RouteState.of(p, models(st, dsp))
    private fun dspOf(s: Session) = s.currentRaw()[83]?.list?.firstOrNull()?.long?.toInt() ?: 0
    private fun routed(s: Session, to: Wiring, whole: Boolean = false) {
        val m = models(_state.value, dspOf(s))
        val plan = s.route(to, m, whole)
        ours = plan.ours(m.ours); oursOn = visits
    }

    /** The routing again after a value turned, which reads nothing back: what was turned may be part of it. */
    private fun rerouted() { shown?.let { p -> _state.update { it.copy(route = routeState(p, it, it.dsp)) } } }

    /** The routing as the preset is now, the values turned since the last reading included: asked for as its window opens. */
    fun readRoutes() = here { s -> refresh(s) }

    /** Both paths routed as `to` says, with the blocks that takes put and taken out, as one step; a preset already so is left as it is. */
    fun setWiring(to: Wiring) {
        if (changing || to == _state.value.route?.wiring || unknownFirmware()) return
        here { s ->
            flush(s)      // what was done just before stays a step of its own
            // a Return makes path B: whatever two lines were asked for is answered
            saying { routed(s, to); if (to.b != null) _state.update { it.copy(wish = null) } }
            refresh(s)
        }
    }

    /** The same in the words of [br.app.hxpad.core.Routes]. */
    fun setRoutes(r: br.app.hxpad.core.Routes) = setWiring(r.wiring)

    /** What the unit's "no DSP" was for when it was not DSP that lacked: a Send or Return jack another block has, or the places for IRs. */
    private enum class Lack(val why: Int, val paste: Int) { JACK(R.string.why_jack_used, R.string.block_paste_jack), IR(R.string.why_ir_limit, R.string.block_paste_ir) }

    private fun lack(s: Session, e: RefusedException, cell: Int, model: Int, second: Int): Lack? = if (!e.noDsp) null else s.preset().let { p ->
        when { p.jackClash(cell, model, ::symbolOf) -> Lack.JACK; p.irClash(cell, model, second, ::symbolOf) -> Lack.IR; else -> null } }

    /** A model, and its cab, put at a cell; false when the unit's "no DSP" was for something else ([Lack]), which is said. */
    private fun modelled(s: Session, cell: Int, model: Int, second: Int = -1): Boolean = try { s.setModel(cell, model, second); true } catch (e: RefusedException) {
        val lack = lack(s, e, cell, model, second) ?: throw e
        _state.update { it.copy(message = getApplication<Application>().getString(lack.why)) }
        false
    }

    fun setInputSource(source: Int) = rewrite { it.withInputSource(source) }

    /** A cab for the amp at the cell (or a second cab for a cab), or none (-1): the block becomes the pair, or the one model again. */
    fun setCab(cell: Int, cab: Int, of: Int = _state.value.preset) {
        if (changing) return
        if (elsewhere(of)) return editElsewhere()
        if (unknownFirmware()) return
        val b = _state.value.blocks.firstOrNull { it.cell == cell } ?: return
        // two cabs are the pair's own models, with Pan and Delay; left alone, a cab is the plain one again
        val cabs = catalog[b.model]?.category == "cab_ir_interp" && (cab < 0 || catalog[cab]?.category == "cab_ir_interp")
        val first = if (!cabs) b.model else if (cab >= 0) catalog.paired(b.model) else catalog.alone(b.model)
        val second = if (cabs && cab >= 0) catalog.paired(cab) else cab
        here { s ->
            val was = if (first == b.model) null else s.preset().blocks.firstOrNull { it.cell == cell }?.values
            if (modelled(s, cell, first, second)) {
                if (was != null) keepValues(s, cell, b.model, was, first)
                if (second >= 0) startWithDefault(s, cell, second, 1)
            }
            refresh(s)
        }
    }

    /** The first cab of a block has become the other of its two models: every knob both have stays where it was. */
    private fun keepValues(s: Session, cell: Int, from: Int, values: List<Mp>, to: Int) {
        val had = catalog[from]?.knobs.orEmpty().map { it.name }; val has = catalog[to]?.knobs.orEmpty()
        val held = s.preset().blocks.firstOrNull { it.cell == cell && it.model == to }?.values ?: return
        setEach(s, cell, to, 0, Blocks.changes(held, has.map { k -> values.getOrNull(had.indexOf(k.name)) }))
    }

    /** A value of the pair's second model, live. */
    fun setSecondValue(cell: Int, index: Int, value: Mp, of: Int = _state.value.preset) {
        val on = visits
        if (elsewhere(of) || _state.value.blocks.none { it.cell == cell && index in it.second.indices }) return
        coming((SECOND + cell) to index, value)
        _state.update { st -> st.copy(modified = true, blocks = st.blocks.map { b -> if (b.cell == cell) b.copy(second = b.second.with(index, value)) else b }) }
        send((SECOND + cell) to index, value, on) { s, last -> s.setValue(cell, index, last, 1); played(s) { p -> p.blocks.first { it.cell == cell }.let { p.withValue(it.row, it.column, index, last, 1) } } }
    }

    /** Snapshot Bypass for one block: whether the snapshots turn it on and off. The whole preset is written back. */
    /**
     * A block's value kept apart for each snapshot (the unit's snapshot controller, source 9), with the given values for the
     * given snapshots (counted from 0), written whole: one step of undo. The others keep what they had. A snapshot never visited
     * is made one that was: the unit would play it as the one before it, and not with its value.
     */
    fun setSnapshotValues(cell: Int, index: Int, values: Map<Int, Mp>, min: Mp, max: Mp) {
        val (knobs, now) = valuesAt(_state.value, cell) ?: return
        val current = now.getOrNull(index) ?: return
        val label = knobs.getOrNull(index)?.name ?: "Value"
        rewrite { p ->
            val had = p.controllers.firstOrNull { it.cell == cell && it.param == index && it.part == 0 && !it.bypass }
            var q = if (had?.source == Preset.SNAPSHOT_SOURCE) p else p.withController(cell, index, Preset.SNAPSHOT_SOURCE, min, max, current, label)
            val number = q.controllers.first { it.cell == cell && it.param == index && it.part == 0 && !it.bypass }.index
            val playing = _state.value.snapshot.takeIf { it in q.snapshots.indices && !_state.value.otherBank } ?: q.snapshot
            for (n in values.keys) q = q.withSnapshotVisited(n, playing)
            for ((n, v) in values) q = q.withSnapshotValue(n, number, v)
            val block = q.blocks.first { it.cell == cell }
            values[_state.value.snapshot]?.let { v -> q = q.withValue(block.row, block.column, index, v) }
            q
        }
    }

    /** The IR list as the unit just gave it, on the screens too. */
    internal fun irsSeen(list: List<Session.Ir>) = _state.update { it.copy(irs = list) }
    /** The list read again, for the screens: one that does not come changes nothing there. */
    internal fun seeIrs(s: Session) { s.irsRead()?.let(::irsSeen) }

    /** [UNSURE]: the unit took the save and nothing showed that it was done, nor that it was not. */
    internal enum class Saved { YES, NO, UNSURE }

    /** The open preset saved to [slot] on the session's thread, the way [save] does it. */
    internal fun saveHere(s: Session, from: Int, slot: Int, name: String): Saved {
        var end = Saved.NO
        if (saveFrom(s, from, slot, name) { if (it is ProtocolException && it.limit != ProtocolException.Limit.NO_COPY && it.limit != ProtocolException.Limit.NOT_ENDED) end = Saved.UNSURE }) end = Saved.YES
        if (end != Saved.NO) { val names = s.presetNames(); _state.update { it.copy(names = names) } }
        refresh(s, renumbered = end == Saved.YES)
        return end
    }

    /**
     * A block's IR value pointed at a slot counted from 0, on the session's thread. False, and nothing is written, when the unit
     * is on another preset by now or the block is another: storing an IR takes its time, and the unit has its own footswitches.
     */
    internal fun pickHere(s: Session, preset: Int, cell: Int, model: Int, index: Int, slot: Int): Boolean {
        val there = s.current().preset == preset && _state.value.preset == preset && s.preset().blocks.any { it.cell == cell && it.model == model } &&
            _state.value.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index) != null
        if (there) pick(s, cell, index, slot) else refresh(s)
        return there
    }

    fun setSnapshotFollows(cell: Int, follows: Boolean) = rewrite { it.withSnapshotFollowing(cell, follows) }

    fun setSnapshotColour(index: Int, colour: Int) {
        // of the snapshots after the third, and of any while one of them plays, by the firmware's own command; else in the document.
        // One that the unit gives no colour for is not asked: a build may know more snapshots than colours
        if (_state.value.bankColours?.getOrNull(index) != null && (index >= 3 || _state.value.otherBank)) here { s -> saying { s.setSnapshotColour(index, colour) }; refresh(s, light = true) }
        else if (index < 3) rewrite { it.withSnapshotColour(index, colour) }
    }
    /**
     * The split or the merge put in another gap of the chain; the one it is in already only ends the move. What is in the way on
     * path B gives way. The screen shows it at once; the unit is brought to it after, and what it then holds is what stays.
     */
    fun setRoutingPosition(end: Int, position: Int) {
        val st = _state.value
        _state.update { it.copy(moving = 0) }
        if (changing || position == (if (end == SPLIT) st.splitAt.coerceIn(1, 8) else st.mergeAt.coerceIn(1, 9))) return
        val r = routed(st, end, position)
        val to = r.moves.toMap(); val on = visits
        _state.update { u -> u.copy(splitAt = r.split, mergeAt = r.merge, selected = to[u.selected] ?: u.selected, blocks = u.blocks.map { b -> to[b.cell]?.let { b.copy(column = b.column + it - b.cell) } ?: b }) }
        edit { s ->
            if (!still(s, on)) return@edit
            val done = mutableListOf<Pair<Int, Int>>()
            try {
                for (m in r.moves) { s.move(m.first, m.second); done += m }
                s.write(s.preset().withRoutingPosition(Preset.SPLIT, r.split).withRoutingPosition(Preset.MERGE, r.merge))
                ours = ours.map { to[it] ?: it }.toSet()
            } catch (e: Exception) {
                if (e !is ProtocolException && e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException) throw e
                // the junction stayed: so do the blocks
                for ((from, now) in done.reversed()) runCatching { s.move(now, from) }
                _state.update { u -> u.copy(message = why(e), selected = to.entries.firstOrNull { it.value == u.selected }?.key ?: u.selected) }
            }
            refresh(s)
        }
    }

    // ---- what the app keeps of blocks on its own: one copied, the favourites, the user's starting values of a model

    val blockPrefs = BlockPrefs(app)

    /** A model's knobs by the names the app stores values under. */
    private fun knobKeys(model: Int) = Blocks.keys(catalog[model]?.knobs?.map { it.name } ?: emptyList())

    /** The same for a saved default: a knob that picks one of the unit's slots (an IR, a capture) is no part of a default. */
    private fun defaultKeys(model: Int) = (catalog[model]?.knobs ?: emptyList()).let { k -> Blocks.defaultKeys(k.map { it.name }, k.map { it.display == SLOT_LIST || it.hidden }) }

    private val _clip by lazy { MutableStateFlow(blockPrefs.clip?.let { Blocks.decodeClip(it, catalog::id, ::knobKeys) }) }
    /**
     * The block copied to be pasted. It lives outside the preset and the session, and is kept on this device: copied in one
     * preset, pasted in another, also after the app was closed.
     */
    val clip: StateFlow<Blocks.Clip?> get() = _clip

    private fun keep(clip: Blocks.Clip?) {
        _clip.value = clip
        blockPrefs.clip = clip?.let { Blocks.encodeClip(it, { id -> catalog[id]?.symbol }, ::knobKeys) }
    }

    /** The snapshot that is loaded, as the unit says it now; -1, none of the document's, while one of 4 to 6 plays. */
    private fun snapshotNow(s: Session, p: Preset) = if (s.banks?.other == true) -1 else s.currentRaw()[92]?.long?.toInt() ?: p.snapshot

    /** Sets values one by one, as a turned knob does; returns the names of those the unit refused. */
    private fun setEach(s: Session, cell: Int, model: Int, part: Int, changes: List<Pair<Int, Mp>>): List<String> = changes.filter { catalog[model]?.knobs?.getOrNull(it.first)?.hidden != true }.mapNotNull { (i, v) ->
        try { s.setValue(cell, i, v, part); null }
        catch (e: RefusedException) { (catalog[model]?.name ?: "#$model") + ": " + (catalog[model]?.knobs?.getOrNull(i)?.name ?: "#${i + 1}") }
    }

    /** The block just put at the cell is given its model's saved default, when the user keeps one (part 1: the pair's cab). */
    private fun startWithDefault(s: Session, cell: Int, model: Int, part: Int) {
        val saved = blockPrefs.defaults.value[catalog[model]?.symbol.orEmpty()] ?: return
        val b = s.preset().blocks.firstOrNull { it.cell == cell } ?: return
        if ((if (part == 0) b.model else b.secondModel) != model) return
        val refused = setEach(s, cell, model, part, Blocks.apply(defaultKeys(model), saved, if (part == 0) b.values else b.second))
        if (refused.isNotEmpty()) _state.update { it.copy(notice = getApplication<Application>().getString(R.string.default_refused) + "\n• " + refused.joinToString("\n• ")) }
    }

    /** Keeps the values the block has now (its cab's, for part 1) as what its model starts with from here on. */
    fun saveDefault(cell: Int, part: Int) {
        val b = _state.value.blocks.firstOrNull { it.cell == cell } ?: return
        val second = part == 1 && b.secondModel >= 0
        val model = if (second) b.secondModel else b.model
        val m = catalog[model] ?: return
        blockPrefs.setDefault(m.symbol, Blocks.capture(defaultKeys(model), if (second) b.second else b.values))
        _state.update { it.copy(notice = getApplication<Application>().getString(R.string.default_saved, m.name)) }
    }

    fun clearDefault(model: Int) = blockPrefs.setDefault(catalog[model]?.symbol.orEmpty(), null)

    /**
     * The block at the cell is copied: at once as the screen has it, and then, read from the unit, with what the preset
     * assigns to it (its footswitch, what moves its values, each snapshot's on or off and values).
     */
    fun copyBlock(cell: Int) {
        if (changing) return
        val bare = _state.value.blocks.firstOrNull { it.cell == cell }?.let(Blocks.Clip::of) ?: return
        keep(bare)
        val run = live ?: return
        val on = visits
        run.jobs += { s ->
            // the unit on another preset by now: the block at that cell there is not the one copied, which stays as the screen had it
            if (on == visits && s.current().preset == _state.value.preset) {
                val p = s.preset(asPlayed = true)
                // unless another block was copied, or the copy let go, in the meantime
                Blocks.copy(p, cell, snapshotNow(s, p))?.let { if (_clip.value === bare) keep(it) }
            }
        }
    }
    fun forgetClip() = keep(null)

    /** An assignment of the copied block that did not come with the paste, and why, in the user's language. */
    private fun said(n: Blocks.NotCarried, clip: Blocks.Clip): String {
        val app = getApplication<Application>()
        val knob = catalog[if (n.part == 1) clip.cab else clip.model]?.knobs?.getOrNull(n.param)?.name ?: "#${n.param + 1}"
        val what = when (n.what) {
            Blocks.What.BYPASS -> app.getString(R.string.assign_bypass_fs, n.source - 2)
            Blocks.What.BYPASS_CC -> app.getString(R.string.assign_bypass_cc, n.number)
            Blocks.What.SNAPSHOT -> app.getString(R.string.assign_snapshot, n.number + 1)
            Blocks.What.VALUE -> when (n.source) {
                in 3..7 -> app.getString(R.string.assign_value_fs, knob, n.source - 2)
                Preset.MIDI_CC -> app.getString(R.string.assign_value_cc, knob, n.number)
                1, 2 -> app.getString(R.string.assign_value_exp, knob, n.source)
                else -> app.getString(R.string.assign_value_snapshots, knob)
            }
        }
        val why = when (n.why) {
            Blocks.Why.SWITCH_IN_USE -> app.getString(R.string.assign_why_switch, n.source - 2)
            Blocks.Why.CC_IN_USE -> app.getString(R.string.assign_why_cc)
            Blocks.Why.NOT_BY_CC -> app.getString(R.string.assign_why_not_by_cc)
            Blocks.Why.REFUSED -> n.detail.ifEmpty { app.getString(R.string.assign_why_refused) }
        }
        return "$what ($why)"
    }

    /**
     * What is assigned to the block just pasted at the cell. Over a block (`replaced`), what was assigned to the one that
     * was there is taken away first, whatever the unit did with it when the model changed: a paste replaces the block and
     * all that hung on it. Then the copy's own: its footswitch, what moves its values and each snapshot's on or off go into
     * the preset, written back once; a MIDI CC is asked of the unit by its own commands, as when the user assigns one.
     * Returns, in the user's language, what of the copy was not carried.
     */
    private fun carry(s: Session, cell: Int, clip: Blocks.Clip, replaced: Boolean): List<String> {
        val app = getApplication<Application>()
        var p = s.preset()
        if (replaced && p.controllers.any { it.bypass && it.source == Preset.MIDI_CC && it.cell == cell }) {
            try { s.setBypassCc(cell, 0); touched = true } catch (e: RefusedException) { /* it stays, and the screen shows it */ }
            p = s.preset()
        }
        val cleared = if (replaced) try { p.withoutAssignments(cell) } catch (e: ProtocolException) { p } else p
        val m = catalog[clip.model]
        val a = try {
            Blocks.assign(cleared, cell, clip, m?.name ?: "Block", Preset.switchColour(m?.category ?: ""), snapshotNow(s, p)) { part, param ->
                catalog[if (part == 1) clip.cab else clip.model]?.knobs?.getOrNull(param)?.name ?: "Value" }
        } catch (e: ProtocolException) { return listOf(app.getString(R.string.block_paste_assign_refused, why(e, brief = true))) }
        val not = a.notCarried.toMutableList()
        if (a.preset !== p) try { s.write(a.preset) } catch (e: Exception) {
            // the block is in; what hangs on it is not. A dropped preset took the block too, and is not told here
            if (e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException) throw e
            return listOf(app.getString(R.string.block_paste_assign_refused, why(e, brief = true)))
        }
        // a refusal here leaves the CC unmade, and `ranged` says so
        for (x in a.midi) try { s.assignController(cell, x.param, Preset.MIDI_CC, x.number); touched = true } catch (e: RefusedException) { }
        if (a.bypassCc != 0) try { s.setBypassCc(cell, a.bypassCc); touched = true } catch (e: RefusedException) {
            not += Blocks.NotCarried(Blocks.What.BYPASS_CC, Blocks.Why.REFUSED, Preset.MIDI_CC, a.bypassCc, detail = why(e))
        }
        if (a.midi.isNotEmpty()) {
            val now = s.preset()
            val (ranged, more) = Blocks.ranged(now, cell, a.midi)
            not += more
            if (ranged !== now) try { s.write(ranged) } catch (e: Exception) {
                if (e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException) throw e
                not += a.midi.map { Blocks.NotCarried(Blocks.What.VALUE, Blocks.Why.REFUSED, it.source, it.number, it.part, it.param, why(e, brief = true)) }
            }
        }
        return not.map { said(it, clip) }
    }

    /**
     * The copied block into the cell, free or taken: the model (and its cab) is asked for as when a block is added or its
     * model changed, then each value that differs is set as a turned knob sets it, then on or off, then what was assigned
     * to the copy (`carry`). When the unit refuses the model the cell stays as it was, with all that is assigned to it, and
     * the screen says why it may have been.
     */
    fun pasteBlock(cell: Int) {
        if (changing) return
        val clip = _clip.value ?: return
        if (unknownFirmware()) return
        val app = getApplication<Application>()
        _state.update { it.copy(selected = cell, moving = 0, end = 0) }
        here { s ->
            fun at() = s.preset().let { p -> p.blocks.firstOrNull { it.cell == cell } to p }
            val name = catalog[clip.model]?.name ?: "#${clip.model}"
            fun cost(model: Int, cab: Int) = (catalog[model]?.cost ?: 0) + (catalog[cab]?.cost ?: 0)
            val (before, was) = at()
            theirs(cell)
            val refusal = try { if (!clip.sameModel(before)) s.setModel(cell, clip.model, clip.cab); null } catch (e: RefusedException) { e }
            // the block is in. What the unit put on it by itself goes in a whole write, which it may not take (two blocks in one column):
            // no command takes a block out alone then, so the paste goes on to its end and says that this stayed
            var stayed: String? = null
            if (refusal == null && !clip.sameModel(before)) s.preset().let { now -> Blocks.asItWas(now, was, cell).let { if (it !== now) try { s.write(it) } catch (e: Exception) {
                if (e !is RefusedException && e !is br.app.hxpad.core.NotAppliedException) throw e
                stayed = app.getString(R.string.block_paste_own_stayed, name, why(e, brief = true))
            } } }
            val (b, p) = if (refusal == null) at() else null to null
            val lack = refusal?.let { lack(s, it, cell, clip.model, clip.cab) }
            val said = when {
                lack != null -> app.getString(lack.paste, name)
                refusal != null -> {
                    val room = !refusal.noDsp && Blocks.fits(_state.value.dsp, cost(clip.model, clip.cab), _state.value.runs.dspLimit, before?.let { cost(it.model, it.secondModel) } ?: 0)
                    app.getString(if (room) R.string.block_paste_refused else R.string.block_paste_no_dsp, name) + (if (refusal.noDsp) "" else "\n\n" + why(refusal))
                }
                b == null || p == null || !clip.sameModel(b) -> app.getString(R.string.block_paste_failed, name)
                else -> {
                    val refused = setEach(s, cell, clip.model, 0, Blocks.changes(b.values, clip.values)) +
                        (if (clip.cab >= 0) setEach(s, cell, clip.cab, 1, Blocks.changes(b.second, clip.second)) else emptyList())
                    val on = Blocks.onNow(clip, snapshotNow(s, p))
                    if (b.on != on) s.setOn(cell, on)
                    val not = carry(s, cell, clip, replaced = before != null)
                    listOfNotNull(
                        if (refused.isEmpty()) null else app.getString(R.string.block_paste_values, name) + "\n• " + refused.joinToString("\n• "), stayed,
                        if (not.isEmpty()) null else app.getString(R.string.block_paste_not_carried, name) + "\n• " + not.joinToString("\n• ")).joinToString("\n\n")
                }
            }
            if (said.isNotEmpty()) _state.update { it.copy(notice = said) }
            refresh(s)
        }
    }

    /** The settings of an end of the chain, the split or the mixer, copied: the split's kind or the input's source, and the values. */
    data class EndClip(val model: Int, val values: List<Mp>)
    private val _endClips = MutableStateFlow<Map<Int, EndClip>>(emptyMap())
    /** What is copied of [IN], [OUT], [SPLIT] and [MERGE], one of each at most; it goes from preset to preset until let go. */
    val endClips: StateFlow<Map<Int, EndClip>> get() = _endClips

    private fun endNow(st: UiState, end: Int): EndClip? = when (end) {
        IN -> EndClip(st.inputSource, st.input)
        OUT -> EndClip(0, st.output)
        SPLIT -> st.split?.let { EndClip(it.model, it.values) }
        else -> st.merge?.let { EndClip(it.model, it.values) }
    }
    fun copyEnd(end: Int) { if (!changing) endNow(_state.value, end)?.let { c -> _endClips.update { it + (end to c) } } }
    fun forgetEnds() { _endClips.value = emptyMap() }

    /** Which of the copied ones this preset has a place for and does not hold already. */
    fun endsToPaste(st: UiState, clips: Map<Int, EndClip>) = clips.filter { (end, c) -> endNow(st, end).let { it != null && it != c } }.keys

    /**
     * What was copied, into the same places of this preset. Where the split and the mixer sit stays this preset's own: that is
     * about its blocks. The mixer's values go as turned knobs do, the rest in one write of the edit buffer.
     */
    fun pasteEnds(ends: Set<Int>) {
        if (changing || unknownFirmware()) return
        val clips = _endClips.value.filterKeys { it in ends }; val on = visits
        edit { s ->
            if (!still(s, on)) return@edit
            saying {
                val p = s.preset()
                val parted = p.blocks.any { it.row == 1 }
                var q = p
                clips[IN]?.let { q = q.withInputSource(it.model).withEndValues(0, it.values) }
                clips[OUT]?.let { q = q.withEndValues(9, it.values) }
                clips[SPLIT]?.takeIf { parted }?.let { q = q.withSplit(it.model, it.values) }
                if (q !== p) s.write(q)
                clips[MERGE]?.takeIf { parted }?.let { c ->
                    val now = p.routing(Preset.MERGE)?.values.orEmpty()
                    c.values.forEachIndexed { i, v -> if (i in now.indices && now[i] != v) { s.setValue(Preset.MERGE, i, v); touched = true } }
                }
            }
            refresh(s)
        }
    }

    fun startMove(cell: Int) = _state.update { it.copy(moving = if (it.moving == cell) 0 else cell) }

    /** Only to a free cell: a move onto a taken one has left a unit's live state broken until a power cycle. */
    fun moveTo(to: Int) {
        if (changing) return
        val st = _state.value
        val from = st.moving
        if (from == 0 || st.blocks.any { it.cell == to }) return _state.update { it.copy(moving = 0) }
        _state.update { it.copy(moving = 0, selected = to) }
        here { s -> s.move(from, to); theirs(to, from); refresh(s) }
    }

    /** A block dragged from one cell and let go over another: it moves there when that one is free. */
    fun drop(from: Int, to: Int) {
        if (changing) return
        if (_state.value.blocks.none { it.cell == from } || _state.value.blocks.any { it.cell == to }) return
        _state.update { it.copy(moving = 0, selected = if (it.selected == from) to else it.selected) }
        here { s -> s.move(from, to); theirs(to, from); refresh(s) }
    }

    /** What the unit holds goes into [slot], unless it is no longer the preset [from] the user was asked about: then nothing is saved. */
    fun save(slot: Int, name: String, from: Int = _state.value.preset) = edit { s ->
        val done = saveFrom(s, from, slot, name)
        if (done) { val names = s.presetNames(); _state.update { it.copy(names = names) } }
        refresh(s, renumbered = done)
    }

    /** Whether it was saved; if not, the user is told why, and what is edited still counts as edited. */
    private fun saveFrom(s: Session, from: Int, slot: Int, name: String, failed: (Exception) -> Unit = {}): Boolean {
        if (s.current().preset != from) { presetChanged(); return false }
        try {
            // a preset this firmware opened with none of its blocks (a model it lacks, over the DSP limit): saved, nothing of it would be left
            if (asLoaded?.blocks?.isEmpty() == true && s.stored(from)?.let { runCatching { emptied(Preset.decode(it), s.preset()) }.getOrDefault(false) } == true) {
                _state.update { it.copy(message = getApplication<Application>().getString(R.string.save_opened_empty)) }; return false
            }
            s.save(slot, name, stay = _state.value.visits, from = from)
        } catch (e: Exception) {
            if (e !is ProtocolException && e !is RefusedException) throw e
            // nothing went out: no save the unit might have made
            if (e is ProtocolException && e.limit == ProtocolException.Limit.LEFT) { presetChanged(); return false }
            failed(e)
            _state.update { it.copy(message = why(e)) }; return false
        }
        live?.history?.saved()
        touched = false
        return true
    }

    /** Another name for any preset of the list, loaded or not. */
    fun renamePresetAt(slot: Int, name: String) {
        if (slot == _state.value.preset) return renamePreset(name)
        jobs += { s -> saying { s.rename(slot, name) }; val names = s.presetNames(); _state.update { it.copy(names = names) } }
    }

    /** Set by the screen that owns the file pickers: asks where to save a file of this name, and which file to open. */
    var askSave: (String) -> Unit = {}
    var askOpen: () -> Unit = {}
    /** What the file picker was opened for: a preset ([slot]), the whole setlist or one IR; [name]: what was there then. [run] is null when it was asked before Android ended the app. */
    private class Export(val slot: Int, val name: String = "", val hlx: Boolean = false, val bundle: Boolean = false, val ir: Int = 0, val run: Run? = null)
    @Volatile private var exporting: Export? = saved.get<String>(EXPORT)?.split(',', limit = 5)?.takeIf { it.size == 5 }
        ?.let { p -> runCatching { Export(p[0].toInt(), p[4], p[1].toBoolean(), p[2].toBoolean(), p[3].toInt()) }.getOrNull() }

    /** The picker for a file of this name is opened, and what it is for is kept: Android may end the app while the picker is in front. */
    private fun askSave(e: Export, file: String) {
        exporting = e
        // the demonstration ends with the app: nothing of it is to be written from a unit
        saved[EXPORT] = if (demo) null else "${e.slot},${e.hlx},${e.bundle},${e.ir},${e.name}"
        askSave(file)
    }

    private fun isEmpty(uri: Uri) = runCatching { getApplication<Application>().contentResolver.openInputStream(uri)?.use { it.read() } == -1 }.getOrDefault(false)
    private fun delete(uri: Uri) = getApplication<Application>().throwAway(uri)

    /** Nothing will be written at the place the user picked: the empty file the picker made there is not left behind, and the user is told. */
    private fun nothingFor(uri: Uri?, said: Int) {
        _state.update { it.copy(notice = getApplication<Application>().getString(said)) }
        if (uri != null) thread(name = "file") { if (isEmpty(uri)) delete(uri) }
    }

    /**
     * [work] for a place or a file that came back from Android's picker: at once with the unit connected. When Android ended the
     * app behind the picker the unit is on its way back, and is waited for. [made]: the file the picker made, for something to be written in it.
     */
    private fun onceThere(made: Uri?, work: () -> Unit) {
        when (_state.value.link) {
            Link.Connected -> work()
            Link.Connecting -> thread(name = "file") {
                val end = System.currentTimeMillis() + THERE_MS
                while (_state.value.link == Link.Connecting && System.currentTimeMillis() < end) Thread.sleep(50)
                if (_state.value.link == Link.Connected) work() else nothingFor(made, R.string.not_connected)
            }
            else -> nothingFor(made, R.string.not_connected)
        }
    }

    private val _told = MutableStateFlow<Pair<Int, String>?>(null)
    /** What was just done, said for a moment and gone by itself: the text, with a number that is new each time. */
    val told: StateFlow<Pair<Int, String>?> get() = _told
    fun tell(text: String) = _told.update { (it?.first ?: 0) + 1 to text }
    private fun tellCopied(what: String) = tell(getApplication<Application>().getString(R.string.copied, what))

    fun clearNotice() = _state.update { it.copy(notice = "") }

    /** A preset of the list to a file, as the unit stores it (the format of the backup's presets). */
    fun exportPreset(slot: Int, hlx: Boolean = false) {
        val name = _state.value.names.getOrNull(slot).orEmpty().replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifEmpty { "preset" }
        askSave(Export(slot, _state.value.names.getOrNull(slot).orEmpty(), hlx = hlx, run = live), "%03d %s.%s".format(slot, name, if (hlx) "hlx" else "hxp"))
    }

    /** Every preset the unit stores as one setlist file of HX Edit, or as a bundle with that setlist in it. */
    fun exportSetlist(bundle: Boolean = false) {
        if (unknownFirmware()) return
        askSave(Export(SETLIST, bundle = bundle, run = live), if (bundle) "HXpad.hlb" else "HXpad.hls")
    }

    /**
     * The setlist is written only when it reads back the same: the file is opened again and each preset in it is compared with
     * the one stored, as a restore would compare them. One that would not come back the same stops it, and is named.
     */
    private fun setlistTo(uri: Uri, bundle: Boolean) {
        val app = getApplication<Application>()
        val names = _state.value.names
        long({ it.copy(backup = 0 to names.size, listing = true) }, { it.copy(backup = null, listing = false) }) { s ->
            onlyRead()
            var written = false
            // a file that was there before, picked to be written over, is the user's: only one the picker just made may go
            val made = isEmpty(uri)
            val said = try {
                val docs = names.indices.map { i -> _state.update { it.copy(backup = i to names.size) }; s.stored(i) }
                val presets = docs.map { d -> d?.let(Preset::decode) }
                val wrong = ArrayList<Int>()
                @Suppress("UNCHECKED_CAST")
                val data = presets.mapIndexed { i, p -> p?.let {
                    try { (br.app.hxpad.core.Json.parse(Hlx.write(it, names[i], hlxModels, System.currentTimeMillis() / 1000)) as Map<String, Any?>)["data"] as Map<String, Any?> }
                    catch (e: Hlx.Refused) { wrong += i; null }
                } }
                val text = Hls.write("HXpad", data, bundle)
                val back = if (data.all { it == null }) emptyList() else Hls.open(text)!!.backup.presets.associateBy { it.slot }.let { read ->
                    presets.indices.filter { i -> data[i] != null && (read[i]?.let { e -> HxbRestore.item(e, { presets[i]?.withRows(Preset.PARALLEL)?.encode() }, names, hlxModels) }?.let { it.file == null || it.need == HxbRestore.Need.WRITE } != false) }
                }
                val bad = (wrong + back).sorted()
                if (bad.isNotEmpty()) app.getString(R.string.setlist_not_same, bad.size, bad.take(8).joinToString("\n• ") { "%03d %s".format(it, names[it]) })
                else {
                    (app.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(app.getString(R.string.why_file))).use { it.write(text.toByteArray(Charsets.UTF_8)) }
                    written = true
                    val own = presets.flatMap { it?.blocks.orEmpty() }.mapNotNull { b -> Firmware.OWN_BLOCKS.firstOrNull { it.id == b.model }?.name }.distinct()
                    app.getString(R.string.setlist_done, data.count { it != null }) + withoutMore(presets.indices.filter { presets[it]?.hasMoreSnapshots == true }) + withoutRows(presets.indices.filter { presets[it]?.playsInSeries == true }) + if (own.isEmpty()) "" else "\n\n" + app.getString(R.string.export_own_block, own.joinToString())
                }
            } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            // the picker made the file before anything was known: an empty one is not left behind
            if (!written && made) delete(uri)
            _state.update { it.copy(notice = said) }
        }
    }

    /** HX Edit's formats have three snapshots: what is said of presets that have six. */
    private fun withoutMore(slots: List<Int>): String = if (slots.isEmpty()) "" else "\n\n" + getApplication<Application>().getString(R.string.export_no_second, slots.joinToString { "%03d".format(it) })

    /** Nor do they say that the rows run in series or with a tail. */
    private fun withoutRows(slots: List<Int>): String = if (slots.isEmpty()) "" else "\n\n" + getApplication<Application>().getString(R.string.export_no_rows, slots.joinToString { "%03d".format(it) })
    private val Preset.playsInSeries get() = rows != Preset.PARALLEL && blocks.any { it.row == 1 }

    /** For the assistant: what the save window is followed by, at a file already made for it, empty. */
    internal fun exportPresetAt(uri: Uri, slot: Int, hlx: Boolean) = presetTo(uri, slot, hlx)
    internal fun exportSetlistAt(uri: Uri, bundle: Boolean) { if (!unknownFirmware()) setlistTo(uri, bundle) }
    internal fun exportIrAt(uri: Uri, slot: Int, name: String) = irTo(uri, Export(IR_FILE, name, ir = slot, run = live))

    fun exportTo(uri: Uri?) {
        val e = exporting
        exporting = null; saved[EXPORT] = null
        if (uri == null) return
        if (e == null) return nothingFor(uri, R.string.export_again)
        onceThere(uri) {
            // asked for in this session, it is of what the list showed; in another, only what still has the name it had then
            val same = e.run === live || e.slot < 0 || _state.value.names.getOrNull(e.slot) == e.name
            when {
                !same -> nothingFor(uri, R.string.export_again)
                e.slot == SETLIST -> if (unknownFirmware()) thread(name = "file") { if (isEmpty(uri)) delete(uri) } else setlistTo(uri, e.bundle)
                e.slot == IR_FILE -> irTo(uri, e)
                else -> presetTo(uri, e.slot, e.hlx)
            }
        }
    }

    private fun presetTo(uri: Uri, slot: Int, exportingHlx: Boolean) {
        val app = getApplication<Application>()
        long { s ->
            onlyRead()
            val made = isEmpty(uri)
            val said = try {
                val doc = s.stored(slot) ?: throw java.io.IOException("the unit gave no preset for position $slot")
                val preset = Preset.decode(doc)                     // what is written is a preset this app can read back
                val bytes = if (!exportingHlx) doc else Hlx.write(preset, _state.value.names.getOrNull(slot).orEmpty(), hlxModels, System.currentTimeMillis() / 1000).toByteArray(Charsets.UTF_8)
                (app.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(app.getString(R.string.why_file))).use { it.write(bytes) }
                // HX Edit's definitions have no block of HXtra's own
                val own = if (!exportingHlx) emptyList() else preset.blocks.mapNotNull { b -> Firmware.OWN_BLOCKS.firstOrNull { it.id == b.model }?.name }.distinct()
                app.getString(R.string.export_done, slot) + withoutMore(listOf(slot).filter { exportingHlx && preset.hasMoreSnapshots }) + withoutRows(listOf(slot).filter { exportingHlx && preset.playsInSeries }) + if (own.isEmpty()) "" else "\n\n" + app.getString(R.string.export_own_block, own.joinToString())
            } catch (e: Exception) { if (made) delete(uri); app.getString(R.string.file_failed, why(e)) }
            _state.update { it.copy(notice = said) }
        }
    }

    /** The catalog as the reader and the writer of HX Edit's files ask it. */
    private val hlxModels = object : Hlx.Models {
        override fun symbol(id: Int) = catalog[id]?.symbol
        override fun name(id: Int) = catalog[id]?.name ?: "$id"
        override fun category(id: Int) = catalog[id]?.category.orEmpty()
        override fun knobs(id: Int) = catalog[id]?.knobs?.map { it.id } ?: emptyList()
        override fun find(symbol: String) = catalog.id(symbol)
        override fun default(id: Int, knob: Int): Any? = catalog[id]?.knobs?.getOrNull(knob)?.let { if (it.type == "bool") it.default != 0f else it.default.toDouble() }
    }

    /** What did not come from a file, in the user's language; the model and knob names in it stay as the unit has them. */
    private fun said(l: Hlx.Left): String {
        val app = getApplication<Application>()
        val text = when (l.what) {
            Hlx.What.SECOND_DSP -> app.getString(R.string.left_second_dsp)
            Hlx.What.MORE_SNAPSHOTS -> app.getString(R.string.left_more_snapshots)
            Hlx.What.BLOCK -> Firmware.OWN_BLOCKS.firstOrNull { Hlx.family(it.symbol).first == l.a }?.let { app.getString(R.string.left_own_block, it.name) }
                ?: app.getString(R.string.left_block, l.a)
            Hlx.What.BLOCK_REFUSED -> app.getString(R.string.left_block_refused, l.a)
            Hlx.What.CAB -> app.getString(R.string.left_cab, l.a)
            Hlx.What.PLACE -> app.getString(R.string.left_place, l.a)
            Hlx.What.KNOB -> return app.getString(R.string.left_knob, l.a, l.b)
            Hlx.What.VALUE -> app.getString(R.string.left_value, l.a)
            Hlx.What.SPLIT -> app.getString(R.string.left_split, l.a)
            Hlx.What.SWITCH -> app.getString(R.string.left_switch, l.a)
            Hlx.What.CONTROLLER -> app.getString(R.string.left_controller, l.a)
            Hlx.What.COMMAND -> app.getString(R.string.left_command, l.a)
            Hlx.What.INPUT_SOURCE -> app.getString(R.string.left_input_source)
            Hlx.What.BYPASS_VOLUME -> app.getString(R.string.left_bypass_volume, l.a)
            Hlx.What.SNAPSHOT_DISABLE -> app.getString(R.string.left_snapshot_disable, l.a)
            Hlx.What.TRAILS -> app.getString(R.string.left_trails, l.a)
            Hlx.What.MIC -> app.getString(R.string.left_mic, l.a)
            Hlx.What.TEMPO -> app.getString(R.string.left_tempo)
            Hlx.What.INPUT -> app.getString(R.string.left_input)
            Hlx.What.ROUTING -> app.getString(R.string.left_routing)
        }
        // the second detail is why: what the unit or the preset answered
        return if (l.b.isEmpty()) text else "$text (${l.b})"
    }

    /** A value of a file (a Boolean or a number) as the knob takes it. */
    private fun typed(k: Catalog.Knob, v: Any): Mp = when (k.type) {
        "bool" -> Mp.Bool(if (v is Boolean) v else (v as Double) != 0.0)
        "int" -> Mp.Int(if (v is Boolean) (if (v) 1 else 0) else Math.round(v as Double))
        else -> Mp.F32(if (v is Boolean) (if (v) 1f else 0f) else (v as Double).toFloat())
    }

    /**
     * A preset file of HX Edit built in the edit buffer by the unit itself: the buffer is emptied, each block is asked for
     * by its model and given its values one by one (which model and which knob a file's names are is core's to say:
     * `Hlx.plan`). The rest is written into the preset in one go (`Hlx.dress`): the footswitches, the controllers with each
     * snapshot's values, the Instant commands, the tempo, the input. What only the unit makes is then asked of it by the
     * commands the app already has for them (`Hlx.asked`): a value moved by a MIDI CC, a footswitch's or a pedal's command.
     * Then each snapshot's blocks on and off. Returns what could not be carried over, for the user to read. Nothing of the
     * preset that was in the buffer stays: what the file is silent about comes out as on an empty position (`HxbRestore.blank`).
     * `bare`, for a whole restore, which saves what is built: what the unit refuses is an error, not a detail left out.
     */
    private fun build(s: Session, file: Hlx.Preset, bare: Boolean = false): List<Hlx.Left> {
        // one preset for the player to hear goes on without what the unit refuses; what will be saved over a stored one does not
        fun tried(what: () -> Unit) { try { what() } catch (e: Exception) { if (bare) throw e } }
        val plan = Hlx.plan(file, hlxModels)
        val left = (file.left + plan.left).toMutableList()
        // an on/off by MIDI CC is the unit's own to take away
        s.preset().controllers.filter { it.bypass && it.source == Preset.MIDI_CC }.forEach { c -> tried { s.setBypassCc(c.cell, 0) } }
        val p = HxbRestore.blank(s.preset(), hlxModels)       // its rows in parallel: what such a file means
        ours = emptySet()
        s.write(p, whole = true)          // in the first bank from here on, whatever played, and with no snapshots 4 to 6
        val placed = HashMap<Pair<Int, Int>, Int>()
        for (b in plan.blocks) {
            val name = catalog[b.model]?.name ?: b.block.model
            try { s.setModel(b.cell, b.model, b.cab) } catch (e: RefusedException) {
                    val lack = lack(s, e, b.cell, b.model, b.cab)
                    left += Hlx.Left(Hlx.What.BLOCK_REFUSED, name, lack?.let { getApplication<Application>().getString(it.why) } ?: why(e)); continue }
            placed[b.block.path to b.block.position] = b.cell
            for (v in b.values) {
                val k = catalog[if (v.part == 0) b.model else b.cab]?.knobs?.getOrNull(v.index)?.takeIf { !it.hidden } ?: continue
                try { s.setValue(b.cell, v.index, typed(k, v.value), v.part) } catch (e: RefusedException) { left += Hlx.Left(Hlx.What.VALUE, "$name: ${v.knob} = ${v.value}", why(e)) }
            }
            if (!b.block.on) s.setOn(b.cell, false)
        }
        // the unit gives some blocks a pedal and a footswitch as it makes them (a volume, a pan, a wah): the file says what is there
        s.preset().let { now -> HxbRestore.unassigned(now).let { if (it !== now) s.write(it) } }
        // the split and the merge exist once the second row holds a block
        if (placed.keys.any { it.first == 1 }) {
            file.split?.let { r ->
                val id = catalog.id(r.model); val knobs = catalog[id ?: -1]?.knobs
                if (id == null || knobs == null) left += Hlx.Left(Hlx.What.SPLIT, r.model) else {
                    s.write(s.preset().withSplit(id, knobs.map { k -> typed(k, r.values[k.id] ?: k.default.toDouble()) }))
                }
            }
            file.join?.let { r ->
                val knobs = catalog[151]?.knobs ?: return@let
                for ((name, v) in r.values) { val i = knobs.indexOfFirst { it.id == name }; if (i >= 0) tried { s.setValue(Preset.MERGE, i, typed(knobs[i], v)) } }
            }
        }
        // the rest of what the file says, in one writing of the preset
        val (q, more) = Hlx.dress(s.preset(), file, hlxModels)
        left += more
        s.write(q)
        // what the unit makes itself; one it refuses stays unmade, and `finish` says so
        val asked = Hlx.asked(q, file, hlxModels)
        for (m in asked.controllers) try { s.assignController(m.cell, m.index, Preset.MIDI_CC, m.cc); touched = true } catch (e: RefusedException) { if (bare) throw e }
        for (c in asked.commands) try { s.setCommand(c.slot, c.type, c.values); touched = true } catch (e: RefusedException) { if (bare) throw e }
        if (asked.controllers.isNotEmpty() || asked.commands.isNotEmpty()) {
            val made = s.preset()
            val (finished, rest) = Hlx.finish(made, file, hlxModels)
            left += rest
            if (finished !== made) s.write(finished)
        }
        // each snapshot's blocks on and off: recalled, then set, as a player would
        file.snapshots.forEachIndexed { i, snap ->
            if (!snap.valid) {
                if (snap.name.isNotBlank()) tried { s.renameSnapshot(i, snap.name.take(10)) }
                return@forEachIndexed
            }
            s.recallSnapshot(i)
            if (snap.name.isNotBlank()) tried { s.renameSnapshot(i, snap.name.take(10)) }
            val now = s.preset().blocks.associate { it.cell to it.on }
            for ((where, on) in snap.states) { val at = placed[where] ?: continue; if (now[at] != on) s.setOn(at, on) }
        }
        if (file.snapshots.getOrNull(file.current)?.valid == true) s.recallSnapshot(file.current)
        // the snapshots by what the file says, not by what was read between two of them; a preset to be saved is settled as it is
        if (!bare) s.preset().let { now -> Hlx.settled(now, file, hlxModels).let { if (it !== now) s.write(it) } }
        return left
    }

    /**
     * A preset of a file into the edit buffer, in the place of the loaded one: the unit stays on the same position, and snapshots
     * 4 to 6 are the file's or none ([Session.write], whole). It is one step of undo, which brings back also the 4 to 6 the
     * preset has in its slot; what was changed in them and not saved is gone, as the rest of an unsaved preset is.
     */
    private fun inPlace(s: Session, of: Preset? = null, work: () -> Unit) {
        keepOpenEdits(s)
        _state.update { it.copy(wish = null) }      // two lines asked for were for the preset that was there
        val run = live
        val h = run?.history
        if (s.banks == null || h == null) return work()
        step(run, s)
        fun has() = s.snapBanks()?.let { it.second to it.third }
        val had = has()
        if (s.banks?.other == true) s.preset().let { h.rebase(it.snapshot, it) }
        // the slot's, or those of a preset that came here before and was not saved
        val kept = if (s.banks?.more != true) null else h.guest.let { g -> if (g != null) g.doc else s.stored(s.current().preset)?.let(Preset::decode)?.openingFirst() }
        // those banks go by the numbers and the cells of the preset in the slot
        fun laid(p: Preset) = p.blocks.map { Triple(it.cell, it.model, it.secondModel) }.toSet() to p.controllers.map { listOf(it.index, it.cell, it.part, it.param, it.source) }.toSet()
        h.secondBank(kept?.secondBank, kept?.thirdBank, kept?.takeIf { laid(it) != laid(s.preset()) })
        try { work() } catch (e: Exception) {
            // it did not come: what plays is what played, and the next reading is compared with that
            runCatching { if (has() == had) { h.sameSecondBank(); if (s.banks?.other == true) h.rebase(s.banks!!.current, s.preset(asPlayed = true)) } }
            throw e
        }
        run.asked = true
        s.snapBanks()
        step(run, s)
        h.came(of?.secondBank, of?.thirdBank, of)
    }

    /** One of the unit's own documents that way; what the screen says once it is there. */
    private fun inPlace(s: Session, doc: ByteArray): String {
        val p = taken(Preset.decode(doc)).openingFirst()
        inPlace(s, p) { ours = emptySet(); s.write(p, whole = true) }
        val app = getApplication<Application>()
        return app.getString(R.string.import_done) + if (Backup.lacks(s, p)) "\n\n" + app.getString(R.string.import_no_second) else ""
    }
    private fun inPlace(s: Session, file: Hlx.Preset): String {
        var left = emptyList<Hlx.Left>()
        inPlace(s) { left = build(s, file) }
        return imported(left)
    }

    /**
     * For the assistant, on the session's thread: a preset document of the app's own into a position, the way a restore writes
     * one, the unit staying on it. True when what the position then holds is what was written.
     */
    internal fun putPreset(s: Session, slot: Int, name: String, doc: ByteArray): Boolean {
        val wanted = taken(Preset.decode(doc)).encode()
        keepOpenEdits(s)
        try {
            s.restore(slot, name, wanted)
            return Backup.arrived(s, slot, wanted)
        } finally {
            touched = false
            val names = s.presetNames()
            _state.update { it.copy(names = names, selected = 0, end = 0) }
            live?.history?.clear()      // the buffer was taken elsewhere: its steps are gone
            refresh(s)
        }
    }

    /** A preset file into the edit buffer: it sounds at once and is not saved anywhere until the user saves it. */
    fun importPreset(uri: Uri?) {
        if (uri == null) return
        onceThere(null) { if (!unknownFirmware()) importFrom(uri) }
    }

    private fun importFrom(uri: Uri) {
        val app = getApplication<Application>()
        long { s ->
            val said = try {
                val doc = app.readWhole(uri)
                if (isFirmware(doc)) throw FirmwareFile()
                // a backup made here is a zip of the unit's presets: its list is shown, and the one picked comes in
                if (doc.size > 4 && doc[0] == 'P'.code.toByte() && doc[1] == 'K'.code.toByte()) {
                    val got = Backup.open(doc)
                    if (got.presets.isEmpty()) throw java.io.IOException(app.getString(R.string.why_no_presets))
                    opened = got; openedHxb = null
                    _state.update { it.copy(restore = got.presets.map { p -> "%03d  %s".format(p.slot, p.name).trim() to p.doc }, restoreWhole = true, restoreList = false, restoreOne = false) }
                    ""
                } else
                // a whole backup made by HX Edit: its presets are listed the same way, and the one picked comes in as a file of HX Edit does
                if (Hxb.isOne(doc)) {
                    val got = Hxb.open(doc)
                    if (got.presets.isEmpty()) throw java.io.IOException(app.getString(R.string.why_no_presets))
                    openedHxb = got; opened = null
                    _state.update { it.copy(restore = got.presets.map { p -> "%03d  %s".format(p.slot, p.name).trim() to NO_DOC }, restoreSettings = got.settings.isNotEmpty(), restoreWhole = false, restoreList = false, restoreOne = false) }
                    ""
                } else
                // HX Edit's files are text (JSON); the unit's own are its document
                if (doc.firstOrNull { !it.toInt().toChar().isWhitespace() } == '{'.code.toByte()) doc.toString(Charsets.UTF_8).let { text ->
                    // a setlist or a bundle of them is listed like a backup's presets; a preset file goes into the edit buffer
                    val list = Hls.open(text)
                    if (list == null) Hlx.read(text).let { file -> opening(s) { inPlace(it, file) } } else {
                        openedHxb = list.backup; opened = null
                        _state.update { it.copy(restore = list.backup.presets.map { p -> "%03d  %s".format(p.slot, p.name).trim() to NO_DOC }, restoreWhole = false, restoreList = true, restoreOne = list.setlists > 1) }
                        ""
                    }
                }
                else {
                opening(s) { inPlace(it, doc) }
                }
            } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            _state.update { it.copy(notice = said, selected = 0, end = 0) }
            refresh(s)
        }
    }

    /** What the screen says once a file of HX Edit is in the edit buffer: that it is, and what of it did not come. */
    private fun imported(left: List<Hlx.Left>): String {
        val app = getApplication<Application>()
        return app.getString(R.string.import_done) + if (left.isEmpty()) "" else "\n\n" + app.getString(R.string.import_left) + "\n• " + left.map { said(it) }.distinct().joinToString("\n• ")
    }

    /** the backup whose list is on the screen: the app's own, or HX Edit's */
    private var opened: Backup.Opened? = null
    private var openedHxb: Hxb.Opened? = null

    /** The entry of the opened backup's list that was tapped: its preset goes into the edit buffer. */
    fun pickRestore(index: Int) {
        val entry = openedHxb?.presets?.getOrNull(index) ?: return restorePreset(_state.value.restore.getOrNull(index)?.second)
        val app = getApplication<Application>()
        _state.update { it.copy(restore = emptyList()) }
        openedHxb = null
        jobs += { s ->
            val said = try { Hlx.of(entry.data).let { file -> opening(s) { inPlace(it, file) } } } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            _state.update { it.copy(notice = said, selected = 0, end = 0) }
            refresh(s)
        }
    }

    /**
     * The whole opened backup back into the unit: presets into their slots, then the Global Settings. The VOLUME knob's level is
     * left as it is (a level from another day could come back loud). The preset that was loaded is loaded again at the end,
     * since its slot may have changed under it.
     */
    fun restoreAll() {
        if (unknownFirmware()) return
        openedHxb?.let { return restoreHxb(it) }
        val backup = opened ?: return
        val app = getApplication<Application>()
        long({ it.copy(restore = emptyList(), backup = 0 to backup.irs.size + backup.presets.size + 1, restoring = true) }, { kept.group = null; it.copy(backup = null, restoring = false) }) { s ->
            if (opened === backup) opened = null
            // before anything is written, and outside the group
            keepOpenEdits(s)
            kept.beginGroup()
            val was = runCatching { s.current().preset }.getOrNull()
            val said = try {
                val r = Backup.restore(s, backup, s.presetNames(), setOf(VOLUME), ::taken, ::why) { done, of -> _state.update { st -> st.copy(backup = done to of) } }
                val stop = r.stopped
                (if (stop == null) app.getString(R.string.restore_done, r.presets, r.presetsSame, r.settings, r.settingsSame, r.irs, r.irsSame)
                 else app.getString(R.string.restore_stopped, stop.first, stop.second, r.presets, r.presetsSame, r.presetsLeft, r.irs, r.irsSame, r.irsLeft, r.settings, r.settingsSame, r.settingsLeft)) +
                    (if (r.refused.isEmpty()) "" else "\n\n" + app.getString(R.string.restore_refused) + "\n• " + r.refused.joinToString("\n• ")) +
                    if (backup.unread.isEmpty()) "" else "\n\n" + app.getString(R.string.restore_unread) + "\n• " + backup.unread.joinToString("\n• ")
            } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            // each preset written leaves the unit on its slot: back to the one that was loaded, however the restore ended
            runCatching { s.select(was ?: s.current().preset) }
            val names = runCatching { s.presetNames() }.getOrNull()
            val irs = if (backup.irs.isEmpty()) null else runCatching { s.irs() }.getOrNull()
            _state.update { it.copy(backup = null, restoring = false, notice = said, selected = 0, end = 0, names = names ?: it.names, irs = irs ?: it.irs) }
            live?.history?.clear()      // the buffer was taken elsewhere: its steps are gone
            refresh(s)
        }
    }

    /**
     * Every preset of HX Edit's backup that differs into its slot: built in the edit buffer as one picked from the list is,
     * then saved the way the app's own backup is ([Session.restore]). Then the Global Settings that differ, as the app's own
     * backup writes them; one with a value the unit's menu does not offer is left out and told. The first failure ends it, and the screen says where, what was restored and what was
     * not. The preset that was loaded is loaded again at the end, however it ended.
     */
    private fun restoreHxb(backup: Hxb.Opened) {
        val app = getApplication<Application>()
        openedHxb = null
        long({ it.copy(restore = emptyList(), backup = 0 to backup.presets.size, restoring = true) }, { kept.group = null; it.copy(backup = null, restoring = false) }) { s ->
            keepOpenEdits(s)
            kept.beginGroup()
            val had = s.presetNames()
            var read: Pair<Int, ByteArray?>? = null
            val was = runCatching { s.current().preset }.getOrNull()
            val said = try {
                val r = HxbRestore.run(backup, object : HxbRestore.Target {
                    override fun stored(slot: Int) = s.stored(slot).also { read = slot to it }
                    override fun build(file: Hlx.Preset): List<Hlx.Left> { s.makeWay(); return build(s, file, bare = true) }
                    override fun built() = s.preset()
                    override fun save(slot: Int, name: String, document: ByteArray) =
                        s.restore(slot, name, document, was = read?.takeIf { it.first == slot }?.let { Keeper.Was(it.second, had.getOrElse(slot) { "" }) })
                    override fun arrived(slot: Int, document: ByteArray) = Backup.arrived(s, slot, document)
                }, had, hlxModels, ::why) { done, of -> _state.update { st -> st.copy(backup = done to of) } }
                fun where(i: HxbRestore.Item) = "%03d %s".format(i.slot, i.name)
                val stop = r.stopped
                val (fits, odd) = backup.settings.entries.partition { (id, v) -> stockSettings.firstOrNull { it.id == id }?.takes(v) == true }
                val set = if (stop != null || fits.isEmpty()) null else Backup.restore(s, Backup.Opened(emptyList(), fits.associate { it.key to it.value }), emptyList(), setOf(VOLUME), why = ::why) { _, _ -> }
                val notSet = set?.refused.orEmpty() + (if (set == null) emptyList() else odd.map { "setting ${it.key}" }) + listOfNotNull(set?.stopped?.let { "${it.first}: ${it.second}" })
                (if (stop == null) (if (set == null) app.getString(R.string.restore_hxb_done, r.written, r.same) else app.getString(R.string.restore_hxb_done_settings, r.written, r.same, set.settings, set.settingsSame)) +
                    (if (notSet.isEmpty()) "" else "\n\n" + app.getString(R.string.restore_refused) + "\n• " + notSet.joinToString("\n• "))
                 else app.getString(R.string.restore_hxb_stopped, where(stop.first), stop.second, r.written, r.same, r.untouched.size)) +
                    (if (r.skipped.isEmpty()) "" else "\n\n" + app.getString(R.string.restore_refused) + "\n• " + r.skipped.joinToString("\n• ") { (i, why) -> "${where(i)}: $why" }) +
                    if (r.partly.isEmpty()) "" else "\n\n" + app.getString(R.string.restore_hxb_partly) + "\n• " + r.partly.joinToString("\n• ") { (i, left) -> where(i) + ": " + left.map { said(it) }.distinct().joinToString("; ") }
            } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            runCatching { s.select(was ?: s.current().preset); touched = false }
            val names = runCatching { s.presetNames() }.getOrNull()
            _state.update { it.copy(backup = null, restoring = false, notice = said, selected = 0, end = 0, names = names ?: it.names) }
            live?.history?.clear()      // the buffer was taken elsewhere: its steps are gone
            refresh(s)
        }
    }

    /** One preset of the opened backup into the edit buffer (null: none, the list is closed). */
    fun restorePreset(doc: ByteArray?) {
        _state.update { it.copy(restore = emptyList()) }
        opened = null; openedHxb = null
        if (doc == null || doc === NO_DOC) return
        val app = getApplication<Application>()
        jobs += { s ->
            val said = try { opening(s) { inPlace(it, doc) } } catch (e: Exception) { app.getString(R.string.file_failed, why(e)) }
            _state.update { it.copy(notice = said, selected = 0, end = 0) }
            refresh(s)
        }
    }

    // ---- the app's own update, from the latest GitHub release

    val updater = AppUpdater(app)
    private var offered = 0L                    // the version code in the window
    @Volatile private var checking = false
    /** a bridge asked for a newer app while a quiet look was on its way */
    @Volatile private var checkAgain = false

    /**
     * Looks for a newer published version. On its own (the app opened or came back to the front): quiet when there is none, when
     * there is no internet, or when this version was put off or its window closed today. By hand (About): always answers. `needed`: the
     * bridge in use asks for a newer app, so a version put off is offered all the same.
     */
    fun checkUpdate(byHand: Boolean = false, needed: Boolean = false) {
        if (_state.value.update.let { it != null && it !is UpdateOffer.UpToDate }) return
        if (checking) { if (needed) checkAgain = true; return }
        checking = true
        if (byHand) _state.update { it.copy(updateChecking = true) }
        thread(name = "update-check") {
            try {
                val p = updater.published(if (byHand || needed) 0 else 10 * 60 * 1000L)
                when {
                    p == null -> if (byHand) _state.update { it.copy(notice = getApplication<Application>().getString(R.string.update_offline)) }
                    p.versionCode <= updater.installedCode -> { updater.clean(); if (byHand) _state.update { it.copy(update = UpdateOffer.UpToDate) } }
                    !byHand && !needed && (updater.declinedToday(p.versionCode) || closed == p.versionCode to today()) -> Unit
                    else -> { offered = p.versionCode; _state.update { it.copy(update = UpdateOffer.Available(p.versionName, p.notesSince(updater.installedCode))) } }
                }
            } finally {
                checking = false; _state.update { it.copy(updateChecking = false) }
                if (checkAgain) { checkAgain = false; checkUpdate(needed = true) }
            }
        }
    }

    /** "Not now": the same version is only offered again tomorrow. */
    fun declineUpdate() { updater.decline(offered); _state.update { it.copy(update = null) } }

    /** The window closed without "Not now": it comes back the next time the app opens, or tomorrow, not at every return to it. */
    fun closeUpdate() { closed = offered to today(); _state.update { it.copy(update = null) } }
    @Volatile private var closed = 0L to 0L          // the version whose window was closed, and the day
    private fun today() = System.currentTimeMillis() / 86_400_000L

    /** The app came to the front: an install left waiting on Android's screen can be asked for again, and a new version is looked for. */
    fun cameToFront() {
        visible = true
        if (_state.value.link == Link.Connected) meter.start()
        if (leftInstalling) { leftInstalling = false; installStopped() }
        checkUpdate()
    }
    /** The screen is not seen: the unit is still listened to, but not asked for what only a screen shows, and nothing is recorded. */
    fun leftFront() { visible = false; meter.stop(); leftInstalling = _state.value.update is UpdateOffer.Installing }
    @Volatile private var leftInstalling = false
    @Volatile private var visible = true

    /** Android did not take the update, or says nothing of it: Install can be tapped again. */
    fun installStopped() = _state.update { st -> (st.update as? UpdateOffer.Installing)?.let { st.copy(update = UpdateOffer.Ready(it.apk)) } ?: st }

    /**
     * Whether the bridge just connected to is older than the published one: it says its version right after the handshake, and one
     * that does not is from before they did. Quiet with no internet, and once a day for each version.
     */
    private fun askBridge(link: br.app.hxpad.core.NetLink) {
        val of = live; val b = bridge
        lastBridge = link
        thread(name = "bridge-version") {
            val runs = versionOf(link) ?: return@thread
            val published = updater.publishedBridge() ?: return@thread
            if (!br.app.hxpad.core.BridgeVersion.newer(published, runs) || updater.bridgeDeclinedToday(published)) return@thread
            // the session may be over by now, and the next one another bridge's
            synchronized(turn) { if (live === of) _state.update { if (it.bridgeUpdate != null) it else it.copy(bridgeUpdate = BridgeUpdate(runs, published, able = link.bridgeUpdates, bridge = b)) } }
        }
    }
    @Volatile private var lastBridge: br.app.hxpad.core.NetLink? = null
    /** whether the bridge of the last session said it is the ESP32 board, not a computer or a phone */
    internal val viaBoard: Boolean get() = lastBridge?.bridgeVersion?.startsWith("ESP32") == true
    private fun versionOf(link: br.app.hxpad.core.NetLink): String? {
        val end = System.currentTimeMillis() + BRIDGE_SAYS_MS
        while (link.bridgeVersion == null && System.currentTimeMillis() < end) Thread.sleep(50)
        return link.bridgeVersion
    }

    /** The window about the bridge was closed: put off, it is back tomorrow if the bridge is still the old one; after a failure, at the next connection. */
    fun closeBridgeUpdate() {
        val u = _state.value.bridgeUpdate ?: return
        if (u.step == BridgeUpdate.Step.WORKING) return
        if (!u.needed && u.step == BridgeUpdate.Step.OFFER) updater.declineBridge(u.published)
        _state.update { it.copy(bridgeUpdate = null) }
    }

    /**
     * "Update": the bridge's computer puts the newer version in, and the app connects to it again. The session ends first, so nothing
     * is on its way to the unit when the bridge closes; the window stays over the screen until it is over. Where the connection
     * dropped in the middle the bridge goes on by itself: how it ended is told by the version of the bridge that answers next.
     */
    fun updateBridge() {
        val u = _state.value.bridgeUpdate?.takeIf { it.step != BridgeUpdate.Step.WORKING && it.able } ?: return
        val b = u.bridge ?: return
        fun step(to: BridgeUpdate?) = _state.update { st -> st.copy(bridgeUpdate = to) }
        val working = u.copy(step = BridgeUpdate.Step.WORKING)
        fun failed(why: Int = R.string.bridge_update_failed, able: Boolean = true) = step(u.copy(step = BridgeUpdate.Step.FAILED, why = why, able = able))
        step(working)
        thread(name = "bridge-update") {
            var unknown = false
            try {
                lend(); step(working)
                val why = br.app.hxpad.core.RemoteUpdate(b.host, b.port, br.app.hxpad.core.PairingCode.parse(b.code)!!, deviceName).run()
                if (why != null) { warn("the bridge did not update: $why"); failed() }
            } catch (e: RamRunException) { warn("the unit was busy", e); failed(R.string.bridge_update_busy); return@thread      // lend took it back
            } catch (e: BridgeException) {
                warn("the bridge did not update", e)
                when (e.reason) {
                    BridgeException.Reason.LOST -> unknown = true
                    BridgeException.Reason.NO_UPDATE -> failed(R.string.bridge_update_cannot, able = false)
                    BridgeException.Reason.BUSY -> failed(R.string.bridge_update_busy)
                    // nothing was asked of it: the connection tried next says what is wrong with the way there
                    BridgeException.Reason.UNREACHABLE, BridgeException.Reason.CODE, BridgeException.Reason.NOT_A_BRIDGE -> step(null)
                    else -> failed()
                }
            }
            lent = false
            val back = System.currentTimeMillis() + if (unknown) BRIDGE_LOST_MS else BRIDGE_BACK_MS
            val was = lastBridge
            bridge = b
            connectBridge(b, until = back)
            if (_state.value.bridgeUpdate?.step != BridgeUpdate.Step.WORKING) return@thread
            while (_state.value.link == Link.Connecting && System.currentTimeMillis() < back + 10_000) Thread.sleep(100)
            if (_state.value.link != Link.Connected) return@thread step(null)           // a connection that failed says so itself
            if (unknown) lastBridge?.takeIf { it !== was }?.let(::versionOf).let { now -> if (now == null || !br.app.hxpad.core.BridgeVersion.newer(now, u.running)) return@thread failed() }
            step(null)
            tell(getApplication<Application>().getString(R.string.bridge_update_done))
        }
    }

    /** "Update": downloads, with the progress in the window, and leaves it ready for Android's installer. */
    fun acceptUpdate() {
        updater.page?.let { runCatching { getApplication<Application>().openPage(it) }; return closeUpdate() }
        val going = UpdateOffer.Downloading()
        _state.update { it.copy(update = going) }
        thread(name = "update-download") {
            val next = try { UpdateOffer.Ready(updater.download { p -> going.percent.value = p }) }
            catch (e: OtherSignerException) { warn("the new version cannot go over this one", e); UpdateOffer.OtherSigner }
            catch (e: java.io.IOException) { warn("new version download failed", e); UpdateOffer.Failed }
            _state.update { it.copy(update = next) }
        }
    }

    /** Installs the downloaded APK, as Android lets it ([AppUpdater.install]). */
    fun installUpdate(context: Context) {
        val apk = (_state.value.update as? UpdateOffer.Ready)?.apk ?: return
        if (_state.value.working || UnitWork.running.value > 0) return      // the install closes the app: never over work on the unit
        if (!installing.compareAndSet(false, true)) return      // a second tap would abandon the session being written
        updater.install(context, apk, free = { installing.set(false) }, going = { _state.update { it.copy(update = UpdateOffer.Installing(apk)) } }, stopped = ::installStopped, ended = installEnded)
    }
    private val installEnded = { failed: Boolean -> installStopped(); if (failed) _state.update { it.copy(notice = getApplication<Application>().getString(R.string.update_install_failed)) } }
    private val installing = java.util.concurrent.atomic.AtomicBoolean(false)

    fun copyPreset(n: Int) {
        _state.update { it.copy(copied = n, carried = -1) }
        if (n >= 0) tell(getApplication<Application>().getString(R.string.preset_copied, n, _state.value.names.getOrNull(n).orEmpty()))
    }

    // ---- presets changing places (Reorder)

    /** The unfinished move that is this unit's, of those kept on this device (a new one is kept beside them, never over one): see [Reorder]. */
    @Volatile private var unfinished: java.io.File? = null

    fun carryPreset(n: Int) = _state.update { it.copy(carried = n, copied = -1) }

    /** The picked preset to that position, the ones between one step along; or the two exchanged. */
    fun movePreset(to: Int, swap: Boolean) = movePreset(_state.value.carried, to, swap, sure = false)

    /** The answer to [UiState.moveLoses]: the move goes on without the snapshots this firmware does not have, or is left. */
    fun answerMoveLoss(go: Boolean) {
        val l = _state.value.moveLoses ?: return
        _state.update { it.copy(moveLoses = null) }
        if (go) if (l.from < 0) finishMove(sure = true) else movePreset(l.from, l.to, l.swap, sure = true)
    }
    private fun losing(s: Session, places: List<Reorder.Place>) = places.filter { Backup.lacks(s, Preset.decode(it.doc)) }.joinToString("\n") { "• " + it.name.ifBlank { "%03d".format(it.slot) } }

    private fun movePreset(from: Int, to: Int, swap: Boolean, sure: Boolean) {
        _state.update { it.copy(carried = -1) }
        if (from < 0 || from == to || unknownFirmware()) return
        val plan = Reorder.plan(from, to, swap)
        long({ it.copy(selected = 0, end = 0, reordering = true, backup = 0 to plan.size) }, { it.copy(backup = null, reordering = false) }) { s ->
            // the loaded preset stays the loaded one, wherever it goes
            val was = runCatching { s.current().preset }.getOrDefault(from)
            val then = plan.entries.firstOrNull { it.value == was }?.key ?: was
            val before = _state.value
            val copy = keepOpenEdits(s)
            // the demonstration's presets are not kept for a unit
            val file = Reorder.free(getApplication<Application>().let { if (demo) it.cacheDir else it.filesDir })
            val places = try {
                val read = Reorder.read(s, plan, s.presetNames())
                val loses = if (sure) "" else losing(s, read)
                if (loses.isEmpty()) read.also { Reorder.keep(file, it) } else {
                    // nothing was written; reading a position with no document loads it
                    if (s.current().preset != was) { s.select(was); refresh(s) }
                    _state.update { it.copy(moveLoses = MoveLoss(loses, from, to, swap)) }
                    null
                }
            } catch (e: Exception) {
                // nothing was written yet
                _state.update { it.copy(backup = null, reordering = false, message = why(e)) }
                runCatching { s.select(was); refresh(s) }
                null
            }
            if (places != null) { reorder(s, file, places, then); saidToo(keptNote(before, copy)) }
        }
    }

    private fun saidToo(note: String) { if (note.isNotEmpty()) _state.update { it.copy(notice = (it.notice + note).trim()) } }

    private fun reorder(s: Session, file: java.io.File, places: List<Reorder.Place>, then: Int) {
        try {
            touched = false
            Reorder.apply(s, places, catalog::fit) { done, of -> _state.update { st -> st.copy(backup = done to of) } }
            file.delete(); unfinished = null
            _state.update { it.copy(unfinishedMove = 0) }
        } catch (e: Exception) {
            unfinished = file
            _state.update { it.copy(notice = getApplication<Application>().getString(R.string.move_stopped, why(e)), unfinishedMove = if (demo) 0 else places.size, moveUnsure = false) }
            if (demo) file.delete()
        }
        runCatching { s.select(then) }
        val names = runCatching { s.presetNames() }.getOrNull()
        _state.update { it.copy(backup = null, reordering = false, names = names ?: it.names) }
        live?.history?.clear()      // the buffer was taken elsewhere: its steps are gone
        runCatching { refresh(s) }
    }

    private fun lookForUnfinishedMove(s: Session) {
        val all = Reorder.files(getApplication<Application>().filesDir).mapNotNull { f ->
            Reorder.kept(f)?.let { places -> Triple(f, places.size, runCatching { Reorder.belongs(s, places) }.getOrDefault(Reorder.Whose.ANOTHER)) } }
        val found = all.firstOrNull { it.third == Reorder.Whose.THIS } ?: all.firstOrNull { it.third == Reorder.Whose.UNSURE }
        unfinished = found?.first
        _state.update { it.copy(unfinishedMove = found?.second ?: 0, moveUnsure = found?.third == Reorder.Whose.UNSURE) }
    }

    /** Not now, or not this unit: the presets stay kept on this device, and are offered at the next connection. */
    fun leaveMove() = _state.update { it.copy(unfinishedMove = 0) }

    /** The move that was cut short, taken to its end. */
    fun finishMove() = finishMove(sure = false)
    private fun finishMove(sure: Boolean) {
        if (demo) return leaveMove()
        val file = unfinished
        val places = file?.let(Reorder::kept) ?: return _state.update { it.copy(unfinishedMove = 0) }
        long({ it.copy(unfinishedMove = 0, selected = 0, end = 0, reordering = true, backup = 0 to places.size) }, { it.copy(backup = null, reordering = false) }) { s ->
            // the unit's firmware may be another since the move was cut short: looked at before any position is written
            val lacking = places.flatMap { _state.value.runs.lacking(Preset.decode(it.doc)) }.distinct()
            val belongs = try { Reorder.belongs(s, places) } catch (e: Exception) { _state.update { it.copy(unfinishedMove = places.size) }; throw e }
            when {
                belongs == Reorder.Whose.ANOTHER -> _state.update { it.copy(backup = null, reordering = false, notice = getApplication<Application>().getString(R.string.move_not_this)) }
                lacking.isNotEmpty() -> _state.update { it.copy(backup = null, reordering = false, unfinishedMove = places.size,
                    notice = getApplication<Application>().getString(R.string.move_stopped, why(LackingBlockException(lacking.map(OwnBlock::name))))) }
                !sure && losing(s, places).isNotEmpty() -> _state.update { it.copy(backup = null, reordering = false, unfinishedMove = places.size, moveLoses = MoveLoss(losing(s, places))) }
                else -> {
                    val before = _state.value
                    val copy = keepOpenEdits(s)
                    reorder(s, file, places, s.current().preset)
                    saidToo(keptNote(before, copy))
                }
            }
        }
    }

    /**
     * The copied preset written over another position, under its own name: the unit loads the one, saves it at the other and
     * stays there. Edits not saved in the preset that was loaded are lost, as on any preset change.
     */
    fun pastePreset(to: Int) {
        val from = _state.value.copied
        val name = _state.value.names.getOrNull(from) ?: return
        val run = live ?: return
        if (from == to || changing) return
        _state.update { it.copy(copied = -1, selected = 0, end = 0, target = to) }
        run.jobs += { s ->
            try {
                keepOpenEdits(s)
                s.load(from, catalog::fit); touched = false
                saying { s.save(to, name, from = from) }
                val names = s.presetNames()
                _state.update { it.copy(names = names) }
                live?.history?.clear()      // the buffer was taken elsewhere: its steps are gone
                refresh(s)
            } finally { arrived(run) }
        }
    }

    /**
     * A position emptied: the unit loads it, all in it is taken away, and what is left is saved there as "New Preset", which is
     * what an empty position is. It goes the way a restore goes; no command of the unit's to delete is known to be safe
     * ([Session.restore]). What is stored is then read back, and a position that still holds a block is said.
     */
    fun erasePreset(slot: Int) {
        val run = live ?: return
        if (changing || unknownFirmware()) return
        val app = getApplication<Application>()
        _state.update { it.copy(copied = if (it.copied == slot) -1 else it.copied, selected = 0, end = 0, target = slot) }
        run.jobs += { s ->
            try {
                val was = _state.value
                val copy = keepOpenEdits(s)
                s.load(slot, catalog::fit); touched = false
                saying {
                    s.restore(slot, HxbRestore.NEW, HxbRestore.blank(s.preset(), hlxModels).encode())
                    val left = s.stored(slot)?.let { Preset.decode(it).blocks.isNotEmpty() } ?: false
                    // the save leaves the unit saying there are edits (it was given the tempo again): what is stored is loaded
                    s.select(slot); touched = false
                    _state.update { it.copy(notice = app.getString(if (left) R.string.preset_erase_failed else R.string.preset_erased, slot) + keptNote(was, copy)) }
                }
                val names = s.presetNames()
                _state.update { it.copy(names = names) }
                live?.history?.clear()
                refresh(s)
            } finally { arrived(run) }
        }
    }

    /** Another name for the preset that is loaded, in the unit's list at once. */
    fun renamePreset(name: String) {
        if (changing) return
        val slot = _state.value.preset
        _state.update { it.copy(name = name) }
        jobs += { s ->
            saying { s.rename(slot, name) }
            val names = s.presetNames()
            _state.update { it.copy(names = names) }
            refresh(s)
        }
    }

    fun loadIrs() { val run = live ?: return; run.jobs += { s -> run.settled = true; seeIrs(s) } }

    /** The block's value that picks a User IR slot, and the kind of file it takes: set when its list opens. */
    private class Target(val cell: Int, val index: Int, val kind: String, val preset: Int, val model: Int, /** the session it was chosen in, and whether of the demonstration */ val run: Run? = null, val demo: Boolean = false)
    // Android may end the app while the browser or the file picker is in front: the slot is then found again by this
    @Volatile private var importTarget: Target? = saved.get<String>(TARGET)?.split(',')?.takeIf { it.size == 5 }
        ?.let { p -> runCatching { Target(p[0].toInt(), p[1].toInt(), p[2], p[3].toInt(), p[4].toInt()) }.getOrNull() }
    fun importInto(cell: Int, index: Int, kind: String) {
        val st = _state.value
        val t = Target(cell, index, kind, st.preset, st.blocks.firstOrNull { it.cell == cell }?.model ?: -1, live, demo)
        importTarget = t
        _state.update { it.copy(tone = null, irArrived = "") }        // one left from another slot is not this one's
        // the demonstration ends with the app: there is no slot of its own to find again
        saved[TARGET] = if (demo) null else "${t.cell},${t.index},${t.kind},${t.preset},${t.model}"
    }

    /**
     * The slot a file or a tone is for, once it is known to be there: at once in the session it was chosen in. After another
     * began (the app was ended by Android meanwhile, or the link was) the unit is waited for, and has to be on the same preset with
     * the same block; its list then opens again. Null, and the user is told to pick the slot again, when it is not. Not on the main thread.
     */
    private fun there(t: Target?, tones: Boolean): Target? {
        if (t?.run != null && t.run === live) return t
        if (t != null) {
            val end = System.currentTimeMillis() + THERE_MS
            while (_state.value.link == Link.Connecting && System.currentTimeMillis() < end) Thread.sleep(50)
            val st = _state.value
            val run = live
            if (run != null && st.link == Link.Connected && st.demo == t.demo && st.preset == t.preset && st.blocks.any { it.cell == t.cell && it.model == t.model }) {
                val found = Target(t.cell, t.index, t.kind, t.preset, t.model, run, t.demo)
                if (importTarget === t) { importTarget = found; _state.update { it.copy(pickAgain = PickAgain(t.cell, t.index, t.kind, tones)) } }
                return found
            }
        }
        _state.update { it.copy(importing = "", notice = getApplication<Application>().getString(R.string.pick_slot_again)) }
        return null
    }

    /** The list is open again. */
    fun pickedAgain() = _state.update { it.copy(pickAgain = null) }

    var tone3000 = Tone3000(app)
        internal set

    /**
     * A file the user picked: a .nam capture is converted to the IR NAM A2 Lite plays, a .wav is read as an IR; it goes to the
     * first free slot under the file's name, and the block is pointed at it.
     */
    fun importPicked(uri: Uri?) {
        if (uri == null) return
        val asked = importTarget
        val app = getApplication<Application>()
        // the file's own app is asked for its name, and may take its time (a file kept in a cloud)
        thread(name = "import") {
            val target = there(asked, tones = false) ?: return@thread
            val file = app.nameOf(uri)
            val capture = target.kind == "nam" || file.endsWith(".nam", true)
            // a capture plays only in NAM A2 Lite, a customised firmware's block: without it the file is not stored as an IR that is none
            if (capture && !_state.value.runs.nam) _state.update { it.copy(notice = app.getString(R.string.nam_needs_firmware)) }
            else import(target, file.substringBeforeLast('.'), capture) { app.readWhole(uri) }
        }
    }

    /**
     * Several files at once: each into the first free slot under its own name, in the order picked; the block is pointed at the
     * first. One that does not read, or finds no free slot, is named and the others go on.
     */
    fun importPicked(uris: List<Uri>) {
        if (uris.size < 2) return importPicked(uris.firstOrNull())
        val asked = importTarget
        val app = getApplication<Application>()
        thread(name = "import") {
            val target = there(asked, tones = false) ?: return@thread
            val files = uris.map { it to app.nameOf(it) }
            long({ it.copy(message = "") }, { it.copy(importing = "") }) { s ->
                var first = -1
                var stored = 0
                val failed = ArrayList<String>()
                for ((uri, file) in files) {
                    val name = file.substringBeforeLast('.').take(IR_NAME_MAX)
                    _state.update { it.copy(importing = name) }
                    try {
                        val capture = target.kind == "nam" || file.endsWith(".nam", true)
                        if (capture && !_state.value.runs.nam) throw java.io.IOException(app.getString(R.string.nam_needs_firmware))
                        val bytes = app.readWhole(uri)
                        val samples = if (capture) br.app.hxpad.core.Nam.ir(br.app.hxpad.core.Nam.read(String(bytes))) else br.app.hxpad.core.Wav.ir(bytes)
                        val used = s.irs().map { it.slot }.toSet()
                        val slot = (0 until IR_SLOTS).firstOrNull { it !in used } ?: throw java.io.IOException(app.getString(R.string.why_irs_full))
                        s.sendIr(slot, name, samples)
                        stored++
                        if (first < 0) first = slot
                    } catch (e: Exception) {
                        // a unit that stopped answering ends the whole of it; a file that would not do is only its own matter
                        if (e is ProtocolException && !e.goesOn) throw e
                        failed += "$file: ${why(e)}"
                    }
                }
                seeIrs(s)
                _state.update { it.copy(notice = app.getString(R.string.irs_imported, stored) + if (failed.isEmpty()) "" else "\n\n• " + failed.joinToString("\n• ")) }
                if (first >= 0 && s.current().preset == target.preset && s.preset().blocks.any { it.cell == target.cell && it.model == target.model }) pick(s, target.cell, target.index, first)
            }
        }
    }

    /** Converts what `read` gives, stores it in the first free IR slot and points the block's value at it. */
    private fun import(target: Target, name: String, isNam: Boolean, read: () -> ByteArray) {
        val clean = name.take(IR_NAME_MAX)
        _state.update { it.copy(importing = "") }                // what was downloading has come
        long({ it.copy(importing = clean, message = "", irArrived = "") }, { it.copy(importing = "") }) { s ->
            try {
                val bytes = read()
                val samples = if (isNam) br.app.hxpad.core.Nam.ir(br.app.hxpad.core.Nam.read(String(bytes))) else br.app.hxpad.core.Wav.ir(bytes)
                val used = s.irs().map { it.slot }.toSet()
                val slot = (0 until 128).firstOrNull { it !in used } ?: throw java.io.IOException(getApplication<Application>().getString(R.string.why_irs_full))
                s.sendIr(slot, clean, samples)
                seeIrs(s)
                // the block that asked for it may be gone: the import took its time, and the unit has its own footswitches
                if (s.current().preset == target.preset && s.preset().blocks.any { it.cell == target.cell && it.model == target.model }) {
                    pick(s, target.cell, target.index, slot)
                    // the window stays open: it says that the file arrived, and where
                    _state.update { it.copy(irArrived = getApplication<Application>().getString(R.string.ir_arrived, clean, slot + 1)) }
                }
                else { _state.update { it.copy(notice = getApplication<Application>().getString(R.string.ir_stored_elsewhere, clean, slot + 1)) }; refresh(s) }
            } catch (e: Exception) {
                if (e is ProtocolException && !e.goesOn) throw e
                _state.update { it.copy(message = why(e)) }
            }
        }
    }

    /** The browser came back from TONE3000 with the tone the user picked: its models are asked for, off the USB thread. */
    fun toneCallback(uri: Uri) {
        // a link nobody here is waiting for, made by any page or app: nothing of the screen changes
        if (tone3000.awaiting) toneAsked("TONE3000") { tone3000.finish(uri) }
    }

    /** One of the user's own tones: its models are asked for; one model alone, or one Lite for a capture, is imported at once. */
    fun tonePick(t: Tone3000.Tone) = toneAsked(t.title.take(24)) { tone3000.tone(t.id) }

    private fun toneFailed(e: Exception) = _state.update { it.copy(importing = "", message = if (e is Tone3000.Canceled) it.message else toneWhy(e)) }
    private fun toneWhy(e: Exception) = when {
        e is Tone3000.Declined -> getApplication<Application>().getString(R.string.tone_declined)
        Why.noInternet(e) -> getApplication<Application>().getString(R.string.tone_failed_offline)
        else -> "TONE3000: " + why(e)
    }

    /** What the tone being fetched is known by; null when none is. The list closed, or another tone picked, gives it up: its thread then ends without a word. */
    private val fetching = java.util.concurrent.atomic.AtomicReference<Any?>()

    private fun toneAsked(shown: String, ask: () -> Tone3000.Tone) {
        val wanted = importTarget
        val mine = Any().also(fetching::set)
        _state.update { it.copy(importing = shown, message = "", tone = null, irArrived = "") }
        thread(name = "tone3000") {
            try {
                val found = ask()
                _state.update { it.copy(toneSigned = tone3000.signedIn) }        // the page signs in too
                if (fetching.get() !== mine) return@thread
                val target = there(wanted, tones = true) ?: run { fetching.compareAndSet(mine, null); return@thread }
                val tone = found.playable(target.kind)
                if (tone.models.isEmpty()) throw if (target.kind == "nam") br.app.hxpad.core.Nam.NotLite("no Lite model") else Tone3000.Failed("this tone has no model of the kind asked for")
                if (!fetching.compareAndSet(mine, null)) return@thread
                _state.update { it.copy(tone = tone, importing = "") }
                // one model: no need to ask which
                tone.models.singleOrNull()?.let { toneModel(it, target) }
            } catch (e: Exception) { if (fetching.compareAndSet(mine, null)) toneFailed(e) }
        }
    }

    /** One of the picked tone's models: downloaded for this user, converted and sent to the unit. */
    fun toneModel(m: Tone3000.Model) = toneModel(m, importTarget)
    private fun toneModel(m: Tone3000.Model, target: Target?) {
        if (target == null) return
        val tone = _state.value.tone
        val name = listOfNotNull(tone?.title?.takeIf { it.isNotBlank() }, m.name.takeIf { it.isNotBlank() && it != tone?.title }).joinToString(" ").ifEmpty { "TONE3000" }
        val mine = Any().also(fetching::set)
        _state.update { it.copy(importing = name.take(24), message = "") }
        thread(name = "tone3000") {
            var sent = false
            try {
                val bytes = tone3000.download(m)
                if (!fetching.compareAndSet(mine, null)) return@thread       // from here on it goes to the unit, and is not given up half way
                sent = true
                import(target, name, target.kind == "nam") { bytes }
            } catch (e: Exception) { if (sent || fetching.compareAndSet(mine, null)) toneFailed(e) }
        }
    }

    fun clearTone() {
        pairing = false
        toneAsk.incrementAndGet()
        importTarget = null; saved[TARGET] = null
        val given = fetching.getAndSet(null) != null       // a file, or a tone already on its way to the unit, goes on
        _state.update { it.copy(tone = null, irArrived = "", toneCode = "", toneSearching = false, importing = if (given) "" else it.importing) }
    }

    /** From a tone's models back to the list it was in. */
    fun toneBack() { _state.update { it.copy(tone = null) } }

    @Volatile private var pairing = false

    /** The number of the last list asked of TONE3000: only that one is shown, or its failure. An earlier one may answer after it. */
    private val toneAsk = java.util.concurrent.atomic.AtomicInteger()
    private fun toneAnswer(ask: Int, change: (UiState) -> UiState) = _state.update { if (toneAsk.get() == ask) change(it) else it }

    /** Whether the user is signed in to TONE3000 here, and their tones of this kind: asked when a list opens. */
    fun toneOpen(kind: String) {
        val ask = toneAsk.incrementAndGet()
        _state.update { it.copy(toneSigned = tone3000.signedIn, toneMine = emptyList(), toneFound = null, toneSearching = tone3000.available && tone3000.signedIn) }
        if (tone3000.available && tone3000.signedIn) thread(name = "tone3000") { toneList(kind, ask) }
    }

    private fun toneList(kind: String, ask: Int) = try {
        val l = tone3000.mine(if (kind == "nam") "nam" else "ir")
        toneAnswer(ask) { it.copy(toneMine = l, toneFound = null, toneSearching = false, toneSigned = tone3000.signedIn) }
    } catch (e: Exception) { toneAnswer(ask) { it.copy(toneSearching = false, message = toneWhy(e)) }; _state.update { it.copy(toneSigned = tone3000.signedIn) } }

    /** Signs in without a browser on this device: a code shows, the user types it at tone3000.com/activate wherever they are. */
    fun tonePair(kind: String) {
        if (pairing) return
        pairing = true
        _state.update { it.copy(message = "") }
        thread(name = "tone3000") {
            try {
                val p = tone3000.pair()
                _state.update { it.copy(toneCode = p.userCode, toneAddress = Tone3000.page(p.address)) }
                if (tone3000.awaitPairing(p) { pairing }) { _state.update { it.copy(toneCode = "", toneSigned = true) }; toneList(kind, toneAsk.incrementAndGet()) }
            } catch (e: Exception) {
                toneFailed(e)
            } finally { pairing = false; _state.update { it.copy(toneCode = "") } }
        }
    }

    /** Looks a text up at TONE3000 (or what is trending, for no text); the answer takes the place of the user's own list. */
    fun toneSearch(text: String, kind: String) {
        val format = if (kind == "nam") "nam" else "ir"
        val ask = toneAsk.incrementAndGet()
        _state.update { it.copy(message = "", tone = null, toneSearching = true) }
        thread(name = "tone3000") {
            try {
                val mine = if (text.isBlank()) tone3000.mine(format) else emptyList()
                val l = mine.ifEmpty { if (text.isBlank()) tone3000.trending(format) else tone3000.search(text.trim(), format) }
                toneAnswer(ask) { it.copy(toneMine = l, toneFound = if (mine.isEmpty()) text.trim() else null, toneSearching = false) }
            } catch (e: Exception) { toneAnswer(ask) { it.copy(toneSearching = false, message = toneWhy(e)) } }
        }
    }

    fun toneSignOut() { toneAsk.incrementAndGet(); tone3000.signOut(); _state.update { it.copy(toneSearching = false, toneSigned = false, toneMine = emptyList(), toneFound = null, tone = null) } }

    /** Points a block's IR value at a slot (counted from 0; the value counts from 1), in the type the value has. */
    private fun pick(s: Session, cell: Int, index: Int, slot: Int) {
        val now = _state.value.blocks.firstOrNull { it.cell == cell }?.values?.getOrNull(index) ?: return
        val v: Mp = if (now is Mp.F32) Mp.F32((slot + 1).toFloat()) else Mp.Int((slot + 1).toLong(), (now as? Mp.Int)?.format ?: 0)
        s.setValue(cell, index, v)
        refresh(s)
    }

    fun pickIr(cell: Int, index: Int, slot: Int) { here { s -> pick(s, cell, index, slot) } }

    fun renameIr(slot: Int, name: String) { jobs += { s -> saying { s.renameIr(slot, name.take(IR_NAME_MAX)) }; seeIrs(s) } }
    fun deleteIr(slot: Int) { jobs += { s -> saying { s.deleteIr(slot) }; seeIrs(s) } }

    /** The IR of a slot to a .wav file, read from the unit; nothing on it is changed. */
    fun exportIr(slot: Int) {
        val now = _state.value.irs.firstOrNull { it.slot == slot }?.name.orEmpty()
        val name = now.replace(Regex("[^A-Za-z0-9 _.-]"), "_").trim().ifEmpty { "IR ${slot + 1}" }
        askSave(Export(IR_FILE, now, ir = slot, run = live), "$name.wav")
    }

    private fun irTo(uri: Uri, e: Export) {
        val app = getApplication<Application>()
        val slot = e.ir
        long { s ->
            onlyRead()
            if (e.run !== live && s.irsRead().let { l -> l == null || l.firstOrNull { it.slot == slot }?.name.orEmpty() != e.name }) return@long nothingFor(uri, R.string.export_again)
            val made = isEmpty(uri)
            val said = try {
                val data = s.readIr(slot)
                (app.contentResolver.openOutputStream(uri, "wt") ?: throw java.io.IOException(app.getString(R.string.why_file))).use { it.write(br.app.hxpad.core.Wav.file(data.samples)) }
                app.getString(R.string.ir_exported, slot + 1)
            } catch (e: Exception) { if (made) delete(uri); app.getString(R.string.file_failed, why(e)) }
            _state.update { it.copy(notice = said) }
        }
    }

    /**
     * The IR of slot [from] into slot [to], replacing what [to] held; [move] then empties [from]. By the ways the app already
     * stores and deletes an IR, and the first slot is deleted only once the unit's own sum of the second says the IR is there.
     * A preset calls an IR by its slot number, and does not follow it.
     */
    fun copyIr(from: Int, to: Int, move: Boolean) {
        if (from == to || to !in 0 until IR_SLOTS) return
        val app = getApplication<Application>()
        long { s ->
            try {
                val data = s.readIr(from)
                val there = s.irs().firstOrNull { it.slot == to }
                val name = data.name.ifEmpty { "IR ${from + 1}" }
                if (there == null || s.irSum(to) != s.irSumOf(data.samples) || there.name.trim() != name.trim()) {
                    if (there != null) s.deleteIr(to)
                    s.sendIr(to, name, data.samples)
                }
                if (s.irSum(to) != s.irSumOf(data.samples)) throw ProtocolException("the unit holds something else in slot ${to + 1}")
                if (move) s.deleteIr(from, keep = false)      // it is in the other slot now
            } catch (e: ProtocolException) { _state.update { it.copy(notice = why(e)) } }
            seeIrs(s)
        }
    }

    fun recallSnapshot(index: Int) {
        if (changing) return
        _state.update { it.copy(snapshot = index) }
        jobs += { s ->
            // a snapshot of HXtra's second bank, or the way back from one, is asked by the firmware's own command for them all;
            // within the first bank it is Line 6's recall, as on any firmware
            if (s.banks?.other == true && turned(s.unread(), shown)) clean = null      // turned before this one is recalled
            flush(s)
            val banks = if (s.banks != null) s.snapBanks() else null
            if (index >= 3 && banks?.has(index) != true) refresh(s)      // the preset has no such snapshot any more, and asked for it the unit would make it
            else if (banks != null && (index >= 3 || banks.other)) { s.selectSnapshot(index); refresh(s, light = true) }
            else { s.recallSnapshot(index); refresh(s) }
            // another snapshot is no edit: undo does not go back to the one left. The preset the screen was just given is the one there now
            shown?.let { p -> live?.let { it.history.rebase(_state.value.snapshot, p); it.settled = true } }
        }
    }

    /**
     * Snapshots 4 to 6, or 7 to 9, given to a preset that has not got them, as the unit's own footswitches do: asked for the first of
     * them the unit makes the three, each beginning as its counterpart of 1 to 3, and plays it. In the preset for good once it is saved.
     */
    fun makeSnapshots() = here { s ->
        flush(s)
        // asked now, not by the screen: a foot may have made them, or gone to another preset
        val first = (if (s.banks != null) s.snapBanks() else null)?.toMake
        if (first != null && first == _state.value.snapsToMake) s.selectSnapshot(first)
        refresh(s)
        shown?.let { p -> live?.let { it.history.rebase(_state.value.snapshot, p); it.settled = true } }
    }

    /** The selected snapshot is copied in the unit, and pasted over the one that is selected then. */
    fun copySnapshot() { val i = _state.value.snapshot; here { s -> s.copySnapshot(); _state.update { it.copy(snapCopied = i) }; tellCopied(_state.value.snapshotName(i)?.ifBlank { null } ?: "Snapshot ${i + 1}") } }
    fun pasteSnapshot() { here { s -> s.pasteSnapshot(); refresh(s) } }

    fun renameSnapshot(index: Int, name: String) {
        here { s -> s.renameSnapshot(index, name); refresh(s) }
    }

    /** Reads every Global Setting the catalog names, one command at a time; the screen fills as they come. */
    fun loadSettings() {
        val run = live
        if (_state.value.settingsLoading || run == null) return
        long({ it.copy(settingsLoading = true) }, { it.copy(settingsLoading = false) }, keepAlive = false) { s ->
            for (d in settingDefs) {
                if (live !== run) return@long       // another session was asked for meanwhile: these are not its unit's
                val v = s.global(d.id) ?: continue
                // one changed on the screen since is not taken back by what the unit had before it
                _state.update { if (live === run && !run.latest.containsKey(-1 to d.id)) it.copy(settings = it.settings + (d.id to v)) else it }
            }
            onlyRead()
        }
    }

    /** For the assistant: these settings as the unit has them now, on the screens too. One it does not have is left out. */
    internal fun readSettings(s: Session, ids: Collection<Int>): Map<Int, Mp> {
        val read = ids.mapNotNull { id -> s.global(id)?.let { id to it } }.toMap()
        _state.update { it.copy(settings = it.settings + read.filterKeys { id -> live?.latest?.containsKey(-1 to id) != true }) }
        // the top bar's level and what the knob moves, how many blocks there may be and whose tempo plays come from settings too
        if (read.keys.any { it == VOLUME || it == VOLUME_CONTROLS || it == VOLUME_CONTROLS_CUSTOM || it == MORE_BLOCKS || it == TEMPO_SELECT }) volume(s)
        return read
    }

    fun setSetting(id: Int, value: Mp) {
        if (unknownFirmware()) return
        val before = _state.value.settings[id]
        coming(-1 to id, value)
        _state.update { it.copy(settings = it.settings + (id to value)) }
        send(-1 to id, value) { s, v ->
            try { s.setGlobal(id, v) } catch (e: RefusedException) {
                _state.update { it.copy(settings = if (before != null) it.settings + (id to before) else it.settings - id) }
                throw e
            }
        }
    }

    /** Another preset, by an arrow or from the list, or this one loaded again: with edits in it, the user is asked first. */
    fun changePreset(n: Int) {
        val st = _state.value
        val edited = touched || st.canUndo || st.canRedo
        // a mark taken off by comparing is compared once more, with the slot read again: it may have been written meanwhile
        val compared = !st.modified && asStored != null
        // a second tap while one is on its way goes on; with edits of snapshots 4 to 9 it is asked about too
        if (!st.modified && !compared || changing && edited && !st.editsHidden) return selectPreset(n)
        if (edited && !compared) return _state.update { it.copy(pendingPreset = n) }
        // the unit says "edited" for a snapshot recalled or a footswitch pressed too: with the mark lit and no edit seen, or the mark
        // taken off whatever steps there are, the slot is looked at before the user is asked
        val run = live ?: return
        go(n, keeps = false) { s ->
            refresh(s, light = true); step(run, s)      // what the unit said and nobody read yet
            val seen = !compared && (run.history.canUndo || run.history.canRedo)
            val free = !seen && !touched && onlyRecalled(s)
            if (!free) _state.update { it.copy(pendingPreset = synchronized(run) { run.next } ?: n) }
            free
        }
    }

    /** Whether the unit's "edited" is no more than a snapshot recalled: the edit buffer has nothing the slot does not. */
    internal fun onlyRecalled(s: Session, kept: Boolean = false, read: Preset? = null) = try { s.onlyRecalled(followed = clean != null && clean == s.snapBanks()?.let(::told), asLoaded, kept, read) } catch (e: RefusedException) { false }

    /** So many presets on or back, counted from the one on its way when there is one: two quick taps go two presets. */
    fun stepPreset(by: Int) {
        val st = _state.value
        if (st.names.isNotEmpty()) changePreset(Math.floorMod((if (changing) st.target else st.preset) + by, st.names.size))
    }

    /** The answer to that question: save (true) or drop (false) the edits and go, or stay (null). */
    fun answerPending(save: Boolean?) {
        val st = _state.value
        val n = st.pendingPreset
        _state.update { it.copy(pendingPreset = -1) }
        if (n < 0 || save == null) return
        if (!save) return selectPreset(n)
        go(n, keeps = false) { s ->
            saveFrom(s, st.preset, st.preset, st.name).also { if (it) { val names = s.presetNames(); _state.update { it.copy(names = names) } } }
        }
    }

    fun selectPreset(n: Int) = go(n) { true }

    /** For the assistant, which looked at the edits itself and kept what there was ([keepOpenEdits]). */
    internal fun selectKept(n: Int) = go(n, keeps = false) { true }

    /** To the preset [n], once [before] is done; if that says no, the unit stays. Of the presets asked for meanwhile only the last is loaded. */
    private fun go(n: Int, /** edits not saved are dropped on the way, and so kept: not after a save, or a look that found none */ keeps: Boolean = true, before: (Session) -> Boolean) {
        val run = live ?: return
        synchronized(run) {
            run.next = n
            // another preset, or this one as it is stored: what the last edit ran into is over
            _state.update { it.copy(target = n, selected = 0, end = 0, snapCopied = -1, message = "", wish = null) }
        }
        run.jobs += job@{ s ->
            try {
                flush(s)
                if (synchronized(run) { run.next } == null) return@job
                val ready = before(s)
                val to = synchronized(run) { run.next.also { run.next = null } }
                if (ready && to != null) {
                    if (keeps) keepOpenEdits(s)
                    val second = s.banks?.more == true
                    s.select(to); touched = false
                    // the same preset as it is stored, its snapshots 4 to 9 too: a step of the one let go would put its first three beside these
                    if (to == _state.value.preset && (second || s.banks?.more == true)) run.history.clear()
                }
                refresh(s)
            } catch (e: Exception) {
                // the unit said no on the way: it stays where it is, and the screen does not wait for a preset that will not come
                synchronized(run) { run.next = null }
                throw e
            } finally { arrived(run) }
        }
    }

    /** The preset asked for is there, or will not come: the screen can be edited again, unless another was asked for since. */
    private fun arrived(run: Run) = synchronized(run) { if (run.next == null) _state.update { it.copy(target = -1) } }

    fun setOn(cell: Int, on: Boolean) {
        val visit = visits
        if (changing) return
        coming(ON + cell to 0, Mp.Bool(on))
        _state.update { st -> st.copy(modified = true, blocks = st.blocks.map { if (it.cell == cell) it.copy(on = on) else it }) }
        send(ON + cell to 0, Mp.Bool(on), visit) { s, last -> s.setOn(cell, (last as Mp.Bool).value); played(s) { it.withOn(cell, last.value) } }
    }

    /** A knob moved: the screen follows at once; of the values waiting to go for the same knob only the last is sent. */
    fun setValue(cell: Int, index: Int, value: Mp, of: Int = _state.value.preset) {
        val on = visits
        if (elsewhere(of) || _state.value.blocks.none { it.cell == cell && index in it.values.indices }) return
        coming(cell to index, value)
        _state.update { st -> st.copy(modified = true, blocks = st.blocks.map { b -> if (b.cell == cell) b.copy(values = b.values.with(index, value)) else b }) }
        send(cell to index, value, on) { s, last -> s.setValue(cell, index, last); played(s) { p -> p.blocks.first { it.cell == cell }.let { p.withValue(it.row, it.column, index, last) } } }
    }

    // last in the class, so everything a session or that thread touches is there
    init {
        cable.watch(
            // a demonstration is left by the user, not by a cable: the unit plugged in meanwhile waits for that
            arrived = { allowed -> if (allowed || !demo) connect() },
            // a session through a bridge has no cable to lose: something else left this device's USB
            gone = { if (bridge == null && !demo) disconnect(Link.NoUnit) })
        // read ahead of the screens that will ask for them
        thread(name = "catalogs") { _clip.value; labels(""); settingDefs; customSettings; catalog.browser; synchronized(naming) { _state.update { it.copy(learned = learned.what) } } }
        // the bridge that was in use when Android ended the app, if it is still among the paired ones; the cable goes first, as always
        val last = saved.get<String>(BRIDGE)?.let { id -> bridges.saved.value.firstOrNull { it.id == id } }
        // it may not have noticed yet that the last session is over, nor the Wi-Fi be back: tried for a while, as after a silence
        if (last != null && cable.find() == null) connectBridge(last, System.currentTimeMillis() + AGAIN_MS) else connect()
        // a screen made while an install ran in another's name has waited for its end
        // what is heard there outlives every model: held weakly, one nobody has any more goes, its catalogs with it (the tests make hundreds)
        val me = WeakReference(this)
        viewModelScope.launch { UnitWork.firmware.drop(1).collect { n -> me.get()?.run { if (n == 0 && _state.value.link == Link.NoUnit) connect() } } }
    }

    /** After [onCleared]: waits for the session to let the unit go. For a program about to end, which would otherwise cut it short. */
    internal fun awaitEnd(ms: Long = 5000) { worker?.join(ms) }

    override fun onCleared() {
        recorder.close()
        measure.close()      // while the session is still there to put the input back
        equalizer.close()
        synchronized(turn) { live = null; gone = true }
        meter.stop()
        pairing = false
        // held by objects that outlive this one, or holding the activity that made them
        updater.forget(installEnded)
        askSave = {}; askOpen = {}
        cable.close()
        stopFollowing()
    }

    companion object {
        private const val TARGET = "importTarget"
        private const val BRIDGE = "bridge"
        private const val EXPORT = "export"
        /** how long a slot chosen before the app was ended waits for the unit to be connected again */
        private const val THERE_MS = 30_000L
        const val IN = 1
        const val OUT = 2
        const val SPLIT = 3
        const val MERGE = 4

        /** the preset's cell of [IN], [OUT], [SPLIT] or [MERGE] */
        fun endCell(end: Int) = when (end) { IN -> 0; OUT -> 9; SPLIT -> Preset.SPLIT; else -> Preset.MERGE }
        /** an [Export]'s slot when the whole setlist was asked for */
        private const val SETLIST = -2
        /** and when it is one IR */
        private const val IR_FILE = -3
        /** the unit's User IR slots */
        const val IR_SLOTS = 128
        // where the values waiting to go are kept: a cell's own under its number, and these added to it for the rest
        private const val ENDS = 100
        private const val SECOND = 2000
        /** what the unit says that a screen can follow without reading the edit buffer: a block on or off, a value, the preset's line, the snapshot, a snapshot's colour (read with the banks) */
        private val FOLLOWED = setOf(0x31, 0x1e, 0x17, 0x2e, 0x30)
        private const val ON = 3000
        internal const val VOLUME = 157
        /** where the unit takes the tempo from: 0 the snapshot, 1 the preset, 2 one for all */
        private const val TEMPO_SELECT = 14
        private const val TEMPO_GLOBAL = 15
        /** the preset's tempo, which a loaded preset brings */
        private const val TEMPO = 16
        /** the longest name an IR is given here */
        const val IR_NAME_MAX = 31
        private const val VOLUME_CONTROLS = 156
        private const val VOLUME_CONTROLS_CUSTOM = 244
        private const val MORE_BLOCKS = 245
        /** how the catalog marks a knob that picks one of the unit's slots: an IR block's IR, a capture player's capture */
        private const val SLOT_LIST = "dynamicList"
        /** how long the app tries by itself to have back a unit that went silent, and what it waits before each try */
        private const val AGAIN_MS = 20_000L
        /** a bridge that said nothing by then (it pings every second) is not waited for */
        private const val BRIDGE_SAYS_MS = 5000L
        /** the new bridge opens in some seconds */
        private const val BRIDGE_BACK_MS = 60_000L
        /** one that was lost sight of may still be downloading */
        private const val BRIDGE_LOST_MS = 180_000L
        private const val AGAIN_WAIT_MS = 1000L
        private val COMING_BACK = setOf(BridgeException.Reason.BUSY, BridgeException.Reason.UNREACHABLE, BridgeException.Reason.LOST)
        const val PERMISSION = "br.app.hxpad.USB_PERMISSION"
        /** in the list of an opened .hxb, where the app's own backup has a preset's document: HX Edit's presets are not documents of the unit */
        private val NO_DOC = ByteArray(0)
    }
}
