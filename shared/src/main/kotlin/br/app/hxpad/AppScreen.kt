package br.app.hxpad

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.app.hxpad.platform.BackHandler
import br.app.hxpad.platform.kept
import br.app.hxpad.platform.openPage
import br.app.hxpad.platform.stringResource

private enum class Screen { Editor, Presets, Browser, Settings, About, Commands, Trial, Install, Kept, Equalize }

@Composable
internal fun App(model: HxViewModel, onBackup: () -> Unit, onPickFile: () -> Unit, onTone: (String) -> Unit, onMeters: () -> Unit,
                 /** opens the remote control */ onRemote: (() -> Unit)? = null, /** it is served now: this device goes to nobody else's */ serving: Boolean = false,
                 /** on a computer: opens the AI assistant's window */ onAssistant: (() -> Unit)? = null) {
    val st by model.state.collectAsStateWithLifecycle()
    val favourites by model.blockPrefs.favourites.collectAsStateWithLifecycle()
    // kept when Android makes the activity again (the language changed, or the app was let go in the background)
    var screen by rememberSaveable { mutableStateOf(Screen.Editor) }
    var browserCell by rememberSaveable { mutableIntStateOf(0) }
    var browserOf by rememberSaveable { mutableIntStateOf(-1) }       // the preset the list of models was opened on
    var settingsPage by rememberSaveable { mutableStateOf("") }      // the page the settings open at
    var footswitchAt by rememberSaveable { mutableStateOf(0) }      // the footswitch the settings' page opens with
    var footswitchHeld by rememberSaveable { mutableStateOf(false) }      // that one, or the preset's, at its hold
    var commandsAt by rememberSaveable { mutableStateOf(-1) }      // the slot the footswitches of the preset open at
    val context = br.app.hxpad.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(screen) { ErrorReports.screen = screen.name; model.metersSeen = screen == Screen.Editor || screen == Screen.Presets || screen == Screen.Browser; model.clearMessage() }     // what went wrong on one screen is not the next one's
    val unitWork by UnitWork.running.collectAsStateWithLifecycle()
    val installing = UnitWork.firmware.collectAsStateWithLifecycle().value > 0
    val autoBlocker = remember { AutoBlocker.available(context) }
    // over work on the unit there is no window to tap: it shows when the work ends
    if (!st.working && unitWork == 0) st.update?.let { offer -> UpdateDialog(offer, onUpdate = model::acceptUpdate, onLater = model::declineUpdate, onQuiet = model::installStopped, onInstall = { model.installUpdate(context) }, onClose = model::closeUpdate,
        onAutoBlocker = if (autoBlocker) ({ AutoBlocker.open(context) }) else null) }
    st.bridgeUpdate?.takeIf { it.step == BridgeUpdate.Step.WORKING || !st.working && unitWork == 0 && st.update == null }?.let { u ->
        val page = stringResource(R.string.bridge_update_page)
        BridgeUpdateDialog(u, onUpdate = model::updateBridge, onHow = { runCatching { context.openPage(page) }.onFailure { model.tell(page) }; model.closeBridgeUpdate() }, onClose = model::closeBridgeUpdate)
    }
    val told by model.told.collectAsStateWithLifecycle()
    // what went well is said in passing; what did not, or is to be read, waits to be closed
    val backupSaid = if (st.backupResult == "ok") stringResource(R.string.backup_done) else ""
    val briefly = remember(st.notice, backupSaid) { Said.of(st.notice.ifEmpty { backupSaid }).passing }
    if (briefly != null) androidx.compose.runtime.LaunchedEffect(briefly) { model.tell(briefly); if (st.notice.isNotEmpty()) model.clearNotice() else model.clearBackupResult() }
    else if (st.notice.isNotEmpty()) NoticeDialog(st.notice, model::clearNotice)
    // how a backup ended is said also when the unit went away with it
    else if (st.backupResult.isNotEmpty()) NoticeDialog(if (st.backupResult == "ok") stringResource(R.string.backup_done) else if (st.backupResult.startsWith(Backup.MISSED_PRESETS)) stringResource(R.string.backup_done_not_whole, st.backupResult.substringAfter('\n').replace("\n", "\n• ")) else if (st.backupResult.startsWith("ok\n")) stringResource(R.string.backup_done_but, st.backupResult.removePrefix("ok\n").replace("\n", "\n• ")) else stringResource(R.string.backup_failed, st.backupResult),
        onClose = { model.clearBackupResult() })
    // a move that would lose what this firmware has no place for: asked before anything is written
    else if (st.moveLoses != null && st.link == Link.Connected && st.backup == null) AppDialog(onDismissRequest = { model.answerMoveLoss(false) },
        title = { Text(stringResource(R.string.move_loses_title)) }, text = { Text(stringResource(R.string.move_loses, st.moveLoses?.names.orEmpty())) },
        dismissButton = { TextButton(onClick = { model.answerMoveLoss(false) }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { model.answerMoveLoss(true) }) { Text(stringResource(R.string.move_loses_go)) } })
    // presets half way to their new places: finished before anything else is done with them
    else if (st.unfinishedMove > 0 && st.link == Link.Connected && st.backup == null) AppDialog(onDismissRequest = {},
        title = { Text(stringResource(R.string.move_unfinished_title)) }, text = { Text(stringResource(if (st.moveUnsure) R.string.move_unfinished_unsure else R.string.move_unfinished) + editsNote(st, R.string.preset_paste_edits)) },
        dismissButton = { TextButton(onClick = model::leaveMove) { Text(stringResource(R.string.move_later)) } },
        confirmButton = { TextButton(onClick = model::finishMove) { Text(stringResource(R.string.move_finish)) } })
    // only for what has no question of its own: opening a file over edits of snapshots 4 to 9, which no copy holds
    if (st.dropAsk) AppDialog(onDismissRequest = { model.answerDrop(false) },
        title = { Text(stringResource(R.string.leave_title)) }, text = { Text(stringResource(R.string.leave_text, st.name) + editsNote(st, R.string.leave_edits)) },
        dismissButton = { TextButton(onClick = { model.answerDrop(false) }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { model.answerDrop(true) }) { Text(stringResource(R.string.discard)) } })
    // nothing was written for want of its copy: the person may say it goes without one, once
    if (st.noCopy) AppDialog(onDismissRequest = { model.allowNoCopy(false) },
        title = { Text(stringResource(R.string.kept_no_copy_title)) }, text = { Text(stringResource(R.string.kept_no_copy)) },
        dismissButton = { TextButton(onClick = { model.allowNoCopy(false) }) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { TextButton(onClick = { model.allowNoCopy(true) }) { Text(stringResource(R.string.kept_no_copy_go)) } })
    var restoreAll by remember { mutableStateOf(false) }      // the whole backup back: asked twice, since it writes over the unit
    // the backup it was asked for went with its session
    if (st.restore.isEmpty()) restoreAll = false
    if (restoreAll) RestoreAllDialog(st.restore.size, st.restoreWhole, onGo = { restoreAll = false; model.restoreAll() }, onClose = { restoreAll = false }, list = st.restoreList, settings = st.restoreSettings, edits = editsNote(st, R.string.preset_paste_edits))
    else if (st.restore.isNotEmpty()) AppDialog(onDismissRequest = { model.restorePreset(null) },
        title = { androidx.compose.material3.Text(br.app.hxpad.platform.stringResource(if (st.restoreList) R.string.restore_pick_list else R.string.restore_pick)) },
        text = {
            androidx.compose.foundation.lazy.LazyColumn(Modifier.height(360.dp)) {
                items(st.restore.size) { i ->
                    androidx.compose.material3.Text(st.restore[i].first, Modifier.fillMaxWidth().clickable { model.pickRestore(i) }.padding(horizontal = 8.dp, vertical = 11.dp))
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { model.restorePreset(null) }) { androidx.compose.material3.Text(br.app.hxpad.platform.stringResource(R.string.cancel)) } },
        dismissButton = { if (!st.restoreOne) androidx.compose.material3.TextButton(onClick = { restoreAll = true }) { androidx.compose.material3.Text(stringResource(R.string.restore_all)) } })
    var trialAsked by remember { mutableStateOf(false) }      // a firmware run from RAM is entered knowingly
    if (trialAsked) AppDialog(onDismissRequest = { trialAsked = false },
        title = { androidx.compose.material3.Text(stringResource(R.string.ram_trial)) },
        text = { SaidBody(Said.of(stringResource(R.string.ram_trial_enter)), Modifier.rolling()) },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { trialAsked = false; screen = Screen.Trial }) { androidx.compose.material3.Text(stringResource(R.string.ram_trial_continue)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = { trialAsked = false }) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } })
    var net by remember { mutableStateOf(false) }             // "Connect over the network" is open
    val offer by model.bridgeOffer.collectAsStateWithLifecycle()
    val offerServing = stringResource(R.string.net_serving)
    val offerWaits = stringResource(R.string.net_offer_work)
    offer?.let { b -> BridgeOffer(b, ends = when {
        st.working || st.busy || unitWork > 0 -> OfferEnds.Work
        st.link != Link.Connected -> OfferEnds.Nothing
        st.demo -> OfferEnds.Demo
        else -> OfferEnds.Session
    }, onAccept = { if (!model.connectOffered(b)) model.tell(if (serving) offerServing else offerWaits) }, onClose = { model.bridgeOffer.value = null }) }
    if (net && !serving && st.link != Link.Connected && st.link != Link.Connecting) NetConnect(model, onClose = { net = false })
    val demoFirst = stringResource(R.string.demo_leave_first)
    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        // shown whatever the link is: during the run the unit is other USB devices, and it may start from update mode
        if (screen == Screen.Install) { InstallScreen(bridge = remember { model.installBridge() }, lend = model::lendForFirmware, takeBack = model::takeBack, edits = editsNote(st, R.string.preset_paste_edits), onClose = { screen = Screen.About }, onInstalled = model::learnQuietly); return@Column }
        if (screen == Screen.Trial) { RamTrialScreen(lend = model::lendForFirmware, takeBack = model::takeBack, edits = editsNote(st, R.string.preset_paste_edits), onClose = { screen = Screen.About }); return@Column }
        if (screen == Screen.About) { BackHandler { screen = Screen.Editor }; About(st.updateChecking, st.firmware, st.runs.takeIf { st.link == Link.Connected }, board = st.link == Link.Connected && model.onBoard, onUpdate = { model.checkUpdate(byHand = true) }, onTrial = { if (st.demo) model.tell(demoFirst) else trialAsked = true }, onInstall = { if (st.demo) model.tell(demoFirst) else screen = Screen.Install }, onClose = { screen = Screen.Editor },
            bridge = model.bridge?.takeIf { st.link == Link.Connected }?.address, onLeaveBridge = { model.leaveBridge(); screen = Screen.Editor }, onRemote = onRemote, onAssistant = onAssistant); return@Column }
        if (screen == Screen.Equalize && st.link == Link.Connected) { if (st.demo) DemoBar(model::leaveDemo); EqualizeScreen(st, model, onClose = { screen = Screen.Editor }); return@Column }
        if (screen == Screen.Kept) { BackHandler { screen = Screen.Editor }; KeptScreen(st, model, onClose = { screen = Screen.Editor }); return@Column }
        if (st.link != Link.Connected) { Waiting(st, model::retry, onNet = { net = true }, onRemote = onRemote, onAbout = { screen = Screen.About }, installing = installing, onDemo = model::connectDemo, serving = serving, onStop = model::leaveBridge, network = model.bridge != null, last = if (serving || installing) null else lastPaired(model), onLast = model::connectBridge); return@Column }
        if (st.demo) DemoBar(model::leaveDemo)
        // the unit went to another preset under the list, or while the app was away: the cell it was opened for is another preset's now
        if (screen == Screen.Browser && browserOf != st.preset) androidx.compose.runtime.LaunchedEffect(Unit) { screen = Screen.Editor; model.editElsewhere() }
        if (screen == Screen.Commands || screen == Screen.Settings) BackHandler { screen = Screen.Editor }
        when (screen) {
            Screen.Commands -> CommandCenter(st, model.labels, model.settingDefs, blockRefs(st, model.catalog), FsActions(model::setCommand, model::setSetting, model::setBypassCc, { model.show(it); screen = Screen.Editor }, { n, held -> settingsPage = "Footswitches"; footswitchAt = n; footswitchHeld = held; screen = Screen.Settings }), onClose = { screen = Screen.Editor }, start = commandsAt, startHeld = footswitchHeld,
                clip = CommandClip(model::copyCommand, model::pasteCommand, model::copyCommands, model::pasteCommands, model::clearCommands))
            Screen.Settings -> SettingsScreen(st, model, onClose = { screen = Screen.Editor }, start = settingsPage, onPreset = { n, held -> commandsAt = n + 5; footswitchHeld = held; screen = Screen.Commands },
                footswitch = footswitchAt to footswitchHeld, onStarted = { footswitchAt = 0 })
            // the two lists stand over the editor they are opened from
            else -> SideList(if (screen == Screen.Presets) PRESETS_WIDE else MODELS_WIDE, onClose = { screen = Screen.Editor }, list = when (screen) {
                Screen.Presets -> ({
                    PresetList(st, onPick = { screen = Screen.Editor; model.changePreset(it) }, onClose = { screen = Screen.Editor }, onCopy = model::copyPreset, onPaste = model::pastePreset, onRename = model::renamePresetAt, onExport = { model.exportPreset(it) }, onExportHlx = { model.exportPreset(it, true) },
                        onCarry = model::carryPreset, onMove = model::movePreset, onErase = model::erasePreset)
                })
                // a negative cell asks for a cab for the block at that cell
                Screen.Browser -> ({
                    if (browserCell < 0) Browser(model.catalog, model.labels, st.dsp, st.runs.dspLimit, current = st.blocks.firstOrNull { it.cell == -browserCell }?.secondModel?.takeIf { it >= 0 }?.let(model.catalog::alone),
                        onPick = { screen = Screen.Editor; model.setCab(-browserCell, it, browserOf) }, onClose = { screen = Screen.Editor },
                        only = when (val c = model.catalog[st.blocks.firstOrNull { it.cell == -browserCell }?.model ?: -1]?.category) { "cab", "cab_ir_interp" -> setOf(c); else -> setOf("cab_ir_interp", "cab") },
                        favourites = favourites, onFavourite = model.blockPrefs::setFavourite)
                    else Browser(model.catalog, model.labels, st.dsp, st.runs.dspLimit, current = st.blocks.firstOrNull { it.cell == browserCell }?.model?.let(model.catalog::alone),
                        onPick = { screen = Screen.Editor; model.setModel(browserCell, it, browserOf) }, onClose = { screen = Screen.Editor },
                        favourites = favourites, onFavourite = model.blockPrefs::setFavourite)
                })
                else -> null
            }) {
                Editor(st, model, covered = screen == Screen.Presets, behind = screen == Screen.Presets || screen == Screen.Browser, onRemote = onRemote, onAssistant = onAssistant, onPresets = { screen = Screen.Presets }, onBrowse = { browserCell = it; browserOf = st.preset; screen = Screen.Browser },
                    onSettings = { settingsPage = ""; model.loadSettings(); screen = Screen.Settings },
                    onCommands = { commandsAt = -1; footswitchHeld = false; model.loadSettings(); screen = Screen.Commands },
                    onHolds = { n, held -> settingsPage = "Footswitches"; footswitchAt = n; footswitchHeld = held; model.loadSettings(); screen = Screen.Settings }, onAbout = { screen = Screen.About }, onMeters = onMeters, onBackup = onBackup, onPickFile = onPickFile, onTone = onTone, onKept = { screen = Screen.Kept },
                    onEqualize = if (model.equalizer.never) null else ({ screen = Screen.Equalize }))
            }
        }
    }
    // the editor says it itself, under its own bar
    if (st.link == Link.Connected && st.busy && st.target < 0 && st.backup == null && screen in setOf(Screen.Presets, Screen.Commands, Screen.Settings)) Working(Modifier.fillMaxSize())
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) { Passing(told) }
    if (st.link == Link.Connected) MessageOver(st.message, model::clearMessage)
}

