# The bridge: the HX Stomp over the network

**English** · [Português (Brasil)](BRIDGE.pt-BR.md)

The HX Stomp has no radio. The bridge is a small program on a computer that has the unit on its USB port; the app, on a
phone or tablet on the same network, reaches the unit through it, and everything works as with the cable. It comes as a
program for macOS, Linux (x64 and arm64) and Windows that needs no Java, and as a command of the developer tool.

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
| macOS, Apple silicon | yes | yes: starts, finds its libusb, serves a simulated unit to a client, stops cleanly. And with a real HX Stomp (2026-12-23): connected, read, and held for 12 s idle |
| macOS, Intel | by the workflow | not run |
| Linux x64 and arm64 | by the workflow | not run |
| Windows x64 | by the workflow | not run |

On the other systems the USB part itself (opening the HX Stomp through the package's libusb) is still to be tried with a unit. The pairing, the network and the protocol are the same code that has run before with `desk bridge`.

## Installing

Download the package for your computer from the [Bridge page](https://github.com/julianoAffonso/hxpad/releases/tag/bridge). None is signed. They are built
by the repository's workflow "Bridge packages".

### macOS

1. Unzip `hxpad-bridge-mac-arm64.zip` (Apple silicon) or `-mac-x64.zip` (Intel).
2. Open `Start-HXpad-Bridge.command`. The first time, macOS blocks it, because it is not signed. Close the warning, go to
   System Settings → Privacy & Security, scroll down to Security and click **Open Anyway**. The warning may come back for
   `HXpad Bridge`, the program that file starts; allow it the same way. On macOS 14 and older, right-click → Open also works.
   If it is still blocked, once, in Terminal: `xattr -dr com.apple.quarantine <the unzipped folder>`.
3. Quit HX Edit and Line 6 Updater (only one program at a time can talk to the unit), plug the HX Stomp into the Mac, and
   open `Start-HXpad-Bridge.command`. A Terminal window shows the address, the pairing code and a QR code.

libusb is inside the package (`HXpad Bridge.app/Contents/app/libusb-1.0.dylib`). If the macOS firewall asks whether the
program may accept connections, allow it. The unit's USB audio goes on working on the Mac while the bridge runs.

### Linux (x64 and arm64)

With the `.deb` (Debian, Ubuntu, Raspberry Pi OS):

    sudo apt install ./hxpad-bridge-linux-x64.deb      # or -linux-arm64.deb
    hxpad-bridge

The package depends on `libusb-1.0-0` and `avahi-utils` (the app finds the bridge by the second), installs a udev rule
(`/etc/udev/rules.d/60-hxpad-bridge.rules`, for vendor `0e41`) so no root is needed, and puts `hxpad-bridge` in the path.
Unplug the unit and plug it in again after installing. A user at the computer may open the unit as it is; another user
must be in the group `plugdev`.

With the `.tar.gz` (any distribution): unpack it, `sudo apt install libusb-1.0-0` (or your system's package of that name),
copy `60-hxpad-bridge.rules` to `/etc/udev/rules.d/`, `sudo udevadm control --reload && sudo udevadm trigger`, unplug and
plug the unit, and run `hxpad-bridge/bin/hxpad-bridge`.

If you get "USB access refused", it is the udev rule or the group. `hxpad-bridge --check-libusb` says whether libusb is found.

### Windows (x64)

1. Unzip `hxpad-bridge-windows-x64.zip` and open `Start-HXpad-Bridge.bat`. Windows may warn about an unknown
   publisher: it is not signed.
2. Quit HX Edit and Line 6 Updater and plug the HX Stomp in.

libusb (`libusb-1.0.dll`) is inside the package. **The driver is the open question on Windows.** libusb opens a USB device
through Microsoft's WinUSB (or libusbK / libusb-win32), and the HX Stomp's interface that the bridge uses is, with Line 6's
drivers installed, handled by Line 6's driver. What was found out, and how sure it is:

- Read, not tried: the HX Stomp is a composite device (several interfaces; Windows lists them as `USB\VID_0E41&PID_4246&MI_xx`),
  and Line 6's driver package for it is `l6hxstomp.inf`. libusb's own documentation says a device that is neither HID nor
  WinUSB "must" be given a libusb-compatible driver before libusb can talk to it, and that Zadig is the tool for that;
  Windows gives each interface of a composite device its own driver.
- Not known: which interface carries the bulk endpoints the bridge uses under Windows (the code uses interface 0) and
  whether Line 6's driver binds that interface itself or the whole device. Not known either: whether replacing the driver of
  that one interface with WinUSB (Zadig, "Replace Driver", on that interface only) leaves the unit's audio and HX Edit
  working. If it takes HX Edit's driver away, Line 6's installer puts it back.
- So on Windows the bridge may answer "the HX Stomp's USB interface has no driver libusb can use". Do not install a driver
  you cannot undo: make a restore point first, and expect that HX Edit may need Line 6's driver reinstalled afterwards.
  This needs a person with a Windows computer and a unit; until then Windows is the least certain of the systems.

### From a checkout of the repository (developers)

1. Java 21 (`brew install openjdk@21` on a Mac) and, on a Mac, `brew install libusb`.
2. `./gradlew :desk:installDist`, then `desk/build/install/desk/bin/desk bridge`; or the Bridge alone,
   `./gradlew :bridge:installDist` and `bridge/build/install/bridge/bin/bridge`. Both are the same program.

libusb is found in the places the system keeps it (Homebrew's, the distribution's); another file can be named with
`-Dhxpad.libusb=FILE` or the environment variable `HXPAD_LIBUSB`.

### Trying it with no unit

`hxpad-bridge --fake` serves a simulated unit (the same one the project's tests use): the app can be paired and walked
around with no HX Stomp at all, and nothing on USB is touched. `--no-usb` serves nothing, to see the app's "no unit" message.

## In the app

With nothing on the phone's or tablet's own USB port, the first screen has **Connect over the network**. A bridge on the
same network shows up there by itself: tap it and type the pairing code, once. Or type the address the bridge printed. Or
point the device's camera at the QR code and open the link it reads. From then on the bridge is in the list, one tap
away; **Forget** removes it and its code from the device. **About → Disconnect** leaves the bridge free for another
device (one at a time).

Android 17 asks whether HXpad may reach devices on the local network: it needs a yes for this.

## What the bridge tells you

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
- Do not turn off the unit or the computer, and do not let the computer sleep (on a Mac the bridge keeps it awake; on Linux
  and Windows see to it yourself).
- If it stops half way: turn the unit off, hold PAGE > while turning it on, and install again.
- The bootloader is never sent. A bridge started with `--no-install` refuses every install.
- **Check** goes the same way and writes nothing: afterwards turn the unit off and on.
- An ESP32 bridge will not do this: it has nowhere to keep the file, and the writing would hang on the Wi-Fi.

## Options

    hxpad-bridge [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--no-announce] [--hide-code] [--no-install] [--config DIR] [--fake | --no-usb]
    hxpad-bridge code [--config DIR]
    hxpad-bridge --check-libusb | --version

(`desk bridge` takes the same.)

- `--port N`: another port than 4246.
- `--bind ADDRESS`: the address to listen on. By default the bridge finds the computer's address on its private network
  (10.x, 172.16-31.x, 192.168.x) and listens only there: never on a public address, a VPN's or all of them.
- `--name NAME`: the name the app shows for this bridge (the computer's name by default).
- `--new-code`: throws the pairing code away and makes another. Every device paired before must be given the new one.
- `--no-announce`: does not announce the bridge on the network; the app then needs the address typed. (Announcing uses
  `dns-sd` on a Mac and `avahi-publish-service` on Linux; Windows has neither by default, so type the address or scan the QR.)
- `--hide-code`: does not print the code or the QR code (for a bridge whose screen others can see); `hxpad-bridge code`
  shows them when you ask.
- `--config DIR`: where the pairing code is kept (`~/.config/hxpad` on a Mac or Linux, `%APPDATA%\hxpad` on Windows).
- `--no-install`: no firmware can be installed through this bridge.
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
- A QR code or link from somebody else pairs the app with *their* bridge, not yours: the app asks before it follows one.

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
- **"USB access refused"**: on Linux, the udev rule is missing or you are not in `plugdev` (unplug and plug the unit again
  after installing the rule); on a Mac, another program has the unit; on Windows, see the driver notes above.
- **"no libusb"**: `hxpad-bridge --check-libusb` lists where it looked. Linux: `sudo apt install libusb-1.0-0`.
- **The app does not find the bridge by itself** (but typing the address works): announcing needs `dns-sd` (Mac),
  `avahi-publish-service` (Linux, package `avahi-utils`); on Windows there is none. Or the Wi-Fi blocks multicast.
- **The bridge printed another address than yesterday**: it listens on the address the computer had when it started; the
  router may have given another. Restart the bridge, or give the computer a fixed address in the router.
