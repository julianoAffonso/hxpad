# Coverage: what HXpad does, and how each thing is known to work

Brought up to 2026-12-27. Older rows say when they last ran on a unit; a row that says *never* has not. This is the list to
read before trusting HXpad as the only editor of an HX Stomp: every capability of the app, the code that does it, what it sends
the unit, what checks it, and whether it has ever run against a real unit. Three tables: the app's capabilities, HX Edit's
capabilities against the app's, and a customised firmware's (HXtra's) features against what the app shows of them.

**The computer's version** has the same screens and session. With a real unit it has run on a Mac with Apple silicon only:
editing, saving, routing, a firmware install, remote control with a tablet and a connection through the Bridge program. Windows
and Linux packages are built and tested without a unit, never with one; the Intel Mac package is built and not tried. None is
signed. The rows below that name no computer were seen on the Android app or from `desk`.

## How to read it

**Logic tests** are the automated tests (`./gradlew :core:test :app:testDebugUnitTest :desktop:test`). Those named `SessionTest` and
`HxViewModelTest` run the real session and the real view model against a **fake unit**
(`core/src/testFixtures/.../FakeUnit.kt`): a model of the unit written from the same reading the app was written from. A
test that passes there says the app sends what it means to send, in the order it means to, and copes with the answers a
unit has been seen to give. It does not say a unit does what the fake does.

`FirmwaresTest` runs the everyday things each on every firmware the fake plays: Line 6's own, HXtra, and HXtra with six and with nine
snapshots, there with one of the first three and one of its own playing. They are: connecting; a value and an on and off changed,
undone and redone; another model; a block added and taken out; a footswitch, a pedal, a MIDI CC and the snapshots given to a value and
taken away; each snapshot; a save loaded again; presets exchanged and copied; the DSP count, its limit and the refusal; the cable out
and in. The tables name it only where nothing else covers a firmware. The fake does not recall the values that snapshots 1 to 3 move, only
their on and off, so no test says that the screen follows those.

The screens and the session are one code for Android and for the computer's version (`shared/`), and so are their tests
(`shared/src/test`): each runs on both. What only one system has is tested in its own folder (`app/src/test`, `desktop/src/test`).

The same fake unit is what **Try without an HX Stomp connected** on the app's first screen connects to (`Demo.kt`, `DemoTest`): a demonstration,
with every model of the catalog and the Global Settings at the catalog's values. What works there says nothing about a unit either.

**Pictures** are the screens drawn with no device (`Pictures.kt`, `BridgePictures.kt`, `RamTrialPictures.kt`, into
`app/build/outputs/pictures`). A picture says a screen lays out; it says nothing of what a tap sends.

**On a real unit** says when the thing last ran on an HX Stomp, and how: *app* is the app on a tablet with the unit on
its USB port (by hand, or by `tools/smoke.sh`); *walk* is `tools/unit-check.sh`, which runs core, the code under the app,
from a computer, each step read back from the unit; *desk* is a single `desk` command. A walk checks the protocol, not the
screen, the sound or the LED; *sweep* and *smoke* are `desk sweep` and `desk smoke`, the same by another route. Firmware: the
owner's HXtra build v4, unless said; *stock* is Line 6's 3.80.0, run from RAM on the same unit. The app ran on stock on 23/12, on the tablet over the bridge.
The fake unit plays both (`FakeUnit.hxtra`).

**Risk if wrong**: *cosmetic* (looks wrong); *sound* (the unit plays something other than what the screen says);
*edits* (unsaved edits are lost); *storage* (stored presets, IRs or Global Settings can be damaged).

**Status**:

- **Covered**: a logic test, and seen working on a real unit in the form the code has now.
- **Logic only**: a logic test, but never on a real unit in the form the code has now.
- **Pictures only**: drawn, with no test of what it does and no run on a unit.
- **Untested**: no automated test. Where it ran by hand on a unit, the column says so: nothing guards it against the next change.

To bring it up to date: `tools/coverage.py` for the line numbers, `tools/unit-check.sh` for the walk, and
[the list for a person with the unit](DEVICE-CHECKLIST.md) for the rest.

## 1. The app's capabilities

### Connection

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| USB cable: find the unit, ask permission, open the three streams | `AndroidLink`, `HxViewModel.connect`, `Streams`, `Channel` | SYN, service select (6 editor, 4 notify, 2 librarian) | `SessionTest` "a session opens the editor and the notify service…"; `Wire`/`Streams` through `BridgeTest`; `AndroidLink` itself NONE | connect screens | app 21/12 (tablet); walk 23/12 (from a computer, by libusb: not `AndroidLink`) | edits | Covered |
| Streams kept alive (heartbeat each second; the unit drops one silent for 4 s) | `Streams.beat`, the view model's loop | HEARTBEAT | `SessionTest` "the streams are kept alive while a command takes long…" | – | app 21/12 (sequence-gap fix); walk 23/12 (three streams idle 300 s through the bridge, all answered after it) | edits | Covered |
| The app held by the system (another app in front, the screen off) for longer than the unit waits: seen at the next turn, connected again at once, no error and no report; an answer that came meanwhile is taken | `Streams.hushed`, `Streams.read`, the view model's loop | – | `SessionTest` "an answer that came while the app was held…", "a stream the unit dropped for its silence…"; `HxViewModelTest` "an app held by the system is connected again…" | – | never (a user's report of 26/12 on 0.1.369, Galaxy A54) | cosmetic | Logic only |
| A refusal (status, error) told once, session goes on | `Channel.request`, `HxViewModel.start` | any | `SessionTest` "a refusal carries…", "a session goes on after a refusal"; `HxViewModelTest` "a refusal is told once…" | – | app 22/12 (refusals seen) | cosmetic | Covered |
| Cable pulled / put back; a link that cannot be opened | `HxViewModel` receiver, `start` | – | `HxViewModelTest` "a link that cannot be opened is said…" and five on the end of a session and the next one's beginning; the detach and the permission's answer by Robolectric's broadcasts | – | app 21/12 | edits | Logic only |
| A change made on the unit reaches the screen | notify stream, `refresh` | 0x17, 0x16 | `HxViewModelTest` "a change made on the unit itself reaches the screen"; `SessionTest` "a knob turned on the unit…" | – | app 21/12 | cosmetic | Covered |
| Bridge: pairing code, TLS, one client, refusals | `core/Bridge*.kt`, `NetLink`, `desk/Bridge.kt` | (carries the link's transfers) | `BridgeTest` (24) | `BridgePictures` | walk 23/12 (loopback: 33 of 33 steps); a tablet over Wi-Fi, 24/12 | storage | Covered |
| Bridge: a whole session through it | the same, under `Session` | all | `SessionTest` "a session through the bridge…"; `HxViewModelTest` "the session goes through a bridge…" | – | walk 23/12 (loopback: 33 of 33 steps); a tablet over Wi-Fi, 24/12 | edits | Covered |
| Bridge in the app: find by mDNS, type an address, forget, disconnect | `Bridges`, `BridgeFinder`, `NetConnect` | – | NONE (60 % of `Bridges.kt` run by the pictures) | `BridgePictures` | a tablet paired by reading the QR code, 24/12; the rest not recorded | cosmetic | Pictures only |
| A bridge's QR link opened over a session or the demonstration: told what it ends, and refused over long work | `connectOffered`, `BridgeOffer` | – | `HxViewModelTest` "a bridge's link accepted over a session…"; `DemoTest` "a bridge's link accepted in the demonstration…"; `QrReaderTest` | – | never | edits | Logic only |
| The bridge's program: quits never over an install, its icon and menu, start with the computer, an install asked for as it stops is told that nothing began, what it starts ends with it, and on a Mac outlives a Ctrl-C that an install waits out | `bridge/gui`, `BridgeCommand`, `InstallJobs.hold` | – | `WorkingsTest`, `AutostartTest`, `BridgeListenerTest`, `RemoteInstallTest` "a bridge about to be stopped by hand…", "a start that comes as the bridge is being stopped…" | – | never (Cmd-Q and the Mac's log out: no test runs them) | storage | Logic only |
| A newer bridge told of (only when the bridge itself changed), put in from its window or from the app, and an app and a bridge too far apart told as they connect | `Updates`, `BridgeApp.putNewer`, `RemoteUpdate`, `HxViewModel.updateBridge`, `tools/bridge_version.py` | – | `UpdatesTest`; `BridgeTest` (four); `UpdateTest` (nine: also a link lost halfway, a bridge that cannot, another bridge meanwhile); `SourcesTest`; `bridge_version_test.py` | `UpdateTest`, `PicturesTest` | never (no unit needed) | – | Logic only. 26/12: a packaged bridge on a Mac replaced itself from its window and on an app's request, and kept the old one over a damaged download; 0.1.343 and this code spoke in both directions (simulated unit). Not on Linux with a screen, not from a tablet |
| Computer's version, remote control: off until turned on, the Bridge's own code and pairing; a device has the unit from when it asks to when it leaves, work here is never cut short for one, "Take back the HX Stomp", another code; on only with a unit on this computer's own USB (not another device's, nor the demonstration), waiting when it was left on without one, 2 minutes for one that left | `shared/RemoteControl.kt`, `desktop/Remote.kt`, `bridge/gui/BridgeKeeper.kt` | (carries the link's transfers) | `RemoteControlTest` (16: a firmware also goes to a unit in its updater, one being recovered goes on being served, a full disk does not keep it on); `BridgeTest` (a unit reached over the network is not given on) | `ScreenTest` | Mac (Apple silicon) with an Android tablet | edits | Covered |
| A phone's or tablet's remote control, from the same menu: off until turned on and never by itself when the device is; served on private addresses alone (the Wi-Fi's, a hotspot's), never the mobile network's or a VPN's, and on the next one when the network changes; announced as a computer's; its code hidden until asked for; the unit lent and given back as on a computer, and nothing here opened meanwhile; no firmware installed through it; on only with a unit on its own USB, waiting for one with no lock held, 2 minutes for one that left; never two devices serving each other; the device that edits goes back to a unit that blinked by itself | `PhoneRemote`, `PhoneServer`, `PhoneRemoteScreen` (app), `shared/RemoteControl.kt`, `bridge/src/common` | (carries the link's transfers) | `PhoneRemoteTest` (23, on Android 9 and 15; one pairs, edits, leaves, and edits here again); `PhoneRemotePictures` (13); `SharedPartTest` | `PhoneRemotePictures` | a tablet (Chuwi Hi10 XPro, Android 13) holding the unit, edited from a Mac over Wi-Fi, 27/12 | edits | Covered on a tablet; a phone and a phone's hotspot never tried |
| It goes on with the screen off: a foreground service with its notification and Stop, the device awake and its Wi-Fi quick only while it is on, both let go on every way out; Android's refusal turns it off and is said; the notification refused changes nothing, the local network refused is explained | `RemoteService`, `PhoneRemoteScreen` | – | `PhoneRemoteTest` "the service holds the device awake…", "a service ended by Android…", "refused by Android…"; `PhoneRemotePictures` "the notification is asked for…", "with the local network refused…", "the battery's own screen…" | `PhoneRemotePictures` | never | edits | Logic only. Android 17's own question is played, not asked |
| Computer's version, remote control on: closing leaves it by the clock (menu bar, tray) with its own icon and menu; off, or with no tray, closing quits; the launcher's drawing as its icons | `desktop/Stay.kt`, `BarIcon.kt`, `Logo.kt` | – | `StayTest` (6) | `ScreenTest` | – | none | Logic only |
| Linux with no screen: `--remote-control` serves in the terminal with the window's code, port and settings, tries again over a port in use, waits for a unit and says so once, never beside the window, ends on Ctrl-C; with no display the program says so and names the option; elsewhere it says it is for Linux | `desktop/NoScreen.kt`, `Single.kt`, `bridge/gui/BridgeKeeper.kt` | (carries the link's transfers) | `NoScreenTest` (11); `SharedPartTest` (the shared part reaches no class of AWT, JNA or the computer) | – | never on a Linux: the whole program was run on a Mac told it is one. `test-linux.sh` tries the packages, with a simulated unit, when the workflow runs | edits | Logic only |
| The Bridge's last version: says once per start, in its window, its menu and the terminal, that it became Remote control, and opens the download page | `bridge/Ended.kt`, `gui/View.kt`, `ViewState.kt` | – | `EndedTest`, `ViewStateTest`; `bridge/package/test-update.sh` (the published version updates itself to this one, with the same code) | `PicturesTest` | – | none | Logic only. 27/12: the published 0.1.364 for a Mac (Apple silicon) updated itself to it. Not on Linux nor an Intel Mac |
| The bridge installed and updated from a terminal, and an update cut short | `docs/bridge.sh` | – | `bridge/package/test-install.sh` | – | – | – | Logic only |
| Lend the USB to a firmware run from RAM and take it back | `HxViewModel.lend`/`takeBack` | – | used by every `HxViewModelTest` to end its session | – | never | edits | Logic only |
| A bridge's QR link accepted while the Global Settings are being read, or after an install that stopped: it connects; and when it cannot yet, the reason shows | `connectOffered`, `loadSettings` | – | `MeanwhileTest` "a bridge's link is followed while the settings are read…" | – | never | edits | Logic only |
| The app started again after Android ended it behind another one: the bridge that was in use is connected again (which one is kept with the screen's state, its code only with the paired bridges); one left or forgotten is not | `bridge`, `init` | – | `MeanwhileTest` "the bridge that was in use is found again…" | – | never | edits | Logic only |

### Presets

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| List of names | `Session.presetNames` | librarian 0x01 | `SessionTest` "a session opens…"; `HxViewModelTest` "a stock unit connects…" | preset list | app 21/12; walk 23/12 | cosmetic | Covered |
| Select; previous/next arrows | `selectPreset`, `changePreset` | 0x14, 0x17, 0x16 | `SessionTest` "selecting a preset loads…" | editor | app 21/12; walk 23/12 | edits | Covered |
| Leaving a preset with edits: Save / Discard / Cancel. Not asked when all that changed is the snapshot recalled, which the unit counts as an edit (`Session.onlyRecalled`, which leaves the tempo out when Tempo Select is Global, simulated unit only; `overSlot` says what else was found; `HxViewModel.clean`; with snapshots 4 to 9 in the preset, only when the app has followed it since the unit called it not edited). `desk recalled 0 125` on the owner's unit, firmware 1.1, three snapshots, 27/12: 361 of 362 recalls told, no edit missed; with firmware 1.2 from RAM and the snapshots never saved too, 608 of 610 (slot 68 has the two); with nine snapshots the app's own code on the owner's unit, 27/12, an HXtra with nine snapshots run from RAM: four recalls and away, not asked; a value turned in snapshot 5, asked | `changePreset`, `answerPending` | 0x47, 0x14 | `HxViewModelTest` "leaving a preset with edits asks first…", "a snapshot recalled is no edit to ask about…", "a snapshot never saved is no edit…"; `PresetSafetyTest` "leaving a preset with nine snapshots…", "a preset already edited in snapshot 5…" | dialog | app 21/12 (slot 123) | storage | Covered |
| Save (icon), Save as (slot and name) | `HxViewModel.save`, `Session.save` | 0x47 | `SessionTest` "a save's name is cut…", "a save the unit only acknowledges…", "a save's last answer that comes late…", "a save refused after its acknowledgement…", "a save that never ends…"; `HxViewModelTest` "a save writes the slot…" | save dialog | app 21/12 (Save); Save as with its overwrite warning: never | storage | Covered (Save as: Logic only) |
| Undo (reload the stored preset) | `selectPreset` of the same | 0x14 | as Select | dialog | app 21/12; smoke 22/12 | edits | Covered |
| Rename the loaded preset; rename any from the list | `renamePreset`, `renamePresetAt`, `Session.rename` | librarian 0x06 | `SessionTest` "a stored preset is renamed by the librarian…"; `HxViewModelTest` "a preset is renamed in the list…" | list menu | app 21/12 and 22/12 (slots 123, 124) | storage | Covered |
| Copy a preset, paste over another position | `copyPreset`, `pastePreset` | 0x14, 0x47 | `HxViewModelTest` "a copied preset is pasted over another position…" | list menu | app 22/12 (121 onto 124; the tempo of the copy was not compared; walk 23/12: a preset takes a tempo and the unit runs at it, in the edit buffer) | storage | Covered |
| Edited mark after a change the unit does not mark | `touched` | – | `HxViewModelTest` "a command set by the unit's own command marks…", "a held footswitch's block…" | – | app 22/12 (the defect it fixes was found on the unit); walk 23/12: the unit marks a hold's CC, and does not mark a command | edits | Covered |
| Move a preset to another position (the ones between step along), or exchange two. All are read and kept on the device before anything is written; a move cut short is finished from there. A unit whose positions of the move are all empty is asked about, and it can be left for later; two presets that differ in one thing (the rows, an end's value, a value of one snapshot) are two; the demonstration never offers it nor uses it up. On a firmware that lacks snapshots 4 to 9 that a preset has, the move is asked about before anything is written, and so is the end of one cut short | `Reorder`, `movePreset`, `finishMove` | librarian 0x04, 0x06; 0x15, 0x16, 0x19 (16), 0x47 | `HxViewModelTest` (5: down, up and exchanged, stopped half way, cut by the cable and never on another unit, kept beside another unit's); `PresetSafetyTest` (3: offered as unsure, the demonstration, presets with six snapshots; asked on a firmware without them) | `DialogPictures` | app 23/12, stock from RAM: 121 (loaded) exchanged with 122 (empty); the other 124 unchanged; app 26/12 (tablet, through the bridge): 123 exchanged with 125, the same but for the rows in series: each in the other's place, 122 and 124 byte for byte. A move over several positions, and a cut one: never on a unit | storage | Covered (exchange) |
| Delete a preset: an empty “New Preset” saved over it, as a restore saves; the stored one is read back | `erasePreset`, `HxbRestore.blank` | 0x16, 0x15, 0x47, librarian 0x04 | `HxViewModelTest` "a deleted preset is an empty one…" | list menu | app 24/12 (121 copied onto 124, then 124 deleted; the other slots unchanged) | storage | Covered |
| A save, or a reading, the unit refuses on the way to another preset: it stays on the one it has, still edited, the reason is told and the screen can be used | `go`, `saveFrom` | 0x47, 0x16 | `MeanwhileTest` "a refused save on the way…", "a reading refused before a change…" | – | never | edits | Logic only |

### The chain

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Add a block; change its model | `setModel`, `Session.setModel`, `Browser` | 0x28 | `SessionTest` "a model in a free cell…"; `HxViewModelTest` "a block is added, turned…" | browser, editor | app 21/12; smoke 22/12; walk 23/12 | sound | Covered |
| Move to a free position (button and drag), both rows | `moveTo`, `drop`, `Session.move` | 0x2b | `SessionTest` "a block moves to a free cell…"; `HxViewModelTest` "a move onto a taken cell is not sent" | editor | app 21/12 (slot 123); walk 23/12 | sound | Covered |
| Remove a block | `remove`, `Preset.withoutBlock`, `Session.write` | 0x16, 0x15 | `PresetTest`; `HxViewModelTest` "a block is added, turned…" | – | app 21/12; walk 23/12 | edits | Covered |
| A whole preset the unit accepts and drops: read back, sent again, never saved empty | `Session.write`, `NotTakenException`, `emptied` | 0x15, 0x16 | `SessionTest` (5, "a whole preset…", "dropped twice…"); `HxViewModelTest` "a block's removal the unit drops…", "a preset the unit keeps dropping…" | – | walk 23/12 (15 writes of 9 stored presets, all kept; 4 dropped the first time and kept the second) | storage | Covered |
| A whole preset the unit accepts while it keeps the one it had: noticed by reading the buffer before and after, said, never saved for the new one; what was moved for it goes back, and a paste under another block goes on to its end. What the firmware would take over an empty second row is tried by a way round first: another preset, or one without a second row, in two writes, the first marked as in series; an edit by moving the blocks to free columns and back. If that fails the preset that was there is put back | `Session.write`, `NotAppliedException`, `ignored` | 0x16, 0x15, 0x16 | `SessionTest` (4: "a whole preset accepted while the unit keeps…", "each thing a write changes…", "a preset that differs only…", "a restore over which…"; 5 on the way round); `HxViewModelTest` "a change the unit says yes to and does not make…", "a restore in place of which…"; `PresetSafetyTest` "a split that cannot be moved…", "a paste under another block is whole…" | – | the defect: smoke 23/12 on v4: More Blocks refuses it by design while two blocks share a column and one is on the second row (or the rows are in series), after having said "accepted"; the guard: walk 23/12 (two changes not made, both noticed). The way round: never on a unit | storage | Covered |
| On and off | `setOn` | 0x29 | `SessionTest`, `HxViewModelTest` | editor | app 21/12; walk 23/12 | sound | Covered |
| Amp with cab, dual cab, take the cab away | `setCab`, `setSecondValue` | 0x28 (cab), 0x1e (part 1) | `SessionTest` "an amp takes a cab…"; `PresetTest` | panel | app 22/12; walk 23/12 | sound | Covered |
| Split and merge: values, the split's kind | `setEndValue`, `setSplitModel`, `Preset.withSplit` | 0x1e (cells 10, 19), 0x15 | `PresetTest` "the split and the merge of a two-row preset…" | editor two paths | app 22/12 (Crossover, 1200 Hz typed); walk 23/12: the values; the kind and the positions were refused by More Blocks, since the walk had two blocks in one column (corrected since, not walked again) | sound | Covered |
| Split and merge positions along the path: dragged, or by Move | `setRoutingPosition`, `Junctions`, `Preset.withRoutingPosition` | 0x15 | `PresetTest`; `JunctionTest` | editor two paths | app 22/12 (split at 2, mix at 8); 25/12 (the mixer dragged and moved; the split dragged, a block of path B pushed); walk 23/12: the values; the kind and the positions were refused by More Blocks, since the walk had two blocks in one column (corrected since, not walked again) | sound | Covered |
| Path B: blocks on the second row; "+ Path B" folded on a phone | `Editor` | 0x28 | `SessionTest` (row B cells) | editor phone two paths | app 21/12 (tablet); the phone's fold: never | cosmetic | Covered (fold: Pictures only) |
| More Blocks: 8 or 16, "+" offered or not | `maxBlocks` from setting 245 | 0x18 | `SessionTest` "a ninth block is refused by a unit that takes eight"; `HxViewModelTest` "a customised unit tells…" | editor sixteen | app 21/12 (off: no "+" at 8); on, a ninth block: never (More Blocks was off) | cosmetic | Logic only |
| Input: source (Main, Return, USB 5/6) | `setInputSource`, `Preset.withInputSource` | 0x15 | `PresetTest` | IN panel | app 22/12 with other numbers; the numbers of now: walk 23/12; never by ear | sound | Covered |
| Input gate, threshold, decay; output pan and level | `setEndValue` | 0x1e (cells 0, 9) | `PresetTest` (end values); the live write: NONE in the app's tests | IN/OUT panels | app 21/12 (the same value rewritten only); walk 23/12 | sound | Covered |
| The lists of presets and of blocks: a narrow list over the editor, dimmed behind it; a touch beside it, or back, closes it and does nothing else | `SideList`, `PresetList`, `Browser` | – | `SideListTest` (3, by the pointer, on the demo's unit) | `HelpPictures`, `HelpScreens` | – | – | Logic only |
| The computer's window comes back with its size, on its screen | `Place` | – | `PlaceTest` | – | – | – | Logic only |
| Path B out by the Send jacks, its own output (entry 19: key 16 select 6, key 18 off) | `setOwnSend`, `Preset.withOwnSend` | 0x15 | `OwnSendTest`, `HlxTest` | – | tried 27/12/2026 on HXtra 3.80 by the app: there and back, undo, redo, the split moved, blocks put in and out; what is heard was not measured | value | Covered; its Level and Pan are kept at 0 dB and the middle |
| Routing: where each path comes in from and goes out to (the Routing window, from the menu and the input, output, split and mixer panels): input source, output A's pan, the split Y's balances, the mixer's pans, path B by the Send with its side, a Return block added first on B; anything else is shown as custom and left as it is. The same choice as one tap each in the mixer's panel (and the split's, in a wide window); a side of the Main for each path ends the chain in L and R; a Return is not offered over the DSP limit, by the catalog's cost. The window starts by how many lines there are; two lines asked for over an empty path B are kept in the app, unwritten, and go with its first block (a unit taking a split over an empty second row is not known) | `Preset.routes`, `Preset.withRoutes`, `RoutingDialog` | 0x15; 0x28 and 0x15 for the Return | `RoutingTest`, `RoutingViewTest` (the three kinds of firmware), `HlxTest` | – | tried 27/12/2026 on HXtra 3.80 by the app: every way out of B, two instruments, undo, redo, a Return added, a second one on its jack refused and said; the sides measured with sound sent in by USB 5/6 and heard on the USB outputs (the other side silent), not with cables; the same on stock 3.80.0 from RAM, 27/12/2026: all of it, and the sound of each way out of B, of two instruments and of the left alone with a mono block on B. Found there: over a path B made block by block that firmware says the split is at 0, and with the first whole write puts it just before B's first block; two instruments now write it at the start. A Send 1/2 block on A as it comes leaves the Main silent by itself, with any routing | sound | Covered |
| Routing by sides and shapes (HXpad after 0.1.462): five shapes read from the routes, and for each path the jack pair and the side it comes in by and goes out by. A side alone, a path crossed to the other side or taken to both from one, path A by the Send and a Return of B's own take blocks the app puts (Pan, Gain, Send with Dry Thru down, Return), noted with their cost and taken out when not needed. Outputs change over a Crossover, A/B or Dynamic split without touching it; only a choice that needs a Y replaces it, asked first. A Send block is put only for a lit Send, and no kind of split but the Y. Main and Send at once is in core and not offered | `Preset.wiring`, `Preset.blocked`, `Preset.plan`, `Session.route`, `RoutingDialog`, `RoutingDrawing` | 0x15; 0x28 for the blocks | `RoutingTest` (every shape by input and output written and read back, or refused with its reason), `RoutingViewTest` (the three kinds of firmware), `RoutingTapTest` (jacks, names, a dimmed jack and the question about the split, tapped at three sizes), `ScreenTest` | routing | 27/12/2026, by the app's own `Session.route` in the edit buffer, sound sent in by USB 5/6 and heard on the USB outputs, **on HXtra 3.80 and on Line 6's 3.80.0 from RAM, the same on both**: eight routings read back as asked and sounded only where told. Both paths from the right by one Pan before the split, A to Main L and B to Main R; the same through a Crossover; A from L to Send L with B from R to Main R; A from R to Main L with B from L to Main R; one path from R to Send R; one path from L to Main R through a mono compressor; A from L to Main L with B from R to the Send; and one path from L to both ends, which stereo blocks alone left on the left: the app has put a mono Gain there since. That Gain took both paths across in the crossed routing, on both firmwares; a Pan and then the Gain to both ends was heard on HXtra 3.80 by separate commands, and later by the app. In every one the Main was also on USB 1/2 and the Send on USB 3/4. On HXtra 3.80 alone, by separate commands: Send 1, Send 2 and Send 1/2 at the end with the Main silent; the Y's balances. **Not measured**: a Return as a source, with sound in it; the Dynamic split; an amp as the mono block; Main and Send at once; real cables Later the same day, on HXtra 3.80 only: one side in and both out by the Gain put here, on one line and on two, and taken out again; both paths from the right through an A/B split; A apart while B has a Return of its own (nothing of A in B; the Return itself had no sound sent in). A mono Gain at 0 dB gave 6 dB less than the stereo blocks beside it, so the one put here is at 6.02 dB: every side then gave the same -28 dB. 28/12, nine snapshots from RAM: the Pan and the Gain put here are on in all nine, with Snapshot Edits on Recall and on Discard. | – | Partly |
| Path B's own input (entry 10, key 14) | – | – | – | – | a unit empties its edit buffer for it (27/12/2026, Return, with the split at its place and at 0) | – | **Not offered**: a Return block first on path B does it |
| A pair of cabs is made of the models with Pan and Delay (`WithPan`), one cab of the plain one | `setCab`, `Catalog.paired` | 0x28, 0x1e | `CabTest` | – | the pairs in a unit's own presets, read 27/12/2026; the change too, 27/12/2026 | value | Covered |
| Undo and redo one edit at a time: at most 50 steps of the preset in use; a change made on the unit is a step of its own, told when undone; a recalled snapshot is no step; another preset starts over; a step goes back to the snapshot it was made in when that is in the other bank (4 to 6 or 1 to 3), one made just before a footswitch goes there too; only the step on which a file came says its snapshots 4 to 9, so a name given to one since stays; the same preset loaded again starts over when it has such snapshots; nothing is written if the unit has gone to another preset; a step the unit does not take is said, and the next Undo goes to the one before it; where More Blocks takes no whole preset, a block moved, its values and its on and off go back by the commands for one block (`Session.stepped`) | `History`, `undo`, `redo` | 0x16 (read after a change), 0x15 | `HistoryTest` (6); `HxViewModelTest` (5 on undo); `PresetSafetyTest` (5: between the banks, the preset loaded again, a preset the unit went to, over an import); `RowsTest` "in series on a build that takes no whole preset…" (3); `SessionTest` (2: "a block moved in series goes back…", "there values and what is on…") | editor bar | app 27/12, the app's own code on a unit, the same HXtra without PR 505, rows in series: a block moved down, undone, redone, undone, and a value undone, each read back, nine snapshots with their own values after it. 28/12, the installed build: two knobs in a row are two steps, two at once one, and another preset loaded in the middle of a turn keeps its own values. The unit takes the split along with a block that goes down and leaves it there: the app puts it back (0x2e, 0x2f) | edits | Covered |
| Clear all blocks, asked first; one undo brings them back; over two blocks in a column or rows in series by the way round (`Session.around`) | `clearBlocks` | 0x15 (0x2b) | `HxViewModelTest` "clearing all blocks is one write…"; `RowsTest` "all blocks are cleared over a pair…" | `HxEditPictures` menu, clear-blocks | app 26/12 (tablet, through the bridge): two blocks in a column cleared, and brought back by one undo; desk `waycheck` on a unit, 26/12, slot 125: over a pair and over rows in series, every block out, an ordinary preset, the upper one out, and the old preset put back each time | edits | Covered |
| Snapshot Bypass: a block the snapshots leave on or off | `Preset.snapshotFollows`, `setSnapshotFollows` | 0x15 (section 10, key 13: the firmware's own writer and reader of a preset) | `HxViewModelTest` "a block is taken out of the snapshots' on and off…"; `HlxTest` | `HxEditPictures` snapshot-bypass | never | sound | Logic only |
| What is open or under the finger when the unit goes to another preset: the list of models and the cab choice close and say so, also when Android ended the app meanwhile; a held footswitch's question, a command not sent and a block being dragged are let go; and every edit of a cell, a slot or a snapshot is made only if the unit is still on the preset it was asked on | `HxViewModel.here`, `App`, `Carry`, `CommandCenter` | 0x17 before the edit | `MeanwhileTest` (6: "no edit of one preset…", "the list of models closes…", "a list of models that Android brings back…", "a command not sent yet…", "the question about a held footswitch…", "a block under the finger…") | – | never | edits | Logic only |
| With a screen reader, the lists of one choice (how the rows run, the split's kind, the input) say which one it is | `RowsDialog`, `Editor` | – | `MeanwhileTest` "a list of one choice tells which one it is" | – | never | cosmetic | Logic only |

### Values

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| A knob turned, live; only the last of the values waiting is sent | `setValue`, `latest` | 0x1e | `HxViewModelTest` "of the values waiting for one knob only the last is sent"; `SessionTest` "a value of another type… is refused" | panel | app 21/12 (sliders); walk 23/12 | sound | Covered |
| Rotary knobs: drag, fine drag, arc, stepped whole numbers, two keys, switch | `Knob.kt`, `Panel.kt` | 0x1e | `Pictures` (a knob turns under a finger and tells accessibility what it is) | panel, knobs | never (replaced the sliders on 22/12) | sound | Pictures only |
| Typed value, with "Default: x" | `Panel`, `Fields` | 0x1e | NONE | value dialog | app 22/12 (the dialog of before the knobs) | sound | Pictures only |
| Lock: closed, a drag changes nothing and says so; on a computer it starts open and stays as it was left | `Panel`, `Editor` | – | `Pictures` (locked; a locked knob says so, a scroll does not); `KnobsWithAMouseTest` | panel locked | app 21/12 | sound | Covered |
| List values by name (mic, voicing, note division…); two-state choices as two keys | `Panel`, `Knob`, `Catalog.Knob.labels` (made by `tools/catalog.py` from the firmware) | 0x1e | `ChoiceNamesTest`; `tools/catalog_test.py` (which names a knob gets) | panel | never | sound | Logic only |
| A block refused for want of a place for IRs says so, and what to do, not "no DSP": put in, a cab added, pasted, from a `.hlx`, by an assistant. One 2048 IR or a dual one takes both places, a 1024 IR or a newer cab one, a classic cab none | `irPlaces`, `Preset.irClash`, `HxViewModel.lack` | 0x28 | `IrPlacesTest` (the 32 combinations as a unit answered them, over the rule and the made-up unit; a real lack of DSP keeps its words) | – | the rule: `desk irlimit`, 28/12 on HXtra 1.3 (33 combinations, edit buffer only), not tried on Line 6's own firmware; the message: never on a unit | cosmetic | Covered |
| IR and capture slot pickers | `pickIr`, `Panel` | 0x1e, librarian 0x0d | `HxViewModelTest` "a wav goes to the first free IR slot and the block is pointed at it" | IR list | app 22/12 | sound | Covered |
| Which firmware the unit runs: Line 6's until it proves otherwise; another version or device: said, and nothing written that the catalogs would decide | `Firmware.of`, `HxViewModel.use`, `unknownFirmware` | 0x16, 0x50, 0x36, 0x18 (210, 244, 245, 229, 253) | `FirmwareTest` (every model of both catalogs); `SessionTest` "the fake unit plays both firmwares…"; `HxViewModelTest` "a stock unit connects…", "a customised unit tells…"; an unknown version: NONE | `StockPictures` | desk 22/12 on v4 and on stock: each told right | storage | Covered (unknown version: Untested) |
| The catalog of the unit's own firmware: models, knobs, costs, settings; a block's knobs named only when its values are that model's; HXtra's catalog made of two images (no build holds every feature): Distortion Mix, the compressors' meter and DI Blend knobs, Metronome, MIDI, Phones and Hold Sustain beside NAM and Bassist | `Catalog.on`, `Catalog.knobs`, `Catalog.named`, `Firmware.placed`, `Settings.on` (made by `tools/catalog.py`, `tools/settings.py` from each image) | – | `FirmwareTest`; `SettingsTest`; `tools/catalog_test.py` | `StockPictures` | sweep 22/12: 126 of 126 presets agree on v4 (768 blocks) and on stock (720; 8 presets load empty there, next row) | sound | Covered |
| A preset with HXtra's extra gate values on Line 6's firmware: the values taken off before it is written (file, backup, copy); one that a pedal or a snapshot moves by such a value is refused, never saved empty | `Catalog.fit`, `Preset.fitted`, `Session.load` | 0x14, librarian 0x04, 0x15 | `PresetTest`, `FirmwareTest`; `HxViewModelTest` "on Line 6's firmware a preset of HXtra's is copied…", "a preset of HXtra's that cannot do without…", "on Line 6's firmware a backup of HXtra's…" | – | desk 23/12 on stock: 8 of 8 empty as stored, 8 of 8 kept fitted, in the edit buffer; the copy and the restore, which save: never | storage | Logic only |
| A value's units as the unit shows them (0–10, dB, Hz, ms, %), read and typed | `Units`, `Knob`, `Panel` | – | `UnitsTest` (5) | `DialogPictures` units | app 23/12 (seen); not compared one by one with the unit's screen | cosmetic | Covered |
| The levels, the measured load and the VOLUME knob go on while a reading of the edit buffer is put off (the unit saying over and over that something changed); where the unit is, is asked only when it says something | `HxViewModel.news`, `Calm` | 0x36, 0x17 | `MeanwhileTest` "the levels and the volume go on…"; `CalmTest` | – | never | cosmetic | Logic only |

### A block's copy, favourites, defaults

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Copy a block; paste on a free position or over a block. Copied while snapshots 4 to 6 play it is as heard | `copyBlock`, `pasteBlock`, `Blocks` | 0x28, 0x1e, 0x29 | `BlocksTest` (20); `HxViewModelTest` "a copied block is pasted into another preset…"; `PresetSafetyTest` "a block copied while snapshot 5 plays…" | block menu, paste dialog | never | edits | Logic only |
| The paste brings what was assigned (footswitch, controllers, CC, each snapshot's on/off) | `carry`, `Blocks.assign`, `Blocks.ranged` | 0x15, 0x25, 0x3f | `BlocksTest`; `HxViewModelTest` "…with its values and what was assigned to it", "a paste whose footswitch is taken there…" | – | never as a paste; its pieces: walk 23/12 | edits | Logic only |
| A paste the unit refuses: says why (DSP or position) | `pasteBlock`, `Blocks.fits` | 0x28 | `HxViewModelTest` "a paste the unit refuses says whether its DSP count leaves room…" | – | never | cosmetic | Logic only |
| A block over the DSP limit: refused in words, the preset stays; the limit is 9000, or 9500 where the build says it has `real_costs` | `setModel`, `Why`, `Firmware.dspLimit` | 0x28 (error -306) | `HxViewModelTest` "a block over the DSP limit is refused in words…"; `FirmwaresTest` "the DSP shown is the unit's…" (at each firmware's own limit); `BrowserTest` (the catalogue's header says it); `FirmwareTest` "theDspLimitIsLine6s…" | – | 26/12, slot 125 unsaved, a build with real costs: about 11564 refused with -306, about 9110 taken; 9000 by a tester's report on HXtra's own code (issue 18) | cosmetic | Covered |
| The copy outlives the app | `BlockPrefs.clip`, `Blocks.encodeClip` | – | `BlocksTest` | – | never | cosmetic | Logic only |
| Favourite models | `BlockPrefs`, `Blocks.favourites` | – | `BlocksTest` | browser | never | cosmetic | Logic only |
| A model's own starting values | `saveDefault`, `startWithDefault` | 0x1e | `BlocksTest`; `HxViewModelTest` "a model's saved default is applied to a new block of it" | – | never | sound | Logic only |

### Footswitches

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| A block's on/off on FS1..FS5, momentary, none | `setBypassSwitch`, `Preset.withBypass` | 0x15 | `PresetTest`; `HxViewModelTest` "a block's on and off goes to a footswitch and leaves it" | footswitch dialog | app 22/12, read back; never stepped on; walk 23/12 | sound | Covered |
| A footswitch's own name and colour | `setBypassSwitch`, `setController`, `Preset.withSwitchLook` | 0x15 | `PresetTest`; the same `HxViewModelTest` | switch dialog | app 22/12 (name read back; the LED not looked at); walk 23/12 | cosmetic | Covered |
| What a hold does, chosen by its result | `Holds.kt`, `FootswitchPanel` | 0x19 (settings 210–214, 218–222), 0x3f, 0x31 | `HoldsTest` (6: the exact writes of each choice) | footswitch panel | never in this form | storage | Logic only |
| What a footswitch does in every preset is chosen in the global settings, and what is one preset's own with that preset; each window says the other half in one line, which leads there at the same footswitch | `FootswitchPanel`, `Across`, `everywhere` | none of its own | `FootswitchScopeTest` (press and hold, by the texts, what is offered and the way across; the demo's unit) | footswitch panel | never in this form | none | Logic only |
| All a preset gives a footswitch or a pedal is shown wherever they are: the blocks, and the values moved with their two ends, under the name the preset gives it; each opens the block it is of | `Refs`, `Moved`, `Given`, `pressShort`, `CommandCenter` | none of its own | `GivenTest` (nodes and controllers in the shape of a preset played live), `HoldsTest` | command center | never in this form | none | Logic only |
| FS3 to FS5 taken from the presets by a function of the unit: said over what the preset gives them (`Holds.taken`), with one tap to "Stomp n"; the summaries show the function that acts | `Holds.taken`, `Taken` | 0x19 (97, 98, 99) | `HoldsTest`, `FootswitchScopeTest`. The rule is from the firmware's code (HXtra's m4/command-center.md); a foot on the unit has not tried it here | footswitch panel | never in this form | storage | Logic only |
| A held footswitch turns a block on and off (FS6..FS10 through CC 20..24) | `setBypassCc`, `Session.setBypassCc` | 0x3f | `SessionTest` "a block's on and off goes to a MIDI CC…"; `HxViewModelTest` "a held footswitch's block…" | – | smoke 22/12; walk 23/12; never held by a foot | sound | Covered |
| Hold functions and hold time in Global Settings | `setSetting` | 0x19 | `HxViewModelTest` "a setting is written in the type given…" | settings footswitches | app 21/12 (FS1 hold to Tuner and back), 22/12 (hold FS1/FS3 = preset down/up) | storage | Covered |

### Controllers

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| A value on EXP 1/2, a footswitch, the snapshots; minimum and maximum; none. One taken away changes the numbers of those after it, by which snapshots 4 to 9 keep their values: each of those snapshots is played, read, and given its values again after the write; a new one, or one that goes from a pedal to the snapshots, in a number those snapshots may still have an old value for is given the preset's there (numbers left free since the preset was loaded, and those in the stored preset's tables); with Snapshot Edits on Discard that cannot be done, and is said | `setController`, `Preset.withController`, `Preset.without`, `Session.write` (`carrying`, `old`), `laterLost` | 0x15; 0x65, 0x1e | `PresetTest` (13 on controllers); `SecondBankTest` (13 on the values by number); `FakeUnit.renumber`; `HxViewModelTest` "a value goes to a pedal with its two ends…" | controller dialog | app 22/12, read back; never with a pedal moved; walk 23/12; desk `controlcheck` on a unit, 26/12, slot 125: the defect seen, and the values given back in the six snapshots by the same steps, twice; then by the app's own code: one taken away with snapshot 1 and with 5 playing, by a write and by the unit's command, and a snapshot, pedal or MIDI CC control put on it after, all six snapshots right (6 to 12 s; one with nothing old, 1 s) | sound | Covered |
| A value on a MIDI CC | `setMidiController`, `Session.assignController` | 0x25 | `SessionTest` "a value goes to a MIDI CC…"; the same `HxViewModelTest` | controller dialog | app 22/12; walk 23/12 | sound | Covered |
| A MIDI CC's two ends | `Preset.withControllerRange`, `Blocks.ranged` | 0x15 | `BlocksTest` | – | walk 23/12 | sound | Covered |
| A held footswitch steps a value, of a block or of an end (FS6..FS10 through CC 20..24) | `setHeldController`, `Holds.heldBy` | 0x25, 0x15 | `HxViewModelTest` "the split pushes path B's block ahead of it, and a held footswitch steps a value of it" | – | app 25/12: hold of FS2 on the Mixer's B Level, with its two ends, read back; never held by a foot | sound | Covered |
| Controllers on a value of the split, the merge, the input, the output | `setController`, `valuesAt`, `endCell` | 0x15 | `HxViewModelTest` "a footswitch on the mixer shows, changes its ends and goes, as one on a block" | – | app 25/12: FS1 on the Mixer's B Level, with a name and a colour, read back; FS3 on the split, FS1 on the output, EXP 1 on the input's threshold, read back; never stepped on | sound | Covered |
| MIDI learn: the CC of a pedal on the Android device, by USB, a MIDI interface or Bluetooth | `MidiEars`, `LearnPanel` | – | `MidiLearnTest` (with the order a pedal is closed in); `DialogPictures` learnCc | controller dialog | **never** with a real pedal | – | Logic only |

### Snapshots

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Recall | `recallSnapshot` | 0x58 | `SessionTest` "snapshots are recalled, named, copied and pasted…"; `HxViewModelTest` "snapshots are recalled, named, coloured…"; `PresetSafetyTest` "a snapshot of the first bank recalled reads the preset once…" | editor | app 21/12; walk 23/12 | sound | Covered |
| Rename | `renameSnapshot` | 0x59 | the same | menu | smoke 22/12; walk 23/12 | cosmetic | Covered |
| Colour | `setSnapshotColour`, `Preset.withSnapshotColour` | 0x15 | `PresetTest`; the same `HxViewModelTest` | menu | app 22/12 (green, read back); walk 23/12 | cosmetic | Covered |
| Copy and paste | `copySnapshot`, `pasteSnapshot` | 0x5a, 0x5b | the same | menu | app 22/12; walk 23/12 | sound | Covered |
| A value kept by each snapshot | controller source 9 | 0x15 | `PresetTest` (snapshot values) | – | app 22/12, read back | sound | Covered |
| A block's on/off in each snapshot | the unit keeps it as blocks are switched; a paste writes it (`Preset.withSnapshotState`) | 0x29; 0x15 | `PresetTest`; `BlocksTest` | – | by switching: app 22/12; written into the preset: walk 23/12 | sound | Covered |
| A block of a build the app has no catalog of: the model's own knobs keep their names, the build's added values are numbered and stepped from where the unit has them (no range is made up), the same for a model in no catalog | `Catalog.knobs`, `Firmware.added`, `Panel` (`Nudge`), `Units.nudged` | 0x1e | `FirmwareTest` (`aBlockThatGoesOnAfterItsModelKeepsTheModelsNames`), `UnitsTest` | – | never (reported on another build: issue #7) | sound | Logic only |
| Names from the user's own firmware file: a build with knobs, blocks or Global Settings of its own shows them by name once its .hxf is picked (read on the device, kept in the app's files, nothing sent); read without asking after an install from the app; a file that is no HX Stomp 3.80 firmware is refused and what was in use stays. The file is used only for a unit of its build: a build that answers build info holds the same list in its file, and the two lists are compared (a unit that names none does not run it); for a file without one, the features the unit names are compared with the knobs, blocks and settings the file has. The window says when a file is kept but not in use, and why (another build's, a unit on Line 6's own firmware, a file with only Line 6's names, another model of unit). Where the unit does not say what it has the names are used and no value of a preset is cut for them. A build's setting the app does not know is shown and not written. What is kept is replaced in one step, outlives the session, and is read from the device once | `Learned` (`Kept.place`), `LearnDialog`, `HxViewModel.learn`, `Catalog.learnedFor`, `Catalog.marks`, `Settings.locked`, `FirmwareCatalog.buildInfo`, core's `FirmwareCatalog`, `FirmwareSettings`, `Thumb` | – (a file is read; the unit is not asked) | `LearnedTest`, `LearnedUseTest`, `InstallOnceTest`; core's `FirmwareCatalogTest`, `FirmwareSettingsTest`, `ThumbTest`; against tools/catalog.py and settings.py on real files where HXF_STOCK or HXF_IMAGES names them (`FirmwareCatalogRealFilesTest`, `FirmwareSettingsRealFilesTest`, `ThumbOracleTest`) | menu; a block's actions | app on a tablet, 25/12: a 45 MB build read in a few seconds (827 models, 60 settings), a file that is no firmware refused in plain words | – | Covered for reading; names of another person's build, and which unit a file is used for, not seen |
| HXtra's More Snapshots (snapshots 4 to 6): which one plays, their names in the bar, choosing one; while one of them plays the edit buffer is read only when the blocks themselves may have changed (the unit answers a read with a recall that is heard, and with the first bank's values); a build that cannot say which bank plays is not read over and over. Snapshots 4 to 6 are edited as they play: values and on and off by the block's own commands, the screen following what the unit says instead of reading the edit buffer (which is the first bank's then); a whole write goes with the first bank's document and comes back to the snapshot; a name by the firmware's command for the six. The save goes out from any of the six. Undo and redo there go by the blocks' own commands, or by a whole write with what a snapshot keeps of its own as the first bank has it. With Snapshot Edits on Discard what was changed in the snapshot is sent again after a read or a write. A snapshot's LED colour, of the six, on a build whose banks command gives them (key 4) and takes one (key 0x5d): a build that does not is never sent it, for it would take the request for "play this snapshot"; there the colour stays with 1 to 3. The button of the snapshot that plays opens the menu for any of the six. A stored preset carries them (key 0x64): a restore, a move or a file brings them, or none, and never those of another preset; the output, the input, the split, the mixer and a cab turned there are followed and undone | `Session.snapBanks`, `selectSnapshot`, the editor channel's gate (`OtherBankException`), `HxViewModel.refresh`, `Calm` | 0x65 (HXtra's own) | `SessionTest` (four), `HxViewModelTest` (three), `CalmTest`; `FakeUnit.moreSnapshots`; `SessionTest` (read as played, edit, whole write and back, rename), `HxViewModelTest` (shown as it plays and edited there, a name for any of the six); `SessionTest` (Discard, the save of the six); `HxViewModelTest` (a colour for any of the six; a build without colours is not asked); `SecondBankTest` (30), `PresetSafetyTest`; the whole write that says "none" (an empty key 0x64): never on a unit | – | desk `banks` on a unit running an HXtra build with More Snapshots from RAM, 25/12: 4, 5 and 6 chosen, the edit buffer not read while one played, back to 2 and 1; app on a tablet through the bridge, 25/12: the six in the bar, 4 chosen, the notice shown. A snapshot chosen on the unit while the app is open: not seen; 25/12, same unit: a snapshot chosen by MIDI CC 69 with the app open was followed (1, 5, 2); in snapshot 5 a block turned off and a knob moved stayed that snapshot's own, a whole write kept them and came back to 5, a block was added; on the tablet a block turned off in 5 showed on in 1 and off again in 5. The save with snapshot 5 playing into the test slot, then another preset and back: 5 and 4 each as saved (the slot put back empty after). Whole writes with 5 playing (rows, split, mixer, a footswitch, a controller): each done, 5 and 1 as they were. Undo on the tablet in 5. Snapshot Edits on Discard, set for the test and put back: a block turned off in 5 stayed off after a read and a whole write in one session, and came back on when nothing was sent again (the control) 25/12, a build with the colour command run from RAM: the six colours read, one set on snapshot 5 while it played and on snapshot 1 from there, 12 refused, kept across the banks; on the tablet the menu of snapshot 5 showed its colour and green chosen there was what the unit then held. The rings, watched by the owner in Snapshot mode with six colours set from desk: each in its colour in both banks, and a change on the snapshot that plays, on another of the shown bank and in the bank not shown each seen on its ring (an editor's select does not move the bank the footswitches show: a hold does); desk `importcheck` on a unit, 26/12, in slot 125: another preset opened while 5 or 1 played left none of 4 to 6, an edit kept them, a save, a file with six and a restore carried them | sound | Covered |
| Snapshots 7 to 9 of an HXtra build with nine: in the bar with or without 4 to 6, chosen, named, copied and pasted among themselves, edited as they play, followed when changed on the unit, undone where they were changed; kept, brought or taken away with the preset as 4 to 6 are, in a file, a backup, a restore and a move. Their LED colours only from a build that gives nine; one with nine names and six colours has those of 1 to 6. A firmware with six drops them on a save, and that is said once | `SnapBanks.third`, `nine`, `has`; `Preset.thirdBank`, `withMoreBanks`; `Backup.same`, `lacks` | 0x65 (whether the preset has them at key 4, or at 5 where 4 is the colours); document key 0x66 | `ThirdBankTest` (8), `PresetSafetyTest` (13 on nine snapshots); `FakeUnit.nineSnapshots` | – | app 26/12 (tablet, through the bridge): the nine in the bar with their names, 8 chosen, its colour read and changed, a block switched off in it, undone in it; a whole backup with them; a restore of one position and an exchange of two positions, each byte for byte; a file with three opened while 8 played left none of 4 to 9, one with nine brought them. The firmware side on a unit, 26/12, that pull request's build with nine colours added, run from RAM: nine colours set, kept across the three banks, saved and loaded again, the flag at key 5 | sound | Covered |
| HXtra's More Blocks, how the rows run: in series the chain is one line (along the first row, back between the rows, along the second) with the output at the end of the second row and no split or mixer; with a tail the line goes on past the mixer the same way; Line 6's firmware and a build without More Blocks draw two rows as always. A free place of the second row where nothing flows is drawn only while a block is on its way | `Preset.rows`, `UiState.rows`, `Chain` (Editor.kt), `ChainStrip` | 0x16 (routing byte, field 21) | `PresetTest` (the mark), `HxViewModelTest` (three: series, tail, stock), `ChainPictures` (`eightPlaces`, `sixteenPlaces`, the shapes' pictures on tablet and phone) | chain | app 26/12: a preset in series and in parallel on a unit; a tail never | – | Covered |
| HXtra's More Blocks, the rows put in parallel, in series or with a tail from the output's panel (issue #16): one whole write, a step of its own for undo, the mixer to the end in series as the unit's Lower Knob does. With a tail only where the unit has it (the mixer after column 4 to 7). Offered where the build names the feature, or answers for its setting when it names none. The firmware takes no preset in parallel with one block a column over one in series with blocks on the second row, and builds without the rule for a write that carries the second row (HXtra's own, as of 26/12) take none over it or over two blocks in a column: the way back goes round by moving the lower blocks up and back (`Session.around`); where that fails too the preset stays and the user is told to turn the unit's Lower Knob | `HxViewModel.setRows`, `UiState.rowChoices`, `RowsDialog` (Editor.kt), `Preset.runningRows` | 0x15 (routing byte, field 21) | `RowsTest`, `PresetTest`; `FakeUnit.guardsRows`, `guardsColumns` (the older rule) | OUT | app 26/12 (tablet, through the bridge): to series, undone and redone, and back in parallel while snapshot 8 played, which stayed with its own block off; desk `rowscheck` on a unit, 26/12, in the edit buffer of the empty slot 125: with two blocks above, and with one below another, to series and back, and with the mixer after column 4 to the tail and back; the refused case refused and noticed, the preset kept; desk `waycheck`: from series back to parallel by the way round, a value of the lower block kept in each of six snapshots. The same on HXtra's own code of 25/12 (from RAM), where only a pair to series is refused. On HXtra's own code with nine snapshots, without that rule, one below another was refused too, and noticed | – | Covered |
| The snapshot that plays is brought into sight in the bar when it changes, here or on the unit; the bar is not moved otherwise | `Editor`, `Snapshots` | – | `MeanwhileTest` "the snapshot that plays is in sight on a phone…" | – | never | cosmetic | Logic only |

### Command Center

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| A slot's command set and cleared (6 Instant, FS1..FS5, EXP 1/2) | `setCommand`, `Session.setCommand` | 0x31 | `SessionTest` "a command is sent as its type and seven numbers…"; `HxViewModelTest` "a command set by the unit's own command…"; `PresetTest`, `HlxCommandsTest` | command center (114 before the merge) | smoke 22/12 (Instant 1 MIDI CC, FS1 Snapshot, node made); walk 23/12 | sound | Covered |
| Every kind: MIDI CC, CC Toggle, Bank/Prog, Note On, MMC, Hotkey, Preset, Snapshot, Looper; their values by name | `Commands.TYPES`, `CommandEditor` | 0x31 | `CommandNamesTest` (names and ranges, from the firmware's tables and HX Edit's) | command editor | only types 18, 15 and 3 (walk 23/12); none ever seen to fire; no value of the lists read back from a unit's screen | sound | Logic only |
| The drawing of the unit with each source touchable; its lines dim until one is touched; the list | `CommandCenter.kt`, `UnitDrawing.kt` | – | `CommandCenterBusyTest` (which jacks light) | command center, every size, thirteen commands at once | never | cosmetic | Logic only |
| Copy and paste a command or all of them, clear all; only the slots that differ are sent; what each snapshot keeps for a command is not carried | `copyCommand`, `pasteCommands`, `clearCommands` | 0x31 | `HxViewModelTest` "commands are copied, pasted where the slot takes them…" | `HxEditPictures` commands | never | edits | Logic only |

### Global Settings

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Read every setting the catalog names | `loadSettings`, `Session.global` | 0x18 | `SessionTest` "a setting the unit does not have reads as none…" | settings | app 21/12; desk 22/12 (172 answered) | cosmetic | Covered |
| Write a setting, in the type the unit holds; a refusal goes back on the screen | `setSetting`, `Session.setGlobal` | 0x19 | `HxViewModelTest` "a setting is written in the type given, and a refused one goes back…" | settings | app 21/12 and 22/12 (three settings; no other was ever written) | storage | Covered |
| The eight pages as drawn on 22/12 (cards, segmented choices, knobs), with a search on every size | `SettingsScreen`, `SettingsPages`, `SettingsControls` | 0x18, 0x19 | `SettingsTest` (6: the value a control builds); `SettingsSearchPhoneTest` (what a search finds); no test taps a control and looks at the write | settings, every size | never in this form | storage | Logic only |
| A customised firmware's own settings (hold functions, Volume Controls, meters, DSP display, More Blocks) | the same; `writesOwnSettings` from 0x36 | 0x19 (IDs 210–254) | `HxViewModelTest` "the VOLUME knob's choices…", "a customised unit tells…" | settings | app 21/12 (hold function), 22/12 (Volume: Nothing); the others never written | storage | Covered (three of them) |
| Global EQ: on, where it acts, three bands and two cuts, the curve | `SettingsPages` (EQ), `EqCurve` | 0x19 (190–203) | `EqCurveTest` (5) | global EQ | app 22/12 (the switch, read back, before its labels were turned round); never by ear | sound | Logic only |
| VOLUME: level, what the knob controls | `setVolume`, `setVolumeControls` | 0x18/0x19 (157, 156, 244) | `HxViewModelTest` "the VOLUME knob's choices go to the setting the firmware keeps them in" | top bar | app 21/12 (read), 22/12 ("Nothing" there and back); dragging the level: never | sound | Covered |
| Portuguese for every page, setting and value; a change of language with the app open | `labels.json`, `Labels` | – | `tools/translations_check.py` (fails on a missing one); `LabelsLanguageTest` | settings pt | app: the owner saw English (22/12), the cause since found and corrected; not seen since | cosmetic | Logic only |
| Tempo: BPM, Tempo Select | settings 15, 14 | 0x19 | as any setting | settings MIDI/Tempo | never | sound | Logic only |
| Tap tempo: the tempo in use shown, tapped, stepped and typed; the one tempo for all when Tempo Select is Global | `Tempo`, `setTempo` | 0x18/0x19 (14; 15 or 16) | `TapTempoTest` (6); `HxViewModelTest` (2) | `DialogPictures` tempo | app 23/12, stock from RAM: tapped, the unit marked the preset edited (setting 16); setting 15 read and shown, never written by a tap | sound | Covered |
| Tuner | – | – | – | – | – | – | **Left out** (owner's decision, 23/12): the unit has no command for it (HX Edit ships a tuner screen that is never used); a hold function can be the unit's own tuner |

### IRs and captures

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| List the IR slots in use | `Session.irs` | librarian 0x00, 0x01, 0x70, 0x0d | `SessionTest` | IR list | app 22/12; walk 23/12 | cosmetic | Covered |
| Import a `.wav` (any rate, 16/24/32 bit, float) | `Wav.ir`, `importPicked`, `Session.sendIr` | librarian 0xfe, 0xff, 0x09 | `WavTest` (6); `SessionTest` (3 on IRs); `HxViewModelTest` "a wav goes to the first free IR slot…" | – | app 22/12 (a 44.1 kHz file, slot 1, removed after) | storage | Covered |
| Import a `.nam` capture (converted for NAM A2 Lite) | `Nam`, the same | the same | `NamTest` (2, word for word against the reference) | – | app 22/12 (a synthetic capture) | storage | Covered |
| TONE3000: pair, favourites, download | `Tone3000.kt` | the same | `Tone3000Test` (the tokens; not the pairing by code nor the download) | – | app 22/12 (an IR and a capture, end to end), 24/12 (an IR) | storage | Untested |
| TONE3000: what comes back from its page (only the answer asked for, once), and of several searches the last one's result | `Tone3000.finish`, `toneCallback`, `toneSearch` | – | `Tone3000Test` | – | not since the checks changed (2026-12-25) | storage | Logic only |
| A file or a tone that comes back after Android ended the app: into the slot it was picked for when the same preset and block are there, else the user is told | `HxViewModel.there` | the same | `HxViewModelTest` (2: "a file that comes back…", "with another preset there…") | – | never | storage | Logic only |
| Rename, delete | `renameIr`, `deleteIr` | librarian 0x0a, 0x0f | `SessionTest` "an IR is renamed and deleted inside a transfer" | IR menu | app 22/12 (a 31-character name) | storage | Covered |
| Export an IR as a float `.wav` | `exportIr`, `Session.readIr`, `Wav.file` | librarian 0x0c, 0x0b | `HxViewModelTest` "an IR is exported as a wav…" | `HxEditPictures` ir-actions | app 24/12, through the bridge | cosmetic | Covered |
| Copy or move an IR to another slot (what was there is replaced, said first); the source is emptied only after the unit's sum of the copy agrees | `copyIr` | librarian 0x0c, 0x0b, 0x0f, 0x09 | `HxViewModelTest` (2: copied and moved; a copy that fails keeps the source) | `HxEditPictures` ir-place | app 24/12, through the bridge; the unit kept them after a power cycle | storage | Covered |
| Import several files at once, into the free slots | `importPicked(list)` | librarian 0x09 | `HxViewModelTest` "several files at once…" | – | never | storage | Logic only |
| TONE3000: a sign-in that ran out while the page is open does not lose the tone picked there | `Tone3000.authorized` | – | `Tone3000Test` "a sign-in that ran out does not take with it…" | – | never | cosmetic | Logic only |
| The list of a slot opened again by itself, for a file that came back: TONE3000's side knows whether the user is signed in | `Editor`, `toneOpen` | – | `MeanwhileTest` "a slot's list opened again for a file…" | – | never | cosmetic | Logic only |
| TONE3000: closing the list gives up the tone being fetched; nothing of it opens, is stored or is said afterwards. One already going to the unit is finished | `clearTone`, `toneAsked`, `toneModel` | – | `Tone3000Test` (2: "closing the list gives up…", "a list opens with no tone…") | – | never | storage | Logic only |

### Files

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Export a stored preset as the unit keeps it (`.hxp`) | `exportTo`, `Session.stored` | librarian 0x04 | `HxViewModelTest` "a preset goes out as the unit stores it and comes back…" | list menu | app 22/12 (121, the same MD5 as the backup's) | cosmetic | Covered |
| Open an `.hxp` into the edit buffer | `importPreset` | 0x15 | the same; "a file that is no preset is refused before anything is sent" | – | app 22/12 (opened in 123); walk 23/12 (15 writes of 9 stored presets, all kept; 4 dropped the first time and kept the second) | edits | Covered |
| Export as HX Edit's `.hlx`; snapshots 4 to 6 do not go, nor rows in series or with a tail, and that is said | `Hlx.write` | librarian 0x04 | `HlxTest` (16), `HlxCommandsTest` (6), `HlxRealFilesTest` (against real files, outside the repository); `PresetSafetyTest` "an export in HX Edit's format says…" (2) | – | app 24/12: preset 121 of a unit, imported by HX Edit 3.82 into 124, the same as 121 in everything a player set | cosmetic | Covered |
| Open an `.hlx`: the unit builds it block by block, in the first bank whatever plays, its rows in parallel whatever the preset before had | `build`, `Hlx.read`, `Hlx.plan`, `Hlx.dress`, `Hlx.asked`, `Hlx.finish` | 0x15, 0x28, 0x1e, 0x29, 0x25, 0x31, 0x58, 0x59 | the same; `HxViewModelTest` "a preset out as HX Edit's file comes back block for block"; `PresetSafetyTest` "a file of HX Edit is built in the first bank…" | – | app 22/12 with a file written for the test and the reader of before; a real file with the reader of now: never | sound | Logic only |
| Open HX Edit's whole backup (`.hxb`) and take one preset | `Hxb`, `pickRestore` | as `.hlx` | `HxbTest` (5) | – | the list: app 23/12; one preset alone: never | sound | Partly |
| Open a setlist or a bundle of HX Edit: one preset, or all of one setlist by the `.hxb` restore | `Hls.open`, `importPreset` | as the `.hxb` | `HlsTest` (5); `HxViewModelTest` "the setlist goes to a file…" | `HxEditPictures` setlist | app 24/12, one preset of the unit's own setlist into the edit buffer (a pan came with a pedal the unit gives it by itself: corrected the same day); a bundle holding one preset, restored whole into 124: app 24/12, saved; a full setlist of 126, the unit's own, on a run from RAM 26/12: every preset written, but 63 of them not as in the file (the last visited snapshot not marked, the mixer of the preset before where row 2 is empty, one block's state in one preset): corrected the same day and run again from RAM: 126 written, 126 as the file; no file written by HX Edit was at hand | storage | Logic only |
| Export the setlist as `.hls`, only when every preset reads back the same from it, or as `.hlb`; rows in series are written in parallel, and that is said; a failed one deletes the file only if it was empty before | `exportSetlist`, `Hls.write` | librarian 0x04 | the same; all 125 presets of the owner's backup read back the same (run once, not kept as a test); `PresetSafetyTest` "a setlist that cannot be written…" | `HxEditPictures` setlist-refused | app 24/12, the 125 presets of a unit; no HX Edit has opened one | cosmetic | Logic only |
| A file picker that comes back after Android ended the app: the export, the backup or the file to open goes on once the unit is connected again; when it cannot, that is said and the empty file the picker made is deleted (one that had something in it stays) | `askSave`, `onceThere`, `nothingFor` | the same | `MeanwhileTest` (4: "an export whose place comes back…", "a backup and a file to open…", "a file nobody can fill…", "an export asked in the demonstration…") | – | never | edits | Logic only |

### Backup

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| Make a backup: every stored preset and setting in a zip | `Backup.write` | librarian 0x04, 0x18 | `HxViewModelTest` "a backup holds every stored preset and setting, and reading it changes nothing…" | progress | app 22/12 (126 presets, 172 settings) | cosmetic | Covered |
| Open one; one preset into the edit buffer, with its own snapshots 4 to 6 or none; the position stays | `Backup.open`, `restorePreset` | 0x15 | `HxViewModelTest` "one preset of a backup comes into the edit buffer and is not saved"; `PresetSafetyTest` (3 on imports) | restore list | app 22/12 | edits | Covered |
| Restore all: only what differs, each preset by load and save with its own tempo, then the settings, never the VOLUME level; each preset is read back after its save, and one the unit did not keep is named, not counted; it goes on after a refusal and stops at a silence, saying what was not reached. A position to make way at is remembered, so the unit is not read again for each preset. Snapshots 4 to 6 are compared too, and the rows, the ends, Snapshot Bypass and what each snapshot keeps; a firmware without them is told of once | `restoreAll`, `Backup.restore`, `Session.restore`, `Backup.sameForAPlayer` | librarian 0x04; 0x18, 0x15, 0x16, 0x19 (16), 0x47; librarian 0x06; 0x19 | `SessionTest` (5 on restore); `HxViewModelTest` "a whole restore writes only what differs…", "a restore over a unit that is as its backup writes nothing", "a whole restore whose preset the unit drops…", "a restore whose unit goes silent stops there…", "a unit that answers saves and keeps no more of them…"; `PresetSafetyTest` (2 on restores), `SecondBankTest` (30) | restore dialog | the routine: desk 22/12, 98 slots put back after the incident, before the write guard; the app's button: 23/12 on stock from RAM: 1 preset and 125 the same; a changed Global Setting came back; run again it wrote nothing; 26/12 on a run from RAM of HXtra + HXpad 1.1: all 126 presets written and read back by another tool, 126 as the file. The same day on the storage of the unit itself: 126 changed and 126 put back, each time 126 as the file. Such a run keeps about 1.5 MB of writes and answers the rest without keeping them: now told | **storage** | Covered |
| Restore all of HX Edit's backup (`.hxb`): each preset that differs is built block by block, settled by what the file says of its snapshots and its mixer (`Hlx.settled`), checked, saved and read back; one the unit did not keep is named and the rest goes on, any other failure ends it; the loaded preset comes back; then its Global Settings that differ (37 of the unit's menu, by HX Edit's own table; read from a unit on 24/12, all 37 equal to its HX Edit backup; on 24/12 the restore wrote one of them, the tap tempo light, and wrote it back, from `.hxb` files made for the test with one preset and three settings, two of them already equal; the other 36 never written by it) | `restoreHxb`, `HxbRestore.run`, `build(bare)`, `Session.restore` | librarian 0x04; as opening an `.hlx`; then as Restore all | `HxbRestoreTest` (18, and one over a real setlist kept outside); `HxViewModelTest` (5: "HX Edit's whole backup…", "a preset of two rows…", "snapshots and the mixer come back…"), end to end on the fake unit | restore dialog | app 23/12 on stock from RAM, a real `.hxb`: 3 presets written, 122 the same, 80 s | **storage** | Covered |
| IRs in the backup, and back from it: only those that differ; IRs in other positions stay | `Backup`, `Session.readIr`, `irSum` | librarian 0x0c, 0x0b; 0x0f, 0x09, 0x0a | `HxViewModelTest` (2: taken and put back; one that is not given back is named) | – | app 23/12, stock from RAM: an IR backed up byte for byte, deleted, restored with the same sum | storage | Covered |
| A slot that was empty when the backup was made is emptied again | – | – | – | – | – | – | Not done: nothing known empties a slot safely |

### Firmware, update, the app itself

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| What a customised firmware says it has | `Session.buildInfo`, `BuildInfo`, About | 0x50 | `BuildInfoTest` (2); `SessionTest` "a stock firmware has no build info…", "a customised firmware tells…"; `HxViewModelTest` (2); `FirmwareTest` (each feature by its name) | about | v4 refuses it (desk 22/12; again 23/12, as stock does); a build that answers: by another tool only | cosmetic | Logic only |
| Measured DSP load, peaks, "takes its own settings" | `Session.extras`, `extras` | 0x36 | `SessionTest` (67); `HxViewModelTest` (asked once on a stock unit) | top bar | app 21/12; walk 23/12 | cosmetic | Covered |
| The unit's own DSP count | `refresh` | 0x17 (key 83) | `HxViewModelTest` | top bar | app 21/12; walk 23/12 | cosmetic | Covered |
| Level meters from the unit's USB audio | `Meter.record` | – | NONE | top bar | never seen lit | cosmetic | Untested |
| Try a firmware from RAM (never writes the unit's storage) | `RamImage`, `RamRun`, `RamTrial`, `desk ramrun` | DFU and the loader's own | `RamImageTest` (10), `RamRunTest` (15), `RamRunRealFilesTest` (byte for byte against the reference tool, files outside the repository) | `RamTrialPictures` | never | edits | Logic only |
| Long work (install, run from RAM, backup, restore, move, IR) goes on with the app's screen gone | `UnitWork`, `WorkService`, `GiveUp` | – | `WorkServiceTest` (2); `HxViewModelTest` "a backup asks Android to keep the app alive…", "no session is opened while a firmware goes in…" | – | never | storage | Logic only |
| Install a firmware (`.hxf`). The bootloader (image 1) cannot be sent. By Android's own USB port it works from a copy of the file that only the app has, checked and then written, and deleted at the end | `Installer`, `FirmwareCopy`, `InstallScreen`, `desk install` | DFU; the updater's 1, 3, 4 to read; 6, 7, 9, 10 to write | `InstallerTest` (38, on a simulated updater held to replies recorded from the real one's code in an emulator), `FirmwareCopyTest` (5) | `RamTrialPictures` install, `InstallCopyTest` (4) | `desk install probe` 23/12: the unit's updater answered all fifteen images, nothing written. writing: a whole install ran on a unit through the bridge, and from a computer, 23/12; by Android's own USB port: never | storage | Covered (Android's own USB: never) |
| The app's own update from GitHub releases | `Update.kt`, `Versions` | – | `VersionsTest` (5); `UpdateTest` (when it is offered, the download's progress); the install: NONE | update dialog | not recorded | cosmetic | Logic only |
| Error reports to the maker | `ErrorReports` | – | `ErrorReportsTest` (13: turned off, nothing is kept or sent, also with one on its way, and it stays so); `KnobsWithAMouseTest` (the switch in About) | – | never | cosmetic | Logic only |
| English and Brazilian Portuguese | `values`, `values-pt-rBR`, `labels.json` | – | `tools/translations_check.py` | pt pictures | app 21/12 | cosmetic | Covered |
| Phone standing and lying, tablet standing and lying; every dialog at one width | `Layout.kt`, every screen | – | `Pictures` (every screen at four sizes); `DialogPictures` (every window with a field, at a phone's sizes) | all | tablet lying: app 21/12; the others: a phone's size simulated on the tablet only | cosmetic | Pictures only (tablet lying: Covered) |

### AI assistant (MCP)

The computer's version only: the code is shared, and the Android app has nothing that turns it on. Tried on 27/12 with a real
HX Stomp and Claude Code on a Mac: it read a preset, built a clean tone in an empty one, and its save was refused by the person
at the screen. On 28/12 the tools for tones, storage and measuring ran on the same unit (HXtra 3.80) by a trial that calls them as
an assistant would, with the person's answers given by the trial; no assistant has yet built a whole tone with them on a unit.

| Capability | Code | Unit commands | Logic tests | Pictures | On a real unit | Risk | Status |
|---|---|---|---|---|---|---|---|
| The door: off until turned on, on 127.0.0.1 alone, a program let in on the app's screen with a code, a key of its own of which a digest is kept, the app proving itself before the key is sent; a web page's request (Origin, another host) refused; sizes, rate and connections limited | `Assistant`, `AssistantScreen`, `mcp/src/client.ts` | none | `AssistantTest` (7), `mcp/test/client.test.mjs` (a refusal is told once, a key given meanwhile is used) | none | 27/12, one program let in | edits | Covered |
| Reading: presets, the open preset (both paths, values as written and their ranges, split and mixer, snapshots, footswitches, pedals, DSP), the models and their knobs | `AssistantTools` | those of a reading | `AssistantTest` | none | 27/12 | cosmetic | Covered |
| Editing the open preset, each in the app's undo: blocks added, changed, moved, removed, on and off, values, the ends, split and mixer, snapshot chosen, undo, redo; only the preset named, not on an unknown firmware, not over long work | `AssistantTools`, the view model's own calls | the screens' own | `AssistantTest`, `AssistantEndToEndTest` (the packed server's code, started by node) | none | 27/12: blocks put and values set; the rest by the tests | edits | Partly |
| Another preset over unsaved edits only by the person's answer; nothing for firmware, Global Settings other than the holds, backups, deleting or moving presets or IRs, or the pairing code | `AssistantTools`, `Assistant.ask` | 0x47 after "Save" | `AssistantTest`, `AssistantEndToEndTest` | none | 27/12: a save asked for and refused | storage | Partly |
| The real gear of each model (`assets/gear.json`, from helixhelp.com's "Based on") and mono or stereo; limits in status; IR list; empty preset slots read, not guessed | `Gear`, `AssistantTools`, `AssistantStore` | 0x04, 0x0d, 0x0c (reads) | `AssistantToneTest` | none | 28/12: empty slots found and right | cosmetic | Covered |
| Routing, a snapshot's name, a value per snapshot (one never visited is made from what plays, then marked visited), one undo step each | `AssistantTools`, `setSnapshotValues` | 0x15, 0x59 | `AssistantToneTest` | none | 28/12: a value in a snapshot never visited, kept through a save; routing by the tests | edits | Partly |
| Save with the slot chosen on the screen (empty suggested); an occupied slot shown, asked a second time, read again before the write and copied first; names shortened and said; nothing written once the session ended or the preset was left, and the question taken back | `AssistantStore.save`, `Ask.Save`, `Ask.Replace` | 0x04 then 0x47 | `AssistantToneTest`, `AssistantEndToEndTest` | none | 28/12: into an empty slot; over a preset by a second yes, and a no that left it as it was | storage | Covered |
| TONE3000 search and tone read with the app's sign-in; a model downloaded, converted, then asked where; stored in an IR slot and the block pointed at it; started and polled, cancellable, never twice; the block of a preset gone to meanwhile is not touched | `AssistantTones`, `AssistantStore.importTone` | 0x09, 0x0b, 0x0f (IR transfers), 0x23 | `AssistantToneTest`, `AssistantEndToEndTest` (a TONE3000 of the test's own) | none | 28/12: a cabinet of TONE3000 itself, into a free slot, and its block pointed at it; a NAM capture by the tests | storage | Partly |
| What holding FS1 to FS5 does, read from the unit and changed: a function it offers, nothing, or left to each preset; the question tells before and after, who else is reached and that it is for all presets; read again before the write, read back after, the first of two put back when the second is refused | `AssistantSettings`, `Holds`, `Ask.Settings` | 0x18, 0x19 (210 to 214, 218 to 222) | `AssistantSettingsTest`, `AssistantSettingsAskTest` | none | through the tools, 28/12 on HXtra 1.3: FS2 from preset down to the tuner and back, read back each time, every global setting as before; not held by a foot | storage | Covered |
| Measuring, on a computer only: a recording's spectrum, dynamics, stereo, echo and tail; the open preset played a dry signal by USB and set beside it; up to 16 tries on a few tone knobs, one undo step for all, everything put back when stopped. Numbers, never "it matches" | `Measure`, `Profile`, `Comparison`, `Tune`, `JavaSoundReamp` | 0x15, 0x17 | `MeasureTest`, `MeasureSessionTest`, `ReampTest`, `MeasureScreenTest` | none | 28/12, on a Mac: closer by the numbers, one undo, Stop puts back; the knobs found are not always the ones recorded | edits | Partly |

### Totals

| Status | Capabilities |
|---|---|
| Covered | 92 |
| Logic only | 58 |
| Pictures only | 4 |
| Untested | 2 |
| Partly | 7 |
| Left out | 1 |
| Not offered | 1 |
| Not done | 1 |
| **All** | 166 |

The walk of 23/12 (`tools/unit-check.sh`, build v4): 75 of 77 steps by the cable, 33 of 33 through a bridge on the same
computer. The two that failed are the split's kind and the split's and the merge's positions, which More Blocks refused
(below). Before and after it the 126 stored presets compared the same with the backup, and the Global Settings were as they were.

### What a whole-preset write is needed for

HXtra's More Blocks refuses command 0x15 while the unit's preset has a block on the second row and either two blocks in one
column or its rows in series. It answers "accepted" and keeps the old preset. A build with the rule of 26/12/2026 takes a
preset that has the second row in use the same way, so there only a preset without it is refused, and the app goes round that
(see "A whole preset the unit accepts while it keeps the one it had"). An older build takes none; there clearing all blocks,
opening another preset, and taking out a block or going back to parallel, when what is left is a preset any build takes, go
round by moves where the first row has room. The rest does nothing on such a preset until a block is moved to a free column,
and the app says so:

- removing a block that leaves two in one column; the split's kind; the split's and the merge's positions; the input's source
- a block's on/off on a footswitch; a footswitch's name and colour
- a value on EXP 1/2, a footswitch or the snapshots; a MIDI CC's two ends
- undo and redo to a preset of that kind, Snapshot Bypass
- a snapshot's colour; what was assigned to a pasted block, and its on/off in each snapshot
- opening a preset of that kind over it (a whole restore selects another preset first, so it goes on)
- an HX Edit file whose own preset has two blocks in one column: the split and the assignments, written after its blocks are made

These use commands of their own and are not refused: a block's model, values, on/off and a move to a free cell; the values
of the split, the merge, the input and the output; a CC or a held footswitch on a block; Command Center; recalling, naming,
copying and pasting snapshots; saving, selecting and renaming presets. None of the owner's 126 presets has two blocks in one column.

## 2. Asked for, and not there; there, and not asked for

From the owner's list of requests against the code.

**Asked for and not implemented**

- The IRs, the Global EQ, the favourites and the user defaults of an HX Edit backup (`.hxb`), whose presets and other Global Settings do go back.
- A firmware install over Android's own USB port seen on a unit (through the bridge it ran).
- The IN and OUT bars seen moving; More Blocks switched on and a ninth block placed (see the totals for what the walk did).

**Implemented and not on the list**

- The `settleMs` and `rewrites` of `Session`, `desk check`, `desk rt`, `desk idle`, `tools/unit-check.sh`, the fake unit:
  this branch's, for testing.
- Nothing else was found in the code that the list does not ask for.

## 3. HX Edit, and what stands between it and "only HXpad"

What HX Edit 3.82 lets a user do with an HX Stomp, read from its menus and texts, against HXpad. **Yes**: HXpad does it.
**Differently**: it gets there another way. **No**: it does not.

| HX Edit | HXpad | Note |
|---|---|---|
| Edit the signal flow: add, clear, move, change model, bypass | Yes | |
| Cut / Copy / Paste a block, Paste Before / After | Differently | copy and paste on a free position or over a block, with the assignments; no "before/after" that shifts the others |
| Clear All Blocks | Yes | from the menu, asked first |
| Undo / Redo of each edit | Yes | 50 steps of the preset in use |
| Every parameter with its unit and its option names | Yes | since 23/12 |
| Tempo-synced values as note divisions | Yes | by the names in the firmware's list; not looked at on a unit |
| Amp+Cab, dual cab, Link Dual Cabs | Yes | Link Dual Cabs is a Global Setting |
| Split kinds, Mixer, moving the split and the merge | Yes | |
| Input and output blocks: source, gate, level, pan | Yes | |
| Favorites (a block with its settings, kept on the unit), their import and export | Differently | favourite *models* and the copied block, kept on the phone, tablet or computer; nothing of HX Edit's favourites on the unit is read or written |
| User Default / Factory Default of a model (kept on the unit) | Differently | the user's starting values, kept on the phone, tablet or computer and applied by the app; the unit's own user defaults are not read or written |
| Bypass Assign to a footswitch; footswitch label and colour | Yes | |
| MIDI Bypass (a block's on/off by CC) | Yes | through the hold choice; any CC number by the block's own window is not offered |
| Controller Assign (EXP, footswitch, snapshot, MIDI CC), min and max | Yes | |
| MIDI Learn | Differently | learned from a pedal connected to the phone, tablet or computer, or typed; not yet tried with a controller; see below |
| Clear Assignment / Clear All Assignments | Differently | one at a time ("Nothing") |
| Snapshots: select, rename, colour, copy, paste | Yes | |
| Snapshot Bypass (which blocks follow the snapshots) | Yes | a processing block's, in its "⋯" menu; not the split's or the merge's on the screen (files keep them) |
| Command Center, every kind and source | Yes | none seen to fire yet |
| Command Center Copy / Paste / Copy All / Clear All | Yes | a command's values in each snapshot are not carried |
| Global EQ window | Yes | not checked by ear |
| Global Settings (from the unit; HX Edit shows a few in Preferences) | Yes, and more | every page of the unit's own menu |
| Tempo: BPM, tap, Per Snapshot / Per Preset / Global | Yes | in the top bar on a tablet, in the menu everywhere; Tempo Select in Global Settings |
| Tuner | No | neither does HX Edit: its tuner screen is never used |
| Preset list: select, rename, copy, paste | Yes | |
| Preset list: drag to reorder, multi-select | Differently | one at a time: held, Move, and a tap on the new position (moved or exchanged) |
| Save, Save As to a position | Yes | |
| Import / Export a preset (`.hlx`) | Yes | HX Edit 3.82 imported an exported one (24/12); also the unit's own `.hxp` |
| Import / Export a setlist (`.hls`), a bundle (`.hlb`) | Differently | both are opened and exported, a bundle with the unit's one setlist; no file has crossed to or from a real HX Edit |
| Save To Library / Open From Disk | Differently | the system's file picker |
| IR list: import, rename, clear | Yes | `.wav` and `.nam`; also TONE3000 |
| IR list: export, copy and paste, drag to reorder, multi-import | Differently | export, multi-import, and copy or move to a slot by its number (no dragging) |
| Create Backup (`.hxb`: presets, IRs, favourites, defaults, Global Settings) | Differently | presets, IRs and Global Settings in a zip; no favourites or user defaults of the unit |
| Restore From Backup, with a choice of what | Differently | one preset, or everything that differs, from the app's zip or an `.hxb`; both whole restores ran from the app on stock 3.80.0 (23/12) |
| Extract Files From Backup | Differently | the zip is a zip; of an `.hxb`, one preset or all of them, straight into the unit |
| Firmware update | Yes | an `.hxf` from the app, by the cable or through the bridge; a whole install ran on a unit through the bridge, and from a computer (2026-12-23); by Android's own USB port, not yet |
| Runs on Line 6's own firmware | Yes | its own catalog since 23/12; checked by `desk` and from the app on stock 3.80.0 (23/12: connect, add a block, save, backup, both restores, an IR, a Global Setting) |
| Line 6 account, Marketplace, authorisation | No | not wanted |
| Hardware Compatibility, Helix Native, Variax, Powercab, DT pages | – | do not apply to an HX Stomp |
| Works with the unit's screen in step (changes on the unit show) | Yes | |
| Works over the network | – | HXpad only (bridge) |

**What matters for "only HXpad"**, most first:

1. HX Edit's favourites and user defaults that live on the unit are invisible to HXpad (and HXpad's to the unit).
2. No setlist file has crossed between HXpad and a real HX Edit; an IR is moved by its slot number, and presets do not follow it.
3. MIDI Learn listens on the device that runs HXpad, not on the unit. HX Edit's asks for it by writing Global Setting 1003; the unit's own 3.80.0 refuses any setting number
   from 382 up (its write parser at 0x28e17c98, check at 0x28e20274), and no other command for it is known, so nothing is sent. A unit asked to read setting 1003 (0x18, 2026-12-24) refused it with the same error (-3) as a
   setting it does not have. The unit's own screen has a Learn. The app's
   (`MidiLearn.kt`) reads the CC from a MIDI pedal connected to that device; `MidiLearnTest` checks the reading, and no
   real controller has been tried.
4. A firmware installed over Android's own USB port has not been tried on a unit; through the bridge it has.
5. On HXtra with More Blocks, a preset with two blocks in one column and one of them on the second row (always so above
   eight blocks), or with its rows in series, takes no whole preset on builds without the rule of 26/12/2026: see "What a
   whole-preset write is needed for". The app goes round some of it and says the rest.

## 4. A customised firmware's features (HXtra, the owner's build)

| Feature (build flag) | What HXpad shows or controls | Checked how | Status |
|---|---|---|---|
| NAM A2 Lite, 2 slots (`HX_NAM_SLOTS`) | a shelf of its own in the browser; `.nam` import and conversion; TONE3000 | `NamTest`; app 22/12 | Covered |
| Overload guard (`HX_OVERLOAD_GUARD`) | nothing of its own: a refused block is told as any refusal | – | Nothing to cover |
| DSP meter, load meter (`HX_DSP_METER`, `HX_LOAD_METER`) | "measured" beside the DSP count; settings page DSP Usage Display (227–229) | `SessionTest` (extras); app 21/12; the three settings never written | Covered (the settings: Pictures only) |
| Real costs (`HX_REAL_COSTS`) | each model's cost in the browser: the measured ones only when the build says it counts by them | `FirmwareTest`; no test compares a cost with an image's; a catalog from another build must be made again | Logic only |
| More Blocks (`HX_MORE_BLOCKS`) | setting 245; 16 positions offered | `HxViewModelTest`; never (More Blocks was off) | Logic only |
| FX Loop gate, Input Sidechain (`HX_FX_GATE`, `HX_GATE_SC`) | the knobs they add, only on a build that has them | `FirmwareTest`; sweep 22/12 on v4 (every block with them agrees); never set from the app | Covered (reading; setting one: Untested) |
| Real names (`HX_REAL_NAMES`) | a footswitch's default label is the model's name, as the unit writes it | `PresetTest`; seen in the comparison after the restore of 22/12 | Covered |
| Long press (`HX_LONG_PRESS`) | hold functions (210–214), FS6..FS10 (218–222), hold time (252); a hold chosen by its result | `HoldsTest`; app 21/12 and 22/12 for three settings; the new choice never | Logic only |
| Volume Off (`HX_VOLUME_OFF`) | "Nothing" among what VOLUME controls (244) | `HxViewModelTest`; app 22/12 | Covered |
| Edit Keep (`HX_EDIT_KEEP`) | nothing shown; its defect in v4 (a whole preset accepted, then dropped) is what `Session.write` guards against: it reads back and sends again | `SessionTest`, `HxViewModelTest`; walk 23/12 (15 writes of 9 stored presets, all kept; 4 dropped the first time and kept the second) walk 23/12 (two changes not made, both noticed) | Covered |
| I/O meters (`HX_IO_METER`) | the IN and OUT bars, fed by 0x36; settings 253, 254 | `SessionTest` (extras); app 21/12 (bars fed; not seen moving with a guitar) | Logic only |
| Editor extras (`HX_EDITOR_EXTRAS`) | 0x36 asked ten times a second; writes of the firmware's own settings | `SessionTest`, `HxViewModelTest`; app 21/12; walk 23/12 | Covered |
| Build info (v5) | About, error reports, `desk buildinfo` | `BuildInfoTest`, `SessionTest`; v4 refuses | Logic only |
| Bassist (module `bassist`, a proposal; preset ID 383) | the model under Pitch, its five knobs and the names of Voice; its On not shown nor written; a preset holding it is not written to a unit whose build does not list it; left out, and said, when a `.hlx` with it is opened there | `FirmwareTest`, `HxViewModelTest`, a picture; its catalog entry is what `tools/catalog.py` makes of a trial image; no app on a unit has seen it, and footswitch and snapshot on/off of this block are untried | Logic only |
| A model HX Edit does not know (the next effect) | the catalog made from the firmware names it, its knobs and the names of a list's values | `tools/catalog_test.py` (a name of several words, a list's names, only the values the knob takes); no test makes a catalog from an image | Logic only |

## 5. What the tests do not reach

Line coverage (`./gradlew :core:koverXmlReport :app:koverXmlReportDebug && tools/coverage.py`), before this branch (`48a2429`) and now, with
what `dev` brought since (its own tests and new code are in the second number):

| File | Lines | Before | After |
|---|---|---|---|
| **core, all** | 2504 | 88 % | 96 % |
| **app, all** | 4975 | 61 % | 79 % |
| `app/Backup.kt` | 91 | 0 % | 96 % |
| `app/BlockPrefs.kt` | 20 | 40 % | 75 % |
| `app/Bridges.kt` | 67 | 60 % | 63 % |
| `app/Catalog.kt` | 48 | 96 % | 100 % |
| `app/ErrorReports.kt` | 91 | 0 % | 47 % |
| `app/HxViewModel.kt` | 762 | 13 % | 74 % |
| `app/Meter.kt` | 53 | 4 % | 9 % |
| `core/Mp.kt` | 123 | 76 % | 77 % |
| `core/HxbRestore.kt` | 121 | – | 97 % |
| `core/Session.kt` | 236 | 1 % | 93 % |
| `core/Streams.kt` | 69 | 90 % | 94 % |
| `app/About.kt` | 37 | 0 % | 89 % |
| `app/MainActivity.kt` | 116 | 0 % | 17 % |
| `app/UpdateDialog.kt` | 57 | 0 % | 0 % |
| `app/Tone3000.kt` | 91 | 2 % | 4 % |
| `app/AndroidLink.kt` | 41 | 5 % | 5 % |
| `app/Update.kt` | 101 | 7 % | 7 % |
| `shared/RamTrial.kt` | 184 | 33 % | 33 % |
| `app/TopBar.kt` | 64 | 65 % | 100 % |
| `app/Editor.kt` | 758 | 67 % | 83 % |

The first rows are the files the new tests reach; the rest are the files still under 75 %. Every other file is at 83 % or more.

What is still dark, by risk:

- **storage** `Tone3000.kt` (4 %): as measured then; `Tone3000Test` runs the tokens, the answer of its page and the searches since. The
  pairing by code and the download, which end in an IR written to the unit, ran by hand on 22/12; no test runs them.
- **storage** The Global Settings screen: `SettingsTest` checks the value a control builds, the pictures draw every page, and
  `HxViewModelTest` checks the write; nothing taps a control and looks at what was written.
- **storage** `FootswitchPanel`: a hold's plan is tested (`HoldsTest`), and so is each write it uses; the panel applying a
  plan, with its confirmation, is only drawn.
- **storage** `AndroidLink.kt` (5 %): Android's USB transfers run on a device only. A fault there loses bytes on the cable,
  which the streams would show as a sequence gap, as on 21/12.
- **edits** `MainActivity.kt` (17 %): navigation, the file pickers, the links a QR code opens.
- **edits** `RamTrial.kt` (33 %): the screen and the USB of a firmware run from RAM; core's part is at 94 to 99 %.
- **sound** `Editor.kt` (83 %), `Panel.kt` (93 %), `Knob.kt` (88 %): drawn at every size, with a few gestures tried; what a
  drag on the chain or a turn of a knob sends is checked only below them, in the view model.
- **cosmetic** `Update.kt` (7 %), `UpdateDialog.kt` (0 %): the download and the install of a new version. The
  choice of how to install and the version file are tested in core.
- **cosmetic** `Meter.kt` (9 %): the level meters from USB audio; never seen working.
- **cosmetic** `ErrorReports.kt` (47 %): the text and the queue are tested; the crash handler, the picture of the window
  and the sending itself are not. A report's picture is of the app's own window, which shows the preset on the screen:
  the README says a report never carries a preset.
- `tools/catalog.py` and `tools/settings.py` make the two catalogs the app ships from a firmware image. The first has a test
  of two of its rules (`tools/catalog_test.py`), the second none: a model the firmware adds reaches the app only through them.