@Composable
internal fun Waiting(st: UiState, retry: () -> Unit, onNet: () -> Unit, onAbout: () -> Unit, onRemote: (() -> Unit)? = null, /** a firmware is on its way in, begun by a screen that is gone */ installing: Boolean = false,
                     /** "Try without a unit"; null: not offered */ onDemo: (() -> Unit)? = null, serving: Boolean = false, /** ends the wait for another device's unit */ onStop: () -> Unit = {}, /** it is another device's unit that is being reached */ network: Boolean = false,
                     /** the paired device used last: one tap away */ last: Bridges.Bridge? = null, onLast: (Bridges.Bridge) -> Unit = {}) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (installing) stringResource(R.string.firmware_running) else when (st.link) {
            Link.NoUnit -> st.error.ifEmpty { stringResource(R.string.no_unit) }      // a bridge's session that ended says why
            Link.NeedsPermission -> stringResource(R.string.needs_permission)
            Link.Connecting -> st.error.ifEmpty { stringResource(R.string.connecting) }      // a unit that is waited for
            else -> st.error
        }, style = MaterialTheme.typography.titleMedium)
        if (st.link == Link.Connecting && (st.error.isNotEmpty() || network) && !installing) {
            Spacer(Modifier.height(16.dp))
            androidx.compose.material3.OutlinedButton(onClick = onStop) { Text(stringResource(R.string.net_leave)) }
        }
        if (st.link != Link.Connecting && !installing) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = retry) { Text(stringResource(R.string.retry)) }
            Spacer(Modifier.height(8.dp))
            if (last != null) {
                androidx.compose.material3.OutlinedButton(onClick = { onLast(last) }) { Text(stringResource(R.string.net_connect_last, last.name.ifEmpty { last.host }), textAlign = androidx.compose.ui.text.style.TextAlign.Center) }
                Spacer(Modifier.height(8.dp))
            }
            if (serving) Text(stringResource(R.string.net_serving), textAlign = androidx.compose.ui.text.style.TextAlign.Center) else androidx.compose.material3.OutlinedButton(onClick = onNet) { Text(stringResource(R.string.net_connect)) }
            if (onRemote != null) {
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.OutlinedButton(onClick = onRemote) { Text(stringResource(R.string.remote_control)) }
            }
            if (onDemo != null) {
                Spacer(Modifier.height(8.dp))
                androidx.compose.material3.TextButton(onClick = onDemo) { Text(stringResource(R.string.demo_try)) }
            }
        }
        Spacer(Modifier.height(24.dp))
        androidx.compose.material3.TextButton(onClick = onAbout) { Text(stringResource(R.string.about)) }
    }
}

