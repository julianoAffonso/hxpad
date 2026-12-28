# Remote control on an Android phone

**English** · A phone or tablet with the HX Stomp on its USB port, edited from another device over the network: what Remote control
does in HXpad for computers. It was tried on 27/12/2026 on a tablet (Chuwi Hi10 XPro, Android 13)
with a real HX Stomp; **it has not been tried on a phone**. For people: [the help](https://hxpad.app.br/help/#phone-remote).

## What it is made of

- **The server** is the computer's: `BridgeServer` (core) and what is over it for any system, in `bridge/src/common`, which `:bridge`
  and `:app` both compile. `SharedPartTest` keeps screens, libusb and the system's commands out of that folder.
- **`RemoteControl`** (`shared/`) says whose the unit is, on both: this app lets it go when a device asks for it, and has it back when
  the device leaves. A device is refused while this app is at work on the unit. While one has it, no screen here opens the unit
  (`UnitWork.away`).
- **`PhoneServer`** (`app/`) is Android's part: the unit through `AndroidLink`, the addresses to listen on, and the announcement
  (`NsdManager`, with the same type and the same `v`, `id` and `a` as a computer's).
- **`PhoneRemote`** belongs to the app and not to its screen, and is made only when the user opens the window or left it on.
- **`RemoteService`** is a foreground service (`connectedDevice`) with an ongoing notification, a partial wake lock and a Wi-Fi lock,
  held only while remote control is on and there is a unit, or was one less than 2 minutes ago. Nothing starts it when the phone is turned on.

## What was decided

- **Only a unit on this phone's own USB is served.** The switch cannot be turned on with none there, in the demonstration, or while
  this phone edits another device's unit: two devices serving each other would never end. `BridgeServer` refuses a unit that is itself
  a network link, and a phone that serves connects to nobody. Where Android cannot say whether there is a unit, it is allowed.
- **A unit that leaves the cable** is waited for: 2 minutes with the way open, so that a power cut on a stage heals by itself, then
  nobody is listened to and the locks go. The switch stays on, the notification says it waits, and it starts again with the unit. The
  service may go on meanwhile because the app has `CHANGE_NETWORK_STATE`, one of those Android 14 asks of a `connectedDevice` service.
- **Addresses:** private IPv4 of interfaces that are up. A mobile carrier hands out 10.x addresses that look like a home's, so what
  Android calls cellular or VPN is left out, and so are their usual names. The phone's own hotspot is not in Android's list of
  networks and is taken from the interfaces. Every 5 s the list is looked at again, and with nobody connected it moves to the new one.
- **No firmware is installed through a phone.** During an install the unit becomes three USB devices, and Android asks on the phone's
  screen for each. Nobody may be looking at it, and an install that waits there is a risk this does not take.
- **USB permission** ends when the cable is pulled. If HXpad is the app Android opens for the unit, plugging it in gives it back;
  otherwise Android asks on the screen, which has to be unlocked. The other device is told so.
- **The code is hidden** until asked for: a phone's screen is seen by others more than a computer's.
- **The battery setting** is explained and its own screen offered. HXpad does not ask to be exempted.

## What only a real phone can tell

- Whether plugging the unit in wakes a phone that sleeps while it waits, or it starts only when the phone is next awake.
- Whether its USB port powers its side of the cable and keeps the unit on the bus with the screen off for a long time.
- Whether the Wi-Fi lock is honoured with the screen off. Android 14 and later turn the high performance kind into the low latency
  one, which has conditions of its own; the unit ends a session after about 4 s of silence.
- Whether the announcement is seen by devices on the phone's own hotspot. The QR code and the address do not need it.
- Whether a maker's own battery saving ends the service.
- Android 17's local network permission, for connections that come in.
