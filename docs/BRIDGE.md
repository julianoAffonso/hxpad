# The bridge: the HX Stomp over the network

**English** · [Português (Brasil)](BRIDGE.pt-BR.md)

The HX Stomp has no radio. The bridge is a small program on a computer that has the unit on its USB port; the app, on a
phone or tablet on the same network, reaches the unit through it, and everything works as with the cable. The computer can
be a Mac (or any computer with Java and libusb) or a Raspberry Pi left on the pedalboard.

**Why it exists.** The bridge was made for developing HXpad: with it the app runs on a tablet or in the emulator while the
unit stays plugged into the programmer's computer. Nothing stops you from using it day to day, and it works well that way;
it is just not the main road, which is still the USB cable straight into the phone or tablet.

**What comes next.** The plan is a bridge with no computer: a firmware for the ESP32, in this same repository, on a small
board plugged into the HX Stomp that puts the unit on Wi-Fi. It does not exist yet.

What does not come over the network: the level meters, which the app reads from the unit's USB audio (a customised
firmware that tells its levels keeps them).

## On a Mac

1. Once: `brew install libusb`, and Java 21 to build (`brew install openjdk@21`).
2. In a checkout of this repository: `./gradlew :desk:installDist`.
3. Quit HX Edit and Line 6 Updater (only one program at a time can talk to the unit), plug the HX Stomp into the Mac, and
   run `desk/build/install/desk/bin/desk bridge`.

The bridge prints its address, its pairing code and a QR code, and then a line for every device that comes and goes.
If the macOS firewall asks whether `java` may accept connections, allow it. Ctrl-C stops the bridge.

The unit's USB audio goes on working on the Mac while the bridge runs.

## In the app

With nothing on the phone's or tablet's own USB port, the first screen has **Connect over the network**. A bridge on the
same network shows up there by itself: tap it and type the pairing code, once. Or type the address the bridge printed. Or
point the device's camera at the QR code and open the link it reads. From then on the bridge is in the list, one tap
away; **Forget** removes it and its code from the device. **About → Disconnect** leaves the bridge free for another
device (one at a time).

Android 17 asks whether HXpad may reach devices on the local network: it needs a yes for this.

## On a Raspberry Pi Zero 2 W

Not yet run on a Pi: these are the steps as they should be, to be corrected by whoever runs them first.

**Wiring and power.** The Pi Zero 2 W has two micro-USB ports. `PWR IN` takes the Pi's own 5 V supply (2.5 A): the HX
Stomp's USB port gives no power, so the Pi cannot run from the unit. `USB` is the data port: a micro-USB OTG adapter
(micro-B plug to USB-A socket) and the unit's usual USB cable go there. With the Pi on the unit's only USB port, no
computer is: no HX Edit and no USB audio to a computer while the Pi is plugged in.

**Software.** Raspberry Pi OS Lite (64-bit), with the Wi-Fi set in Raspberry Pi Imager. Then, on the Pi:

    sudo apt install default-jre-headless libusb-1.0-0 avahi-utils
    echo 'SUBSYSTEM=="usb", ATTR{idVendor}=="0e41", MODE="0660", GROUP="plugdev"' | sudo tee /etc/udev/rules.d/60-hx-stomp.rules
    sudo udevadm control --reload && sudo udevadm trigger

The rule lets a user of the group `plugdev` (the default user is in it) open the unit without being root. `avahi-utils`
is what announces the bridge to the app; without it the address is typed.

On the computer that has the checkout, build the bridge and copy it over (the name and user are the ones you gave the Pi):

    ./gradlew :desk:installDist
    scp -r desk/build/install/desk pi@raspberrypi.local:hxpad-bridge

Run it once by hand on the Pi, to see it work and to pair the app: `~/hxpad-bridge/bin/desk bridge`.

**At boot.** `/etc/systemd/system/hxpad-bridge.service`:

    [Unit]
    Description=HXpad bridge
    After=network-online.target
    Wants=network-online.target

    [Service]
    User=pi
    ExecStart=/home/pi/hxpad-bridge/bin/desk bridge
    Restart=always
    RestartSec=3

    [Install]
    WantedBy=multi-user.target

Then `sudo systemctl enable --now hxpad-bridge`. The pairing code stays the same from one start to the next (it is kept
in `~/.config/hxpad/bridge-code`, readable only by that user), so the app paired by hand goes on working.
`journalctl -u hxpad-bridge -o cat` shows what the bridge printed, QR code included. The bridge listens on the address
the Pi had when it started; if the router gives the Pi another, restart the service (or give the Pi a fixed address in
the router).

## Options

    desk bridge [--port N] [--bind ADDRESS] [--name NAME] [--new-code] [--no-announce]

- `--port N`: another port than 4246.
- `--bind ADDRESS`: the address to listen on. By default the bridge finds the computer's address on its private network
  (10.x, 172.16-31.x, 192.168.x) and listens only there: never on a public address, a VPN's or all of them.
- `--name NAME`: the name the app shows for this bridge (the computer's name by default).
- `--new-code`: throws the pairing code away and makes another. Every device paired before must be given the new one.
- `--no-announce`: does not announce the bridge on the network; the app then needs the address typed.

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
