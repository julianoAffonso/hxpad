package br.app.hxpad

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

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
        ErrorReports.start(application)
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
                        .putExtras(Bundle().apply { putBinder("android.support.customtabs.extra.SESSION", null) })) } }) { if (model.meter.allowed) model.meter.start() else askMicrophone.launch(android.Manifest.permission.RECORD_AUDIO) } }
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

private enum class Screen { Editor, Presets, Browser, Settings, About, Commands, Trial, Install }

@Composable
internal fun App(model: HxViewModel, onBackup: () -> Unit, onPickFile: () -> Unit, onTone: (String) -> Unit, onMeters: () -> Unit) {
    val st by model.state.collectAsStateWithLifecycle()
    val favourites by model.blockPrefs.favourites.collectAsStateWithLifecycle()
    // kept when Android makes the activity again (the language changed, or the app was let go in the background)
    var screen by rememberSaveable { mutableStateOf(Screen.Editor) }
    var browserCell by rememberSaveable { mutableIntStateOf(0) }
    var browserOf by rememberSaveable { mutableIntStateOf(-1) }       // the preset the list of models was opened on
    var settingsPage by rememberSaveable { mutableStateOf("") }      // the page the settings open at
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(screen) { ErrorReports.screen = screen.name; model.clearMessage() }     // what went wrong on one screen is not the next one's
    val unitWork by UnitWork.running.collectAsStateWithLifecycle()
    val installing = UnitWork.firmware.collectAsStateWithLifecycle().value > 0
    val autoBlocker = remember { AutoBlocker.available(context) }
    // over work on the unit there is no window to tap: it shows when the work ends
    if (!st.working && unitWork == 0) st.update?.let { offer -> UpdateDialog(offer, onUpdate = model::acceptUpdate, onLater = model::declineUpdate, onQuiet = model::installStopped, onInstall = { model.installUpdate(context) }, onClose = model::closeUpdate,
        onAutoBlocker = if (autoBlocker) ({ AutoBlocker.open(context) }) else null) }
    st.bridgeUpdate?.takeIf { it.step == BridgeUpdate.Step.WORKING || !st.working && unitWork == 0 && st.update == null }?.let { u ->
        val page = stringResource(R.string.bridge_update_page)
        BridgeUpdateDialog(u, onUpdate = model::updateBridge, onHow = { runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(page))) }.onFailure { model.tell(page) }; model.closeBridgeUpdate() }, onClose = model::closeBridgeUpdate)
    }
    val told by model.told.collectAsStateWithLifecycle()
    // what went well is said in passing; what did not, or is to be read, waits to be closed
    val backupSaid = if (st.backupResult == "ok") stringResource(R.string.backup_done) else ""
    val briefly = remember(st.notice, backupSaid) { Said.of(st.notice.ifEmpty { backupSaid }).passing }
    if (briefly != null) androidx.compose.runtime.LaunchedEffect(briefly) { model.tell(briefly); if (st.notice.isNotEmpty()) model.clearNotice() else model.clearBackupResult() }
    else if (st.notice.isNotEmpty()) NoticeDialog(st.notice, model::clearNotice)
    // how a backup ended is said also when the unit went away with it
    else if (st.backupResult.isNotEmpty()) NoticeDialog(if (st.backupResult == "ok") stringResource(R.string.backup_done) else if (st.backupResult.startsWith("ok\n")) stringResource(R.string.backup_done_but, st.backupResult.removePrefix("ok\n").replace("\n", "\n• ")) else stringResource(R.string.backup_failed, st.backupResult),
        onClose = { model.clearBackupResult() })
    // a move that would lose what this firmware has no place for: asked before anything is written
    else if (st.moveLoses != null && st.link == Link.Connected && st.backup == null) AppDialog(onDismissRequest = { model.answerMoveLoss(false) },
        title = { Text(stringResource(R.string.move_loses_title)) }, text = { Text(stringResource(R.string.move_loses, st.moveLoses?.names.orEmpty())) },
        dismissButton = { TextButton(onClick = { model.answerMoveLoss(false) }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { model.answerMoveLoss(true) }) { Text(stringResource(R.string.move_loses_go)) } })
    // presets half way to their new places: finished before anything else is done with them
    else if (st.unfinishedMove > 0 && st.link == Link.Connected && st.backup == null) AppDialog(onDismissRequest = {},
        title = { Text(stringResource(R.string.move_unfinished_title)) }, text = { Text(stringResource(if (st.moveUnsure) R.string.move_unfinished_unsure else R.string.move_unfinished)) },
        dismissButton = { TextButton(onClick = model::leaveMove) { Text(stringResource(R.string.move_later)) } },
        confirmButton = { TextButton(onClick = model::finishMove) { Text(stringResource(R.string.move_finish)) } })
    var restoreAll by remember { mutableStateOf(false) }      // the whole backup back: asked twice, since it writes over the unit
    if (restoreAll) RestoreAllDialog(st.restore.size, st.restoreWhole, onGo = { restoreAll = false; model.restoreAll() }, onClose = { restoreAll = false }, list = st.restoreList, settings = st.restoreSettings)
    else if (st.restore.isNotEmpty()) AppDialog(onDismissRequest = { model.restorePreset(null) },
        title = { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(if (st.restoreList) R.string.restore_pick_list else R.string.restore_pick)) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(360.dp)) {
                items(st.restore.size) { i ->
                    androidx.compose.material3.Text(st.restore[i].first, Modifier.fillMaxWidth().clickable { model.pickRestore(i) }.padding(horizontal = 8.dp, vertical = 11.dp))
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { model.restorePreset(null) }) { androidx.compose.material3.Text(androidx.compose.ui.res.stringResource(R.string.cancel)) } },
        dismissButton = { if (!st.restoreOne) androidx.compose.material3.TextButton(onClick = { restoreAll = true }) { androidx.compose.material3.Text(stringResource(R.string.restore_all)) } })
    var trialAsked by remember { mutableStateOf(false) }      // a firmware run from RAM is entered knowingly
    if (trialAsked) AppDialog(onDismissRequest = { trialAsked = false },
        title = { androidx.compose.material3.Text(stringResource(R.string.ram_trial)) },
        text = { SaidBody(Said.of(stringResource(R.string.ram_trial_enter)), Modifier.rolling()) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { trialAsked = false; screen = Screen.Trial }) { androidx.compose.material3.Text(stringResource(R.string.ram_trial_continue)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { trialAsked = false }) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } })
    var net by remember { mutableStateOf(false) }             // "Connect over the network" is open
    val offer by model.bridgeOffer.collectAsStateWithLifecycle()
    val offerWaits = stringResource(R.string.net_offer_work)
    offer?.let { b -> BridgeOffer(b, ends = when {
        st.working || st.busy || unitWork > 0 -> OfferEnds.Work
        st.link != Link.Connected -> OfferEnds.Nothing
        st.demo -> OfferEnds.Demo
        else -> OfferEnds.Session
    }, onAccept = { if (!model.connectOffered(b)) model.tell(offerWaits) }, onClose = { model.bridgeOffer.value = null }) }
    if (net && st.link != Link.Connected && st.link != Link.Connecting) NetConnect(model, onClose = { net = false })
    val demoFirst = stringResource(R.string.demo_leave_first)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // shown whatever the link is: during the run the unit is other USB devices, and it may start from update mode
        if (screen == Screen.Install) { InstallScreen(bridge = remember { model.installBridge() }, lend = model::lend, takeBack = model::takeBack, onClose = { screen = Screen.About }, onInstalled = model::learnQuietly); return@Column }
        if (screen == Screen.Trial) { RamTrialScreen(lend = model::lend, takeBack = model::takeBack, onClose = { screen = Screen.About }); return@Column }
        if (screen == Screen.About) { BackHandler { screen = Screen.Editor }; About(st.updateChecking, st.firmware, st.runs.takeIf { st.link == Link.Connected }, onUpdate = { model.checkUpdate(byHand = true) }, onTrial = { if (st.demo) model.tell(demoFirst) else trialAsked = true }, onInstall = { if (st.demo) model.tell(demoFirst) else screen = Screen.Install }, onClose = { screen = Screen.Editor },
            bridge = model.bridge?.takeIf { st.link == Link.Connected }?.address, onLeaveBridge = { model.leaveBridge(); screen = Screen.Editor }); return@Column }
        if (st.link != Link.Connected) { Waiting(st, model::retry, onNet = { net = true }, onAbout = { screen = Screen.About }, installing = installing, onDemo = model::connectDemo); return@Column }
        if (st.demo) DemoBar(model::leaveDemo)
        // the unit went to another preset under the list, or while the app was away: the cell it was opened for is another preset's now
        if (screen == Screen.Browser && browserOf != st.preset) androidx.compose.runtime.LaunchedEffect(Unit) { screen = Screen.Editor; model.editElsewhere() }
        if (screen != Screen.Editor) BackHandler { screen = Screen.Editor }
        when (screen) {
            Screen.Presets -> PresetList(st, onPick = { screen = Screen.Editor; model.changePreset(it) }, onClose = { screen = Screen.Editor }, onCopy = model::copyPreset, onPaste = model::pastePreset, onRename = model::renamePresetAt, onExport = { model.exportPreset(it) }, onExportHlx = { model.exportPreset(it, true) },
                onCarry = model::carryPreset, onMove = model::movePreset, onErase = model::erasePreset)
            // a negative cell asks for a cab for the block at that cell
            Screen.Browser -> if (browserCell < 0) Browser(model.catalog, model.labels, st.dsp, st.runs.dspLimit, current = st.blocks.firstOrNull { it.cell == -browserCell }?.secondModel?.takeIf { it >= 0 },
                onPick = { screen = Screen.Editor; model.setCab(-browserCell, it, browserOf) }, onClose = { screen = Screen.Editor },
                only = if (model.catalog[st.blocks.firstOrNull { it.cell == -browserCell }?.model ?: -1]?.category == "cab") setOf("cab") else setOf("cab_ir_interp", "cab"),
                favourites = favourites, onFavourite = model.blockPrefs::setFavourite)
            else Browser(model.catalog, model.labels, st.dsp, st.runs.dspLimit, current = st.blocks.firstOrNull { it.cell == browserCell }?.model,
                onPick = { screen = Screen.Editor; model.setModel(browserCell, it, browserOf) }, onClose = { screen = Screen.Editor },
                favourites = favourites, onFavourite = model.blockPrefs::setFavourite)
            Screen.Commands -> CommandCenter(st, model.labels, model.settingDefs, blockRefs(st, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc), onClose = { screen = Screen.Editor },
                clip = CommandClip(model::copyCommand, model::pasteCommand, model::copyCommands, model::pasteCommands, model::clearCommands))
            Screen.Settings -> SettingsScreen(st, model, onClose = { screen = Screen.Editor }, start = settingsPage)
            else -> Editor(st, model, onPresets = { screen = Screen.Presets }, onBrowse = { browserCell = it; browserOf = st.preset; screen = Screen.Browser },
                onSettings = { settingsPage = ""; model.loadSettings(); screen = Screen.Settings },
                onCommands = { model.loadSettings(); screen = Screen.Commands },
                onHolds = { settingsPage = "Footswitches"; model.loadSettings(); screen = Screen.Settings }, onAbout = { screen = Screen.About }, onMeters = onMeters, onBackup = onBackup, onPickFile = onPickFile, onTone = onTone)
        }
    }
    // the editor says it itself, under its own bar
    if (st.link == Link.Connected && st.busy && st.target < 0 && st.backup == null && screen in setOf(Screen.Presets, Screen.Commands, Screen.Settings)) Working(Modifier.fillMaxSize())
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) { Passing(told) }
    if (st.link == Link.Connected) MessageOver(st.message, model::clearMessage)
}

