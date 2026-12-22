# HXpad

[Português](README.pt-BR.md)

An Android editor for the HX Stomp over a USB cable, speaking the protocol HX Edit speaks. Free, no account, no ads, no tracking.
The source is closed: this repository is private ([LICENSE.md](LICENSE.md)).

## What it does

- Presets: the unit's list, selecting, saving to any slot under a name.
- The signal chain on both rows, drawn as the signal's way: add a block, change its model, move it, remove it, switch it on and off.
- Every knob of a block, live, including the ones a customised firmware (HXtra) adds and HX Edit does not show.
- Snapshots: recall and rename.
- Global Settings, page by page as the unit's own menu has them.
- The preset's DSP as the unit counts it.

## Layout

- `core/`: the unit's protocol and the preset format in plain Kotlin, no Android. The transport is an interface (`Link`), so
  Android's USB host, a computer's libusb or a wireless bridge serve alike.
- `app/`: the Android app (Jetpack Compose, minSdk 28).
- `desk/`: a command line that runs `core` against a unit plugged into a computer: `./gradlew :desk:run --args="status"`.
- `tools/catalog.py` and `tools/settings.py`: make the model catalog and the Global Settings catalog the app ships
  (`app/src/main/assets`) from a firmware image.

## Building

`./gradlew :app:assembleDebug`. The version comes from git (commit count). A release build is signed only when
`~/.android/hxpad-release.properties` exists; the key stays out of the repository.

## Support

HXpad is free. If it helps your rehearsals and gigs: [Buy Me a Coffee](https://buymeacoffee.com/julianoaffonso).

HXpad is an independent project, not affiliated with Line 6 or Yamaha Guitar Group.