/** Over every screen of a demonstration: what it is, and the way out of it. In a low window it is one thin line: the blocks' knobs need the height. */
@Composable
internal fun DemoBar(onLeave: () -> Unit) = androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.tertiaryContainer, contentColor = MaterialTheme.colorScheme.onTertiaryContainer) {
    val low = windowClass().height < 620.dp
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.demo_bar), Modifier.weight(1f).padding(vertical = if (low) 2.dp else 6.dp), style = if (low) MaterialTheme.typography.bodySmall else MaterialTheme.typography.bodyMedium)
        if (low) Text(stringResource(R.string.demo_leave), Modifier.clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onLeave).padding(horizontal = 24.dp, vertical = 3.dp), style = MaterialTheme.typography.labelLarge)
        else androidx.compose.material3.TextButton(onClick = onLeave) { Text(stringResource(R.string.demo_leave)) }
    }
}

/** Asked before a whole backup goes over the unit. `whole`: the app's own, Global Settings and all; HX Edit's gives its [count] presets alone, and says so. */
@Composable
internal fun RestoreAllDialog(count: Int, whole: Boolean, onGo: () -> Unit, onClose: () -> Unit, list: Boolean = false, settings: Boolean = false, edits: String = "") = AppDialog(onDismissRequest = onClose,
    title = { androidx.compose.material3.Text(stringResource(R.string.restore_all)) },
    text = { SaidBody(Said.of(stringResource(if (whole) R.string.restore_all_how else if (list) R.string.restore_list_how else if (settings) R.string.restore_hxb_how_settings else R.string.restore_hxb_how, count) + edits), Modifier.rolling()) },
    confirmButton = { androidx.compose.material3.TextButton(onClick = onGo) { androidx.compose.material3.Text(stringResource(R.string.restore_all_go)) } },
    dismissButton = { androidx.compose.material3.TextButton(onClick = onClose) { androidx.compose.material3.Text(stringResource(R.string.cancel)) } })