@Composable
internal fun Waiting(st: UiState, retry: () -> Unit, onNet: () -> Unit, onAbout: () -> Unit, /** a firmware is on its way in, begun by a screen that is gone */ installing: Boolean = false,
                     /** "Try without a unit"; null: not offered */ onDemo: (() -> Unit)? = null) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (installing) stringResource(R.string.firmware_running) else when (st.link) {
            Link.NoUnit -> st.error.ifEmpty { stringResource(R.string.no_unit) }      // a bridge's session that ended says why
            Link.NeedsPermission -> stringResource(R.string.needs_permission)
            Link.Connecting -> stringResource(R.string.connecting)
            else -> st.error
        }, style = MaterialTheme.typography.titleMedium)
        if (st.link != Link.Connecting && !installing) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = retry) { Text(stringResource(R.string.retry)) }
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.OutlinedButton(onClick = onNet) { Text(stringResource(R.string.net_connect)) }
            if (onDemo != null) {
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.TextButton(onClick = onDemo) { Text(stringResource(R.string.demo_try)) }
            }
        }
        Spacer(Modifier.height(24.dp))
        androidx.compose.material3.TextButton(onClick = onAbout) { Text(stringResource(R.string.about)) }
    }
}

/** Over every screen of a demonstration: what it is, and the way out of it. */
@Composable
internal fun DemoBar(onLeave: () -> Unit) = androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.demo_bar), Modifier.weight(1f).padding(vertical = 6.dp), style = MaterialTheme.typography.bodyMedium)
        androidx.compose.material3.TextButton(onClick = onLeave) { Text(stringResource(R.string.demo_leave)) }
    }
}

/** Asked before a whole backup goes over the unit. `whole`: the app's own, Global Settings and all; HX Edit's gives its [count] presets alone, and says so. */
@Composable
internal fun RestoreAllDialog(count: Int, whole: Boolean, onGo: () -> Unit, onClose: () -> Unit, list: Boolean = false, settings: Boolean = false) = AppDialog(onDismissRequest = onClose,
    title = { androidx.compose.material3.Text(stringResource(R.string.restore_all)) },
    text = { SaidBody(Said.of(stringResource(if (whole) R.string.restore_all_how else if (list) R.string.restore_list_how else if (settings) R.string.restore_hxb_how_settings else R.string.restore_hxb_how, count)), Modifier.rolling()) },
    confirmButton = { androidx.compose.material3.TextButton(onClick = onGo) { androidx.compose.material3.Text(stringResource(R.string.restore_all_go)) } },
    dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } })
