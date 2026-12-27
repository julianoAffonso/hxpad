# The bridge: the HX Stomp over the network

**English** · [Português (Brasil)](BRIDGE.pt-BR.md)

The HX Stomp has no radio. The bridge is a small program on a computer that has the unit on its USB port; the app, on a
phone or tablet on the same network, reaches the unit through it, and everything works as with the cable. It comes as a
program for macOS, Linux (x64 and arm64) and Windows that needs no Java, with an icon in the bar and a window that shows the
code, and it runs in a terminal too. It is also a command of the developer tool.

**HXpad for computers has it built in.** If you run [HXpad on the computer](../README.md#on-a-computer) itself, turn on
**Remote control** (⋮ menu): same function, same port and pairing code, and you don't need this program. HXpad has to stay
open. The program on this page stays for a computer that only serves the unit.

**Why it exists.** The bridge was made for developing HXpad: with it the app runs on a tablet or in the emulator while the
unit stays plugged into the programmer's computer. Nothing stops you from using it day to day, and it can work that way
(for instance a laptop or a spare computer next to the pedalboard); it is just not the main road, which is still the USB
cable straight into the phone or tablet.

**What comes next.** The plan is a small dedicated wireless bridge with no computer: an ESP32 board plugged into the HX
Stomp that does nothing but carry the unit's USB over Wi-Fi, a "dumb antenna", with the same pairing and the same app. It
does not exist yet: the plan and a first firmware sketch are in [bridge/esp32/PROJETO.md](../bridge/esp32/PROJETO.md).

What does not come over the network: the level meters, which the app reads from the unit's USB audio (a customised
firmware that tells its levels keeps them).

## What has been tried

Be clear about this before you install anything: the packages are new.

| | Built | Run |
|---|---|---|
| macOS, Apple silicon | yes | yes: the packaged program in the menu bar with a real HX Stomp (2026-12-24); an Android tablet paired by reading the QR code with its camera and then edited over Wi-Fi. The terminal bridge with a real unit too (2026-12-23) |
| macOS, Intel | by the workflow | not run |
| Linux x64 and arm64 | by the workflow | only started on GitHub's test machines; no person has used it |
| Windows x64 | by the workflow | only started on GitHub's test machines; no person has used it |

The icon in the bar has not been seen on Linux or Windows. On every system but Apple silicon the USB part itself (opening the
HX Stomp through libusb) is still to be tried with a unit.

## Installing

### macOS and Linux, one command

    curl -fsSL https://hxpad.app.br/bridge.sh | sh

