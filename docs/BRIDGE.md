# HXpad Bridge has ended: use Remote control

**English** · [Português (Brasil)](BRIDGE.pt-BR.md)

HXpad Bridge was a small separate program: with the HX Stomp on a computer's USB port, the app on a phone or tablet reached it
over the network. That is now **Remote control**, inside [HXpad for computers](../README.md#on-a-computer) (⋮ menu), and the
separate program will have no more versions.

- **The one you installed keeps working**, with the same pairing, and the app still connects to it.
- **To move to HXpad:** quit the Bridge (and turn off *Start with the computer* in its menu), [install HXpad on the same
  computer](https://hxpad.app.br/download/) and turn on Remote control. It reads the same pairing code, so your devices stay
  paired. Only one of the two can be open at a time.
- **On a Linux with no screen:** `hxpad --remote-control` runs only the remote control, in the terminal.
- **To take the Bridge away:** `curl -fsSL https://hxpad.app.br/bridge.sh | sh -s -- --uninstall` if that script installed it,
  `sudo apt remove hxpad-bridge` for the `.deb`; any other copy is the folder or the program you unpacked. The pairing code stays
  in `~/.config/hxpad` (`%APPDATA%\hxpad` on Windows).

The last version is on its [release page](https://github.com/julianoAffonso/hxpad/releases/tag/bridge), and
`curl -fsSL https://hxpad.app.br/bridge.sh | sh` still installs it or updates an old one. Step by step:
[help](https://hxpad.app.br/help/#bridge). The code in [bridge/](../bridge) is what remote control runs on; from a checkout,
`./gradlew :desk:run --args="bridge"` serves an HX Stomp too, for development.

## The HX Stomp does not open

- **Linux:** your user needs the udev rule [60-hxpad-bridge.rules](../bridge/package/linux/60-hxpad-bridge.rules) in
  `/etc/udev/rules.d/`, then `sudo udevadm control --reload && sudo udevadm trigger`; unplug the HX Stomp and plug it in again. The
  `.deb` packages bring it. libusb is `sudo apt install libusb-1.0-0`, and `avahi-utils` lets the app find the computer by itself.
- **Windows:** quit HX Edit. With Line 6's driver, change nothing, and do not use Zadig. Without it, choose **Prepare Windows**.
  Not tried on a Windows PC with an HX Stomp.
- **Any system:** one program at a time has the HX Stomp. Quit HX Edit, Line 6 Updater, and whichever of HXpad and the Bridge you are
  not using.

## Who can do what

The same for the old program and for Remote control, called "the bridge" here.

Whoever has the pairing code can change everything on the HX Stomp, as with the cable: presets, IRs, Global Settings. So:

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
