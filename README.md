<p align="center"><b>English</b> &nbsp;|&nbsp; <a href="README.pt-BR.md"><b>Leia em português</b></a></p>

<p align="center"><img src="docs/readme/banner-en.png" alt="HXpad. Your HX Stomp, off the floor."></p>

<h1 align="center">HXpad</h1>

<p align="center">An HX Stomp editor for Android tablets and phones, and for Mac, Windows and Linux computers.<br>Free, no account, no ads, no tracking.</p>

<p align="center">
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Download-hxpad.apk-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Download hxpad.apk"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Android-9%2B-1FC16B?style=for-the-badge&logo=android&logoColor=white&labelColor=1B1530" alt="Android 9+"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/tag/desktop"><img src="https://img.shields.io/badge/Computer-Mac_%C2%B7_Windows_%C2%B7_Linux-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Computer version: Mac, Windows, Linux"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/Licence-GPL--3.0-2F7BF5?style=for-the-badge&labelColor=1B1530" alt="Licence GPL-3.0-or-later"></a>
<a href="https://buymeacoffee.com/julianoaffonso"><img src="https://img.shields.io/badge/Buy_me_a-coffee-FFB829?style=for-the-badge&logo=buymeacoffee&logoColor=white&labelColor=1B1530" alt="Buy me a coffee"></a>
</p>

<table>
<tr><td width="50%"><img src="docs/help/img/tablet_two_paths.jpg" alt="A preset with two paths"><br><b>The whole chain at once</b></td>
<td width="50%"><img src="docs/help/img/tablet_commands.jpg" alt="Command Center"><br><b>What every switch does</b></td></tr>
<tr><td width="50%"><img src="docs/help/img/tablet_settings_eq.jpg" alt="The Global EQ"><br><b>An EQ for every room</b></td>
<td width="50%"><img src="docs/help/img/tablet_presets.jpg" alt="The preset list"><br><b>Presets in order</b></td></tr>
</table>

> [!WARNING]
> HXpad is an independent project, not affiliated with, endorsed by or supported by Line 6 or Yamaha Guitar Group. Line 6, Helix,
> HX Stomp and HX Edit are trademarks of Yamaha Guitar Group, Inc. The TONE3000 name and logo belong to TONE3000 and are not covered by this repository's licence.
>
> Installing firmware always carries a risk. It has been tested on a real HX Stomp, but something can still go wrong and the unit
> may stop working. Make a backup first, and don't turn anything off during the install. **You use HXpad at your own risk, and you
> are responsible for any damage to the unit or loss of data.**
>
> HXpad never writes the bootloader, which should let you install again by holding PAGE > at power-on, but there is no guarantee.

## Routing: two paths on one screen

Tap IN, or ⋮ → Routing. A drawing shows the path of the sound, and you choose how many lines there are, what comes in and where
each one goes out. There is no need to set the split, the mixer and the pans one by one.

- **Two instruments at once**, each with its own chain: a guitar on top, and a bass, a second guitar or a voice (through a mic
  preamp) below. One goes in each side of the input, or the second one gets a Return of its own.
- **One guitar into two amps**, one on each output: tap **A left, B right**.
- **One line out by the Send**, for example to a second amp: tap **B by the Send**.

Good to know: both lines share the unit's DSP. The lower line has no input block of its own, so its Return is a block in the
chain. Tried on a real HX Stomp with HXtra: which side each line comes out of was measured with sound sent and heard over USB,
not with cables. On Line 6's own firmware the screen has only run in tests. A preset routed some other way is shown as custom,
with the reason, and left as it is.

## Installing

