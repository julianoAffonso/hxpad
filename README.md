<p align="center"><b>English</b> &nbsp;|&nbsp; <a href="README.pt-BR.md"><b>Leia em português</b></a></p>

<p align="center"><img src="docs/readme/banner-en.png" alt="HXpad. Your HX Stomp, off the floor."></p>

<h1 align="center">HXpad</h1>

<p align="center"><b>Play a chord. Turn a knob on the screen. Hear it right away.</b><br>Your whole Line 6 HX Stomp on an Android tablet or phone, or on a Mac, Windows or Linux computer.<br>Free, no account, no ads, no tracking.</p>

<p align="center">
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Download-hxpad.apk-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Download hxpad.apk"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/latest"><img src="https://img.shields.io/badge/Android-9%2B-1FC16B?style=for-the-badge&logo=android&logoColor=white&labelColor=1B1530" alt="Android 9+"></a>
<a href="https://github.com/julianoAffonso/hxpad/releases/tag/desktop"><img src="https://img.shields.io/badge/Computer-Mac_%C2%B7_Windows_%C2%B7_Linux-D0BCFF?style=for-the-badge&labelColor=1B1530" alt="Computer version: Mac, Windows, Linux"></a>
<a href="LICENSE"><img src="https://img.shields.io/badge/Licence-GPL--3.0-2F7BF5?style=for-the-badge&labelColor=1B1530" alt="Licence GPL-3.0-or-later"></a>
<a href="https://buymeacoffee.com/julianoaffonso"><img src="https://img.shields.io/badge/Buy_me_a-coffee-FFB829?style=for-the-badge&logo=buymeacoffee&logoColor=white&labelColor=1B1530" alt="Buy me a coffee"></a>
</p>

<p align="center"><a href="https://hxpad.app.br/#video"><img src="docs/video/hxpad-en.jpg" width="760" alt="Watch HXpad in 46 seconds"></a><br><a href="https://hxpad.app.br/#video"><b>▶ Watch the film: 46 seconds, with music</b></a></p>

<table>
<tr><td width="50%"><img src="docs/help/img/tablet_two_paths.jpg" alt="A preset with two paths"><br><b>The whole chain at once</b></td>
<td width="50%"><img src="docs/help/img/tablet_commands.jpg" alt="Footswitches and pedals of the open preset"><br><b>What every switch does</b></td></tr>
<tr><td width="50%"><img src="docs/help/img/tablet_settings_eq.jpg" alt="The Global EQ"><br><b>An EQ for every room</b></td>
<td width="50%"><img src="docs/help/img/tablet_presets.jpg" alt="The preset list"><br><b>Presets in order</b></td></tr>
</table>

> [!WARNING]
> HXpad is an independent project, not affiliated with, endorsed by or supported by Line 6 or Yamaha Guitar Group. Line 6, Helix,
> HX Stomp and HX Edit are trademarks of Yamaha Guitar Group, Inc. The TONE3000 name and logo belong to TONE3000 and are not covered by this repository's licence.
>
> Installing firmware always carries a risk. It has been tested for real, but something can still go wrong and your HX Stomp
> may stop working. Make a backup first, and don't turn anything off during the install. **You use HXpad at your own risk, and you
> are responsible for any damage to it or loss of data.**
>
> HXpad never writes the bootloader, which should let you install again by holding PAGE > at power-on, but there is no guarantee.

## What you can do

No more crouching to change your sound. HXpad puts the whole HX Stomp in front of you, big and within reach. It does the work
of both Line 6 programs, HX Edit (presets) and Line 6 Updater (firmware), with the same screens everywhere.

- **Build a sound while you play.** Add, move and remove blocks, change models and turn every knob, live. Split and mixer, amp
  with cab and dual cab, undo and redo one change at a time.
