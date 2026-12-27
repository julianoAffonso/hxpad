# Remote control on an Android phone: a feasibility study

**English** · A study only; nothing of this is built. It answers: could an old Android phone, with the HX Stomp on its USB
port, do what Remote control does in HXpad for computers, so that the app on a second device reaches the unit over Wi-Fi?

**Short answer: yes, and it is small**, because the app already has both halves. It has not been tried on a phone.

## What already exists

- `AndroidLink` (app) is the unit's vendor interface through Android's USB host (`UsbManager`, `UsbRequest`): a `Link`, the
  same interface the computer's `UsbLink` implements.
- `BridgeServer`, `BridgeTls`, `PairingCode` (core) are plain JVM code (sockets, `javax.net.ssl`, `javax.crypto`); the
  server takes any `Link`. Nothing in them is desktop-only, and the client side of the same code already runs on Android.
- `BridgeFinder.kt` (app) already discovers computers with `NsdManager`; announcing one is the same API's `registerService`.

So remote control on a phone is `BridgeServer(code, open = { AndroidLink(manager, device) })` plus the parts around it below.

## What it would take

1. **A foreground service** (type `connectedDevice`) that holds `BridgeServer`, so Android does not stop it when the screen is
   off; a partial wake lock and a Wi-Fi lock (high-performance mode) while a device is connected, because the unit ends a
   session after about 4 s of silence and a sleeping radio is exactly that. A persistent notification with the address and a
   "stop" action.
2. **A screen for it** (the phone has a screen, unlike the board): the address, the pairing code and a QR code, as the
   computer's remote control shows them. The code kept in app-private storage (the app already keeps codes this way for the computers
   it pairs with).
3. **USB permission**: Android asks once per device (`UsbManager.requestPermission`), or never if the app is the default
   handler for the unit's attach (the manifest already has the `device_filter` for that). The service starts on the attach.
4. **NSD announce** of `_hxpad._tcp` with the same TXT records (`v`, `id`, `a`) the computer's remote control puts out.
5. **Which address to listen on**: the Wi-Fi address (private), as the computer's remote control does; or, with no Wi-Fi at all, the
   phone's own hotspot (the second device joins it): the "own network for the stage" the board has to build for itself comes
   free. Hotspot addresses are private too.
6. **The phone is both the unit's host and the server**: it must not also run the editing UI on the same unit at the same
   time (one program per unit). The simplest rule is a mode switch at the first screen: "Edit here" or "Remote control".
7. **Tests**: the server side is already covered by `BridgeTest` in `:core`; a phone-side test would be Robolectric for the
   service's lifecycle, and a real phone for the USB part.

Rough size: a service, a screen and an NSD registration, a few hundred lines on top of code that exists. Not built here: it
needs a phone to be of any use, and this work is not allowed to touch an Android device.

## What it does for the owner, and what it does not

- **Power**: the phone supplies VBUS to the unit (host mode), which is what the ESP32 board needs a separate 5 V supply for.
  It costs battery; a hub that passes charging through (a "USB-C OTG hub with power delivery") keeps it topped up, which is
  an extra part and untested here.
- **USB speed**: a phone's host is high speed in practice, so the question that is open for the ESP32-S3 (does the unit work at
  12 Mb/s?) does not arise.
- **Cost**: an old phone costs nothing to somebody who has one; it is the cheapest "dedicated" remote control there is, and the one
  with a screen for the pairing code. Its drawbacks are the size, the battery ageing in a hot pedalboard, and Android's own
  updates and background-restriction changes breaking a service that has to stay up for hours.
- **Not a replacement for the cable**: for a phone or tablet that is itself the editor, the USB cable straight into it is
  still the main road. Remote control on a phone is for the case where the editor is another device.

## Open questions

- Whether a given phone's USB host supplies enough on VBUS and keeps supplying it with the screen off (some do not).
- Whether the unit stays enumerated across the phone's own sleep states.
- Android 17's "local network" permission for incoming connections: the app already asks for `ACCESS_LOCAL_NETWORK` to reach
  computers; whether serving needs the same grant, and whether the second device's connection is blocked without it, is to be
  tried on a device.