Download `hxpad.apk` from the [latest release](https://github.com/julianoAffonso/hxpad/releases/latest) on an Android 9+ phone or
tablet with a USB host port, install it, and plug the HX Stomp in with a data cable. From then on the app offers each new
version itself, with what it brings (About → Check for updates).

To use it over your Wi-Fi instead, with the HX Stomp on a computer's USB port, open [HXpad Bridge](https://github.com/julianoAffonso/hxpad/releases/tag/bridge)
on that computer, then
tap **Connect over the network** and **Scan QR code** in the app. On macOS and Linux it also installs with one command:
`curl -fsSL https://hxpad.app.br/bridge.sh | sh`. The connection was tried with a unit on a Mac with Apple silicon; the other
systems are still to be tried. [Step by step](https://hxpad.app.br/help/#bridge).

## On a computer

The same screens run on a Mac, on Windows and on Linux. Java is not needed. Download your file from the
[computer version's page](https://github.com/julianoAffonso/hxpad/releases/tag/desktop).

Where each one was tried:

| Where | File | With a real HX Stomp |
|---|---|---|
| Android 9+ tablet or phone | `hxpad.apk` | Tried. Firmware install only through the Bridge |
| Mac, Apple silicon | `hxpad-desktop-mac-arm64.zip` | Tried |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` | **Not tried** |
| Windows 64-bit | `hxpad-desktop-windows-x64.zip` | **Never tried** |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` | **Never tried** |
| Raspberry Pi OS 64-bit | `hxpad-desktop-linux-arm64.deb` | **Never tried** |
| Other Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` | **Never tried** |

None of the programs is signed, so your computer may ask before it opens them.

- **Mac:** unzip, move **HXpad** to Applications and open it. macOS blocks it the first time: close the warning, then System
  Settings → Privacy & Security → **Open Anyway**.
- **Windows:** unzip and open `HXpad\HXpad.exe`. Without Line 6's driver the program offers **Prepare Windows**, which uses the
  WinUSB driver Windows already has. Neither has been tried on a PC with a unit.
- **Debian, Ubuntu, Raspberry Pi OS:** `sudo apt install ./hxpad-desktop-linux-x64.deb` (or the `arm64` file).
- **Other Linux:** install libusb 1.0, unpack the `.tar.gz`, run `sh install.sh` in that folder, then the command it shows.

HXpad tells you when a new version is out. It updates itself, except the `.deb` copy, which you install again.
[Step by step](https://hxpad.app.br/help/#computer).

Plug the HX Stomp into the computer with a data cable. Only one program can have the unit at a time: quit HX Edit, Line 6 Updater
and HXpad Bridge first.

- **Remote control** (⋮ menu): a phone or tablet edits the unit on this computer's cable. On the same computer it replaces running
  HXpad Bridge, with the same pairing code. HXpad Bridge stays available as its own program. HXpad has to stay open.
- **Connect over the network**: edit an HX Stomp that is on another computer. The address is picked or typed, and so is the code.
- With remote control on, closing the window leaves HXpad in the menu bar or by the clock. **Take back the HX Stomp** ends the
  other device's turn.
- MIDI Learn listens to a pedal connected to the computer, and the window comes back where it was.

Tried on a Mac with Apple silicon and a real HX Stomp: the cable, editing and saving, routing, remote control with an Android
tablet, connecting through the Bridge program, and one firmware install. **Not tried**: MIDI Learn with a real pedal, TONE3000
with an account, trying a firmware without installing it, and remote control from one computer to another.

<table>
<tr><td width="50%"><img src="docs/help/img/pc_editor.jpg" alt="HXpad on a computer"><br><b>HXpad on a computer</b></td>
<td width="50%"><img src="docs/help/img/pc_remote.jpg" alt="The remote control window, with a made-up code and address"><br><b>The remote control window, with a made-up code and address</b></td></tr>
</table>

## What it does

Line 6 gives HX Stomp owners two computer programs: HX Edit for the presets and Line 6 Updater for the firmware. HXpad brings the
work of both to Android, and to Mac, Windows and Linux computers. There is no public manual for how the unit talks to a computer, so each command was worked out one by one,
and the app was tried on a real HX Stomp. The [comparison with HX Edit](docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad)
shows, item by item, what it covers and what is still missing, such as the
favourites HX Edit keeps on the unit.

- [Routing](#routing-two-paths-on-one-screen): one or two lines, where each comes in and goes out, on one screen.
- Presets: the unit's list, select, save to any slot, copy and paste to another position, rename, export and open files (the
  unit's own `.hxp` and HX Edit's `.hlx`).
- The signal chain on both rows, drawn as the signal's way: add a block, change its model, drag it, remove it, switch it on and
  off; split and mixer with their types and positions; amp with cab and dual cab.
- Every knob of a block, live, including the ones a customised firmware (HXtra) adds and HX Edit does not show. For a build the
  app does not know, a guided screen reads the names and ranges of models, knobs and settings from your own firmware file.
- Footswitches and controllers by preset: a block's on/off or a knob on FS1 to FS5, EXP 1 and 2, MIDI CC or snapshots; the
  CC's number can be learned from a pedal connected to the phone, tablet or computer; a footswitch's own name and colour; the Command Center.
- Snapshots: recall, rename, copy, paste, colour. With HXtra's More Snapshots, all six (or nine, on a build that has them): followed when
  changed on the unit, and edited, saved and undone as the first three are (their LED colour on a firmware that reports it).
- IRs and NAM captures: import a `.wav` or a `.nam` from the phone, tablet or computer or from TONE3000 (with your own account there), rename,
  remove.
- Global Settings, page by page as the unit's own menu has them, and the Global EQ.
- A backup of every preset and setting in one zip, and its way back: one preset or everything.
- Installing a firmware file (`.hxf`), over the cable or through the bridge. Read the warning above first.
- Undo and redo one change at a time, clear all blocks, and leave a block out of the snapshots' on and off.
- HX Edit's setlists and bundles: open one, take a preset or restore them all, and export the setlist. User IRs go out as `.wav`
  and can be copied or moved to another slot. Restoring reads each preset back and names any the unit did not keep. Exchanging
  files with HX Edit itself has not been tried yet.
- The preset's DSP as the unit counts it and, on a firmware that tells, as it measures it.
- Try it without a unit: the app opens on a made-up HX Stomp, so anyone can look around with nothing at risk.

## Which firmware

The app asks the unit what it runs as it connects, and offers what that firmware has.

- **Line 6's own 3.80.0 on an HX Stomp**: the unit was given Line 6's image, run from RAM (started over USB without installing
  it), and driven from a computer with the app's own protocol code: all 126 presets were loaded and every block in them had the
  models and knobs of the app's catalog, and the editing a player does (blocks, values, footswitches, controllers, split and
  merge, snapshots, commands) went into the edit buffer and was read back. The Android app was then used on that firmware, also
  run from RAM, from a tablet and through the [bridge](docs/BRIDGE.md): it added a block, saved and reloaded a preset, imported an
  IR, changed a global setting, made a backup, and restored everything from its own backup and from one made by HX Edit. Nothing of
  a customised firmware is offered: no NAM, no More Blocks, no added blocks, knobs or settings.
- **HXtra** (a customised firmware made from 3.80.0): installed on the unit the app is made with, where the app
  changed all 126 presets and put them back from its own backup. A preset saved there
  with HXtra's added knobs loads empty on Line 6's firmware; opened from a file or a backup, the app leaves those knobs out so
  that it loads.
  If your HXtra build has the Bassist block (a bass voice an octave below the guitar, still a proposal for HXtra), the app
  offers it, and does not write a preset that holds it to a unit whose firmware does not have it. The app has put
  a preset that holds it back on a real unit, with every value as it was.
- **Not tried**: a unit with Line 6's firmware installed instead of run from RAM, any other version, and any other device (HX Stomp XL, HX Effects, Helix). On a version or a device it does not know the app says so, shows and
  selects presets, and does not write what it would have to guess.

Installing a firmware from the app has been done on a real unit, through the bridge. It has also been done once from a Mac over the cable. With the
cable straight into the tablet or phone it has not been tried yet.

## Privacy

The app talks to the unit on the USB port, or, when you set one up, through a [bridge](docs/BRIDGE.md) on your own network
(encrypted, and only for a device you paired). Remote control in the computer version is that same bridge, inside HXpad. It reaches the internet for three things: a tone from TONE3000 when you ask for one;
the check on GitHub for a new version of the app, the computer program or the bridge; and, when the app itself fails, a short error report to its maker (the error, the screen's
name, a small picture of the app's own screen at that moment, the time, the device model, the Android and app versions and the kind of
firmware on the unit). The picture may show a preset's
name and values; no preset, IR or setting is sent as a file. A report goes
through errors.hxpad.app.br (Cloudflare) to the maker's queue on ntfy.sh. The computer version sends
the same report, with the computer's system in place of the model and your user name, the computer's name and folder paths
taken out of the text. A build made from this source sends no report at all.

## Problems and ideas

[Open an issue](https://github.com/julianoAffonso/hxpad/issues/new/choose), in English or Portuguese. A security problem goes
through [SECURITY.md](SECURITY.md) instead.

## Layout

- `core/`: the unit's protocol and the preset format in plain Kotlin, no Android. The transport is an interface (`Link`), so
  Android's USB host, a computer's libusb or a wireless bridge serve alike.
- `app/`: the Android app (Jetpack Compose, minSdk 28).
- `shared/`: the screens and the session, one code for the Android app (`app/`) and for the computer's version (`desktop/`).
- `desktop/`: the computer version (Compose Multiplatform): its window, USB cable, updates and remote control.
- `bridge/`: the HXpad Bridge program, and the code behind remote control.
- `desk/`: a command line that runs `core` against a unit plugged into a computer: `./gradlew :desk:run --args="status"`.
  Its `bridge` command serves that unit to the app over the network: [docs/BRIDGE.md](docs/BRIDGE.md).
- `tools/catalog.py` and `tools/settings.py`: make the model catalog and the Global Settings catalog the app ships
  (`app/src/main/assets`) from a firmware image.

## Building and contributing

`./gradlew :core:test :app:assembleDebug`; the computer version runs with `./gradlew :desktop:run`. The version comes from git (commit count). A release build is signed only when
`~/.android/hxpad-release.properties` exists; the key stays out of the repository. Pull requests, release notes and the
checks they go through: [CONTRIBUTING.md](CONTRIBUTING.md). Translating the app: [docs/TRANSLATING.md](docs/TRANSLATING.md).
Everyone here follows the [Code of Conduct](CODE_OF_CONDUCT.md).

## Licence

[GPL-3.0-or-later](LICENSE): free to use, study, change and share; what is shared, changed or not, stays under the same
licence, with its source. HXpad builds on [HXtra](https://github.com/wisemandenny/hxtra), which is under it too: see [NOTICE](NOTICE).

## Also for the stage

[Stagebook](https://stagebook.app.br/), from the same maker: lyrics, chords, PDF scores, setlists and backing tracks on an Android
tablet or phone, with page turns by pedal. Free, with no account.

## Support

HXpad is free. If it helps your rehearsals and gigs: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).
