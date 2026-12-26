# Security policy

**English** · [Português (Brasil)](SECURITY.pt-BR.md)

## Supported versions

Only the latest release on [GitHub Releases](https://github.com/julianoAffonso/hxpad/releases/latest) gets fixes. The app tells you when a new version is out.

## Reporting a vulnerability

Please don't open a public issue for a security problem.

Report it privately on GitHub: open the [Security tab](https://github.com/julianoAffonso/hxpad/security) and choose **Report a vulnerability**. Only the maintainer sees the report.

Tell us what you found, the app version, the device and Android version, the HX Stomp's firmware, and the steps to reproduce it. A proof of concept helps, but don't access other people's data or devices to make one.

## What happens next

- You get an answer within a week.
- Once confirmed, the fix goes out in a new release, and the release notes mention it.
- You're credited in the advisory, unless you'd rather stay anonymous.

## Scope

The Android app; what it sends to and reads from the HX Stomp over USB; the bridge that carries that over a local network (`desk bridge`: its pairing, its encryption, what it listens on); the files it opens and writes (presets, `.hlx` files, IRs, NAM captures and backups); the TONE3000 sign-in and downloads; the app's own update from GitHub Releases; its automatic error reports; and the GitHub workflows in this repository.

What the app does on the internet, so you can judge it: it has no account of its own and no tracking. It signs in to TONE3000 in your browser (OAuth with PKCE) only when you ask for a tone from there, and keeps only the tokens. It reads the published version from this repository's Releases and downloads the update from there; Android asks you to confirm every install. The bridge reads its own published version there too, once a day; when you choose Update, a copy installed by `bridge.sh` downloads the new package from the same Releases and checks its SHA-256. A serious error in the app is sent to a topic the maintainer follows, with the error, the screen's name and a small picture of the app's own window, the device, the app's version and the unit's firmware: never a preset, an IR or a setting. On the local network it talks only to a bridge you paired it with, and only when you ask: what the bridge keeps out and what it cannot is in [docs/BRIDGE.md](docs/BRIDGE.md#who-can-do-what).

Out of scope: problems in Android itself, in a phone or tablet maker's software, in the HX Stomp's firmware (Line 6's or a customised one) or in TONE3000's service.