- **Run two lines.** Two instruments, one guitar into two amps, or a line out by the Send: see [Routing](#routing-two-lines-made-easier).
- **Decide what your feet do.** Put blocks and knobs on FS1 to FS5, EXP 1 and 2, MIDI CC or snapshots, name and colour a
  footswitch, and set up the Command Center. One screen shows everything the open preset does.
- **Put your set in the right order.** Select, save, copy, move and rename. Snapshots can be renamed, copied and coloured.
- **Bring your own sounds.** Import IRs (`.wav`) from your files or from TONE3000, with your own account there. With the
  customised firmware HXtra, also NAM A2 Lite captures (`.nam`).
- **Set up the whole HX Stomp.** Every page of Global Settings, and the Global EQ.
- **Keep a backup.** Every preset, IR and setting in one zip, and back again: one preset or everything.
- **Match the volumes** of the presets you choose, each played through the HX Stomp over USB and only its final volume changed,
  with a copy kept first. New: not yet tried with a pedal on Android.
- **Use HX Edit's files.** Open its presets, backups, setlists and bundles, and export presets and the setlist.
- **Install firmware** from a `.hxf` file. Read the warning above first.
- **Look around without an HX Stomp.** The app opens on a made-up one, with nothing at risk.

It does not read or write the favourites and user defaults that HX Edit keeps on the HX Stomp, and it has no tuner. The
[comparison with HX Edit](docs/COVERAGE.md#3-hx-edit-and-what-stands-between-it-and-only-hxpad) goes item by item. There is no
public manual for how the HX Stomp talks to a computer, so each command was worked out one by one.

## Where it runs

| Where | File | With a real HX Stomp |
|---|---|---|
| Android 9+ tablet or phone | `hxpad.apk` | Tried. A firmware was installed over the network only; with the cable, one was only run from memory, on a tablet |
| Mac, Apple silicon | `hxpad-desktop-mac-arm64.zip` | Tried |
| Mac, Intel | `hxpad-desktop-mac-x64.zip` | **Not tried** |
| Windows 64-bit | `hxpad-desktop-windows-x64.zip` | **Never tried** |
| Debian, Ubuntu (PC) | `hxpad-desktop-linux-x64.deb` | **Never tried** |
| Debian, Ubuntu (64-bit ARM) | `hxpad-desktop-linux-arm64.deb` | **Never tried** |
| Other Linux | `hxpad-desktop-linux-x64.tar.gz`, `hxpad-desktop-linux-arm64.tar.gz` | **Never tried** |

There is no iPhone or iPad version. The [download page](https://hxpad.app.br/download/) picks the file for your system.

## Installing on Android

Download `hxpad.apk` from the [latest release](https://github.com/julianoAffonso/hxpad/releases/latest) on an Android 9+ phone or
tablet with a USB host port, install it, and plug the HX Stomp in with a data cable. From then on the app offers each new
version itself, with what it brings (About → Check for updates).

The first time, the app asks for the microphone. The HX Stomp is also a USB sound card, and Android only offers **Always** to
an app that may record. With **Always**, HXpad opens with the HX Stomp without asking about USB each time. Nothing is recorded.

## On a computer

Java is not needed. Download your file from the [computer version's page](https://github.com/julianoAffonso/hxpad/releases/tag/desktop).
None of the programs is signed, so your computer may ask before it opens them.

- **Mac:** unzip, move **HXpad** to Applications and open it. macOS blocks it the first time: close the warning, then System
  Settings → Privacy & Security → **Open Anyway**.
- **Windows:** unzip and open `HXpad\HXpad.exe`. Without Line 6's driver the program offers **Prepare Windows**, which uses the
  WinUSB driver Windows already has. Neither has been tried on a PC with an HX Stomp.
- **Debian, Ubuntu:** `sudo apt install ./hxpad-desktop-linux-x64.deb` (or the `arm64` file).
- **Other Linux:** install libusb 1.0, unpack the `.tar.gz`, run `sh install.sh` in that folder, then the command it shows.

HXpad tells you when a new version is out. It updates itself, except the `.deb` copy, which you install again.
[Step by step](https://hxpad.app.br/help/#computer).

Plug the HX Stomp into the computer with a data cable. Only one program can use it at a time: quit HX Edit and Line 6
Updater first. MIDI Learn listens to a pedal connected to the computer, and the window comes back where you left it.

<table>
<tr><td width="50%"><img src="docs/help/img/pc_editor.jpg" alt="HXpad on a computer"><br><b>HXpad on a computer</b></td>
<td width="50%"><img src="docs/help/img/pc_remote.jpg" alt="The remote control window, with a made-up code and address"><br><b>The remote control window, with a made-up code and address</b></td></tr>
</table>

## Remote control

Leave the HX Stomp on a computer's cable and edit it from a tablet, a phone or another computer on your own network.

1. In HXpad on the computer with the HX Stomp: ⋮ → **Remote control**. It turns on only when that USB port has one, and
   waits if the cable comes out.
2. On the other device: **Connect over the network**, then scan the QR code, or pick the address and type the code.

HXpad has to stay open. Closing the window leaves it in the menu bar or by the clock, and **Take back the HX Stomp** ends the
other device's turn. [Step by step](https://hxpad.app.br/help/#computer-remote).

An Android tablet or phone can hold the cable instead of the computer: tried on an Android 13 tablet, not yet on a phone
([how](https://hxpad.app.br/help/#phone-remote)). On a Linux with no screen, `hxpad --remote-control` runs it in the terminal
(not tried with an HX Stomp yet).

Remote control replaces the separate program for computers called HXpad Bridge, which has ended. If you use it, see [how to move](docs/BRIDGE.md).

You do not need HXpad Bridge to use HXpad with the cable or between your own devices: that name is now only for those who
build the ESP32 board project ([see how](https://hxpad.app.br/esp32/)).

## AI assistant

On a computer, Claude or another program that speaks MCP can use HXpad for you while you listen: "put a plate
reverb after the amp", "less drive on snapshot 2". It is off until you turn it on (⋮ → **AI assistant**), what it changes in
the open preset is in Undo (almost all of it), and anything stored in the HX Stomp is asked about first, in the conversation, with a copy kept of what is lost. It can also read a
recording you name as the reference of a tone. It cannot hear, so you judge the tone. It does not install firmware or restore a backup.

**Install in Claude**, in the same window, sets up the Claude app. Other programs use the npm package [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp): [setup](mcp/README.md).
On a phone or tablet, Claude reaches HXpad through a relay, with no computer ([how](https://hxpad.app.br/help/#phone-claude)):

### Claude on a phone or tablet: limitations

- Works only with Claude.
- Needs internet and HXpad open; the screen may be off.
- Free, with a daily quota that everybody shares, renewed at 00:00 UTC. Many requests at once wait in a queue.
- If Claude makes too many requests in a row, HXpad pauses it and asks you.
- From there it cannot read files, measure sound or record.
- On a computer none of this applies; measuring and recording work on a Mac and Linux.

Apart from this, your Claude plan has limits of its own.

## Routing: two lines, made easier

The HX Stomp already runs two lines at once. Routing only makes them easier to set up: tap IN, or ⋮ → Routing, pick what comes in
and where each line goes out, and the app sets the split, the mixer and the pans. A drawing shows the path of the sound.

<img src="docs/help/img/tablet_routing_two.jpg" width="760" alt="The Routing screen: a guitar on line A and a bass on line B, one in each output">

- **Two instruments at once**, each with its own chain, one in each side of the input or the second on a Return.
- **One guitar into two amps**, one on each output: tap **A left, B right**.
- **One line out by the Send**, for example to a second amp: tap **B by the Send**.

Both lines share the HX Stomp's DSP. A preset routed some other way is shown as custom, with the reason, and left as it is.

## Which firmware

The app asks the HX Stomp what it runs and offers only what that firmware has.

- **Line 6's own 3.80.0** works. Editing, backup, restore, an IR import and a Global Setting were tried on a real HX Stomp with
  that firmware run from its memory, not installed. Nothing that needs a customised firmware is offered there.
- **[HXtra](https://github.com/wisemandenny/hxtra)**, Denny Wiseman's customised firmware, adds NAM captures, more blocks, extra
  snapshots, hold functions and more. HXpad shows what the build says it has, and for a build it does not know it can read the
  names from your own firmware file. [HXtra + HXpad](https://github.com/julianoAffonso/hxtra)
  is this project's own version of it, with a Bassist block and a few other things.
- A preset saved on HXtra with its extra knobs loads empty on Line 6's firmware. Opening it from a file or a backup, HXpad
  leaves those knobs out so that it loads.
- On a firmware version or a model it does not know, the app says so, shows and selects presets, and does not write what it
  would have to guess. Only the HX Stomp on 3.80.0 is supported: HX Stomp XL, HX Effects and Helix were not tried.

## Tried and not tried

Tried with a real HX Stomp:

- On Android: editing and saving, routing, backup and restore, restoring HX Edit's backup, IR import, and installing a
  firmware from the tablet, over the network.
- On Line 6's own 3.80.0, run from memory: editing and saving, routing, backup and restore, IR import and a Global Setting.
- An Android tablet holding the HX Stomp's cable for remote control.
- A preset exported by HXpad, imported by HX Edit 3.82, and a setlist exported by HX Edit 3.82, opened by HXpad.
- With the cable in an Android tablet: a firmware installed, and one run from the HX Stomp's memory without installing.
- On a Mac with Apple silicon: the cable, editing and saving, routing, one firmware install, an IR from TONE3000 put into the
  HX Stomp, remote control with an Android tablet, and connecting over the network.
- The AI assistant: reading a preset, building a tone, measuring it, and the volume and the settings changed and put back. It also saved, copied, renamed, swapped and deleted
  presets in empty positions, took one from a file and wrote one to a file.
- Claude on a phone, through the relay, with the HX Stomp on a tablet whose screen was off: reading, copying, renaming, erasing,
  changing a knob and both ends of a footswitch, and saving.
- A Command Center command sent when a preset loads, received over USB MIDI.

Still to be tried with an HX Stomp:

- Windows, Linux and Intel Macs.
- HX Stomp XL, HX Effects and Helix.
- A phone holding the cable.
- MIDI Learn with a real pedal, and a Command Center command fired by a footswitch.
- The IN and OUT bars with a guitar.
- HX Edit opening a setlist written by HXpad.
- With unsaved edits on the HX Stomp: snapshots 4 to 9, a whole restore and a firmware install.

[docs/COVERAGE.md](docs/COVERAGE.md) lists each capability and how it is known to work.

## Privacy

The app talks to the HX Stomp on the USB port, or, when you turn on Remote control in HXpad on a computer or on another phone, through that one on your own network
(encrypted, and only for a device you paired: [who can do what](docs/BRIDGE.md#who-can-do-what)). It reaches the internet for three things: a tone from TONE3000 when you ask for one;
the check on GitHub for a new version of the app, the computer program or, for those who still use it, the old HXpad Bridge program; and, when the app itself fails, a short error report to its maker (the error, the screen's
name, a small picture of the app's own screen at that moment, the time, the device model, the Android and app versions and the kind of
firmware on the HX Stomp). The picture may show a preset's
name and values; no preset, IR or setting is sent as a file. A report goes
through errors.hxpad.app.br (Cloudflare) to the maker's queue on ntfy.sh. The computer version sends
the same report, with the computer's system in place of the model and your user name, the computer's name and folder paths
taken out of the text. You can turn the reports off in About, under Privacy. A build made from this source sends no report at all.

### Checking where a file came from

To check that a file you downloaded was built here, from this source: `gh attestation verify hxpad.apk -R julianoAffonso/hxpad`, with the
[GitHub CLI](https://cli.github.com). It works for the app and the computer programs, in versions published from December 28, 2026.

## Problems and ideas

[Open an issue](https://github.com/julianoAffonso/hxpad/issues/new/choose), in English or Portuguese. A security problem goes
through [SECURITY.md](SECURITY.md) instead.

## Layout

- `core/`: the HX Stomp's protocol and the preset format in plain Kotlin, no Android. The transport is an interface (`Link`), so
  Android's USB host, a computer's libusb or a wireless bridge serve alike.
- `app/`: the Android app (Jetpack Compose, minSdk 28).
- `shared/`: the screens and the session, one code for the Android app (`app/`) and for the computer's version (`desktop/`).
- `desktop/`: the computer version (Compose Multiplatform): its window, USB cable, updates and remote control.
- `mcp/`: the npm package `hxpad-mcp`, by which an AI assistant talks to HXpad on the same computer ([its README](mcp/README.md)).
- `bridge/`: the code behind remote control.
- `desk/`: a command line that runs `core` against an HX Stomp plugged into a computer: `./gradlew :desk:run --args="status"`.
  Its `bridge` command serves that HX Stomp to the app over the network, for development.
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

## Credits

HXpad stands on the work of other people. Thank you.

- **Testing:** [Kazuki Terada (kazt81)](https://github.com/kazt81), who tried version after version on a real HX Stomp and reported with care what was wrong.
- **Projects:** [HXtra](https://github.com/wisemandenny/hxtra), by Denny Wiseman; [hx-stomp-nam-lite](https://github.com/nocaseguy/hx-stomp-nam-lite), by Derek Bui, which HXtra is
  built on; and [HX Effects NAM Lite](https://github.com/scottlynn73/hx-effects-nam-lite), by scottlynn73. All GPL-3.0-or-later. What follows them, file by file, is in [NOTICE](NOTICE).
- **Services and data:** [TONE3000](https://www.tone3000.com) (its team, and the musicians who share captures and IRs), [Neural Amp Modeler](https://www.neuralampmodeler.com),
  by Steven Atkinson (MIT, the format of the captures), [HelixHelp](https://helixhelp.com), by Jason Shimmy (the real gear behind each model), GitHub, Cloudflare
  and ntfy.sh (new versions and error reports).
- **Android:** Kotlin, Jetpack Compose, AndroidX, CameraX, ZXing and OkHttp (Apache-2.0).
- **Computers:** Kotlin, Compose Multiplatform, Skiko and AndroidX (Apache-2.0), Skia (BSD), libusb (LGPL-2.1), JNA (Apache-2.0 or LGPL-2.1-or-later),
  JSON-java (public domain) and OpenJDK (GPL-2.0 with the Classpath Exception).
- **HXpad Bridge board:** [ESP-IDF](https://github.com/espressif/esp-idf) and its mDNS component, by Espressif (Apache-2.0); the steps of its QR codes follow [Project Nayuki](https://www.nayuki.io/page/qr-code-generator-library)'s description.
- **AI assistant:** the MCP TypeScript SDK and Zod (MIT); [Demucs](https://github.com/adefossez/demucs), by Alexandre Défossez and others at Meta (it takes an instrument out of a song), and ONNX Runtime, by Microsoft (both MIT).

## Also for the stage

[Stagebook](https://stagebook.app.br/), from the same maker: lyrics, chords, PDF scores, setlists and backing tracks on an Android
tablet or phone, with page turns by pedal. Free, with no account.

## Support

HXpad is free. If it helps your rehearsals and gigs: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).