It picks the package for your system and processor, downloads it from the [Bridge
release](https://github.com/julianoAffonso/hxpad/releases/tag/bridge), checks its SHA-256 against the published sums and
installs it under your home folder, with no `sudo`: on a Mac `~/Applications/HXpad Bridge.app`, on Linux
`~/.local/share/hxpad-bridge`, and in both the command `~/.local/bin/hxpad-bridge`. It ends by saying how to start it and,
on Linux, what only an administrator can do (libusb, the udev rule, `avahi-utils`), without doing it. Run it again to
update, or use the bridge's own [Update](#updating): the new copy takes the old one's place only once it is whole and runs, and an update that is cut short leaves the old
one. A bridge that was open goes on as the old version: quit it and open it again. To remove it:

    curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall

The pairing code stays in `~/.config/hxpad`, so a later install keeps your devices paired. The script is
[bridge.sh](bridge.sh): read it before you run it, if you like.

### Updating

When a new version of the bridge is out, the window and the icon's menu offer **Update**, the terminal program says so in a
line, and the app tells you when it connects to an old one. A copy put there by the command above replaces itself, from its own
window or from the app, which can ask for it because it holds the pairing code, and gets nothing but the published version in: it runs the same script, which is packed in the program and checks the SHA-256, and opens again. If the download fails or
does not match, nothing is replaced. On Windows the unzipped folder is replaced in the same way: the new version is checked,
put in place once the old one has closed, and put back if that fails (not tried on a Windows PC). Any other copy (the `.deb`, a
zip opened elsewhere on a Mac or Linux, a Windows folder that holds other files) opens the help page, and you replace it by
hand. An update never starts while a firmware is being installed, and no install starts during an update.

You are only told when the bridge itself changed since the version last announced, not at each version of the app: what it is
made of is listed in [bridge/sources.txt](../bridge/sources.txt). To know it, the bridge reads one small file from GitHub when
it opens and once a day, and sends nothing. `--no-update-check` turns that off. Bridges up to 0.1.343 have none of this: update
them once with the command above.

If an app and a bridge are too far apart to work together, the app says as it connects which of the two is the old one, and
offers its update. That request does not depend on the rest of the protocol, so it goes through all the same.

### macOS, by hand

1. Unzip `hxpad-bridge-mac-arm64.zip` (Apple silicon) or `-mac-x64.zip` (Intel) and, if you like, move `HXpad Bridge.app`
   to Applications.
2. Open it. The first time, macOS blocks it, because it is not signed. Close the warning, go to System Settings → Privacy &
   Security, scroll down to Security and click **Open Anyway**. On macOS 14 and older, right-click → Open also works. If it
   is still blocked, once, in Terminal: `xattr -dr com.apple.quarantine "<path to HXpad Bridge.app>"`.
3. Quit HX Edit and Line 6 Updater (only one program at a time can talk to the unit) and plug the HX Stomp into the Mac.

The bridge lives in the menu bar, with no Dock icon. libusb is inside the package
(`HXpad Bridge.app/Contents/app/libusb-1.0.dylib`). If macOS asks whether the program may accept connections or find devices
on the local network, allow it. The unit's USB audio goes on working on the Mac while the bridge runs.

### Linux (x64 and arm64), by hand

With the `.deb` (Debian, Ubuntu, Raspberry Pi OS):

    sudo apt install ./hxpad-bridge-linux-x64.deb      # or -linux-arm64.deb

Then open **HXpad Bridge** from the applications menu, or run `hxpad-bridge`. The package depends on `libusb-1.0-0` and
`avahi-utils` (the app finds the bridge by the second), installs a udev rule (`/etc/udev/rules.d/60-hxpad-bridge.rules`, for
vendor `0e41`) so no root is needed, and puts `hxpad-bridge` in the path. Unplug the unit and plug it in again after
installing. A user at the computer may open the unit as it is; another user must be in the group `plugdev`.

With the `.tar.gz` (any distribution with glibc): unpack it, `sudo apt install libusb-1.0-0` (or your system's package of that
name), copy `60-hxpad-bridge.rules` to `/etc/udev/rules.d/`, `sudo udevadm control --reload && sudo udevadm trigger`, unplug
and plug the unit, and run `hxpad-bridge/bin/hxpad-bridge`.

If you get "Access to the HX Stomp was refused", it is the udev rule or the group. `hxpad-bridge --check-libusb` says whether
libusb is found.

### Windows (x64)

1. Unzip `hxpad-bridge-windows-x64.zip` and open `hxpad-bridge\hxpad-bridge.exe`. Windows may warn about an unknown
   publisher: it is not signed. If the firewall asks, allow private networks.
2. Quit HX Edit and Line 6 Updater and plug the HX Stomp in.

In a terminal, use `hxpad-bridge-cli.exe`, next to it (the other has no console).

libusb (`libusb-1.0.dll`) is inside the package. **Not tried on a Windows PC with a unit**, so none of this is a promise.

**The driver.** The HX Stomp is a composite device (Windows lists its interfaces as `USB\VID_0E41&PID_4246&MI_xx`), and each
has its own driver. The Bridge uses the control interface, `MI_00`, which libusb opens through Microsoft's WinUSB.

- **With Line 6's driver installed** (HX Edit brings it) there should be nothing to change: its INF files, read and not
  tried, bind WinUSB to `MI_00`. Close HX Edit first: WinUSB lets one program in at a time.
- **Without it, Prepare Windows.** The icon's menu offers it, or run `hxpad-bridge-cli.exe --prepare-windows`. It gives that
  one interface the WinUSB driver that Windows already has (`winusb.inf`): what Device Manager does by hand under
  [Universal Serial Bus devices > WinUsb Device](https://learn.microsoft.com/en-us/windows-hardware/drivers/usbcon/winusb-installation). It acts only when `MI_00` has
  no driver at all, asks for an administrator once, adds no driver file and no certificate, and leaves sound and MIDI alone.
- **To take it back:** `hxpad-bridge-cli.exe --undo-windows`, with the unit plugged in. It removes only what HXpad bound.
  A note of what was done is kept in `%APPDATA%\hxpad\windows-driver-note.txt`.
- **Installing Line 6's driver afterwards** should replace it, because Windows
  [ranks a package written for the exact device](https://learn.microsoft.com/en-us/windows-hardware/drivers/install/how-windows-ranks-driver-packages) above this one.
  Whether Windows does so on an interface that already has a driver is not known: if HX Edit does not see the unit, run
  `--undo-windows` and plug it in again.
- Windows cannot choose WinUSB by itself for this unit: it has no Microsoft OS descriptors.
- **Sound and MIDI** are class-compliant. Windows 10 1703 and later has a
  [USB Audio 2.0 driver](https://learn.microsoft.com/en-us/windows-hardware/drivers/audio/usb-2-0-audio-drivers) of its own; not tried with the HX Stomp.

**Do not use Zadig, or otherwise replace a driver, where Line 6's driver is installed:** it may break their setup.

**When it does not work:** run `hxpad-bridge-cli.exe --windows-check` and paste what it prints in an issue. It only reads:
the Windows version, whether the unit is seen, which driver holds each interface and whether libusb opens it. No serial
number, user name or computer name is in it.

### From a checkout of the repository (developers)

1. Java 21 (`brew install openjdk@21` on a Mac) and, on a Mac, `brew install libusb`.
2. `./gradlew :desk:installDist`, then `desk/build/install/desk/bin/desk bridge` (always in the terminal); or the Bridge
   alone, `./gradlew :bridge:installDist` and `bridge/build/install/bridge/bin/bridge`, which has the icon and the window.

libusb is found in the places the system keeps it (Homebrew's, the distribution's); another file can be named with
`-Dhxpad.libusb=FILE` or the environment variable `HXPAD_LIBUSB`.

### Trying it with no unit

`hxpad-bridge --fake` serves a simulated unit (the same one the project's tests use): the app can be paired and walked
around with no HX Stomp at all, and nothing on USB is touched. `--no-usb` serves nothing, to see the app's "no unit" message.

## The program

It is in English or in Brazilian Portuguese, by the system's language, and light or dark as the system is.

The icon in the bar (the menu bar on a Mac, by the clock on Windows and Linux) shows the state: an empty block is ready, a
full block is a device connected, a struck-through block is no HX Stomp, and an exclamation mark is a problem. Its menu has
the state, who is connected and **Disconnect**, **Show code**, **Start with the computer**, **New code…** and **Quit**. While a
firmware is being installed the bridge does not quit, whichever way it is asked (on a Mac, Cmd-Q and logging out too): it says
so and goes on.

The window shows the QR code, the pairing code with **Copy**, the address, the HX Stomp's state, who is connected, and what
is wrong when something is: no HX Stomp, another program has it (HX Edit), the port is in use, no private network, no
libusb. It opens when you start the program, and **Show code** brings it back. At login, with **Start with the computer**, only the
icon appears. Closing the window leaves the bridge running. Windows keeps a new icon behind the **^** arrow by the clock: drag
it out to have it always in sight. A desktop with no place for icons in the bar (GNOME, often) gets an ordinary window: keep it
open (it can be minimised); closing it asks before it stops the bridge.

That another program has the HX Stomp is found out when the app connects, since only then is the unit opened.

**Start with the computer** uses a LaunchAgent on a Mac (`~/Library/LaunchAgents/br.app.hxpad.bridge.plist`), an entry in
`~/.config/autostart` on Linux and the user's `Run` key in the registry on Windows. Move the program and it shows as off: turn
it on again from the new place.

With no screen (a server, SSH into a Mac, a Raspberry Pi with no desktop) it runs in the terminal by itself; `--terminal`
asks for that.

## In the app

On the computer version the same button connects to a bridge on another computer; it reads no QR code, so the code is typed.

With nothing on the phone's or tablet's own USB port, the first screen has **Connect over the network**. A bridge on the
same network shows up there by itself: tap it and type the pairing code, once. Or type the address the bridge shows. Or tap
**Scan QR code** and point the camera at the computer's screen (tapping a bridge in the list opens the camera too; **Cancel**
goes back to typing). From then on the bridge is in the list, one tap
away; **Forget** removes it and its code from the device. **About → Disconnect** leaves the bridge free for another
device (one at a time).

Android 17 asks whether HXpad may reach devices on the local network: it needs a yes for this.

## What the bridge tells you in the terminal

After the address and the code, one line each time something changes: `unit: HX Stomp is on USB` / `unit: no HX Stomp on USB
(off or unplugged?)` (it only looks at the list of USB devices; the unit is opened when the app connects, so HX Edit can have
it in between), `connected: <device>` and `disconnected: <device> ... after N s`, and what went wrong, in words:
"interface 0 is taken: quit HX Edit and Line 6 Updater", "USB access refused" (with what to do on that system), "no libusb".
Ctrl-C (or closing the window) stops it: the connected app is sent away and the unit is let go.

## An old Android phone as a bridge

A study, not a feature: [BRIDGE-ANDROID.md](BRIDGE-ANDROID.md). The app already has most of the parts.

## On a Raspberry Pi

The Linux arm64 package (a Raspberry Pi with a 64-bit system, for example a Pi 4 or Pi 5) should run as any Linux does; it
has not been tried on one. There is no service file or memory tuning for it: the plan for a device left at the pedalboard
is the ESP32 one (above), not a Pi.

## Installing a firmware through it

About → Install firmware, in the app, works through the bridge too. The app sends the whole file; the bridge's computer checks
it and writes it with its own cable. So a Wi-Fi that drops does not leave the firmware half written: the writing goes on, and
the app comes back to it. While it writes, the bridge takes no other device, and Ctrl-C waits for the end.

- Make a backup first, and power the unit from its own supply.
- Do not turn off the unit or the computer, and do not let the computer sleep (on a Mac and on Windows the bridge keeps it
  awake; on Linux see to it yourself). On Windows, do not shut down or log off either: the bridge cannot hold that back.
- If it stops half way: turn the unit off, hold PAGE > while turning it on, and install again.
- The bootloader is never sent. A bridge started with `--no-install` refuses every install.
- **Check** goes the same way and writes nothing: afterwards turn the unit off and on.
- An ESP32 bridge will not do this: it has nowhere to keep the file, and the writing would hang on the Wi-Fi.

## Options

    hxpad-bridge [--terminal] [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--no-announce] [--hide-code] [--no-install] [--no-update-check] [--config DIR] [--fake | --no-usb]
    hxpad-bridge code [--config DIR]
    hxpad-bridge --check-libusb | --version
    hxpad-bridge --windows-check | --prepare-windows | --undo-windows

(`desk bridge` takes the same.)

- `--terminal`: no icon and no window, only the terminal (what happens anyway with no screen).
- `--port N`: another port than 4246.
- `--bind ADDRESS`: the address to listen on. By default the bridge finds the computer's address on its private network
  (10.x, 172.16-31.x, 192.168.x) and listens only there: never on a public address, a VPN's or all of them.
- `--name NAME`: the name the app shows for this bridge (the computer's name by default).
- `--new-code`: throws the pairing code away and makes another. Every device paired before must be given the new one.
- `--no-announce`: does not announce the bridge on the network; the app then needs the address typed. (Announcing uses
  `dns-sd` on a Mac and `avahi-publish-service` on Linux; on Windows the bridge announces itself, which is not tried.)
- `--hide-code`: does not show the code or the QR code until asked (for a bridge whose screen others can see): **Show code**
  in the program, `hxpad-bridge code` in a terminal.
- `--config DIR`: where the pairing code is kept (`~/.config/hxpad` on a Mac or Linux, `%APPDATA%\hxpad` on Windows).
- `--no-install`: no firmware can be installed through this bridge.
- `--no-update-check`: it does not ask GitHub whether there is a newer version, and does not update itself when the app asks.
- `--fake`, `--no-usb`: see above. `--check-libusb`: says which libusb file is loaded and its version, without touching USB.

## Who can do what

Whoever has the pairing code can change everything on the unit, as with the cable: presets, IRs, Global Settings. So:

- The bridge listens only on the private network, and lets in one device at a time.
- The connection is encrypted (TLS 1.3, or 1.2 on Android 9). The pairing code never crosses the network: each side
  proves it knows the code, over the very certificate of that connection, so a device that puts itself between the two
  is found out and neither side talks to it.
- The code is 25 random letters and digits (125 bits): it cannot be guessed, on the network or from recorded traffic.
- Somebody on the same Wi-Fi without the code can see that a bridge exists and that a device is talking to it (how much
  and when, not what), can announce a false bridge (the app will refuse it, having no proof from it) and can get in the
  way: jam the Wi-Fi or flood the bridge with connections so that yours fails. They cannot read or change anything.
- The code is as safe as where it is: on the bridge's screen and in its file on that computer, and in the app's own
  storage on each paired device. A photo of the bridge's screen gives the code away; `--new-code` ends that.
- A QR code or link from somebody else pairs the app with *their* bridge, not yours: the app asks before it follows one,
  and says when following it would end the connection there is.

Found a way around any of this? See the [security policy](../SECURITY.md).

## When it does not work

- **"No bridge answered"**: the device is on another network (a guest Wi-Fi often keeps devices apart), the bridge is
  not running, or a firewall on the computer is in the way.
- **"The bridge is there, but it has no HX Stomp"**: the unit is off or unplugged, or HX Edit has it ("interface 0 is
  taken").
- **"Another device is using the bridge"**: one at a time; the other one leaves in About → Disconnect.
- Values that lag or a session that drops: the unit ends a session it has not heard from for four seconds, so a Wi-Fi
  that stalls that long ends it. The bridge's line for each device that leaves says how long the way there and back
  took; on a good network it is a few milliseconds.
- **Access to the HX Stomp refused**: on Linux, the udev rule is missing or you are not in `plugdev` (unplug and plug the unit again
  after installing the rule); on a Mac, another program has the unit; on Windows, see [the driver notes](#windows-x64).
- **libusb is missing**: `hxpad-bridge --check-libusb` lists where it looked. Linux: `sudo apt install libusb-1.0-0`.
- **The app does not find the bridge by itself** (but typing the address works): announcing needs `dns-sd` (Mac),
  `avahi-publish-service` (Linux, package `avahi-utils`); on Windows the firewall must let the bridge in on private
  networks. Or the Wi-Fi blocks multicast.
- **The bridge shows another address than yesterday**: the router gave the computer another. The program in the bar starts
  again on the new one by itself when the old one is gone and nobody is connected; the terminal one must be restarted. A
  fixed address in the router avoids it.
- **No icon in the bar on Linux**: the desktop has no place for it; the window is the program then.
