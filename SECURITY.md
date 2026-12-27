# Security policy

**English** · [Português (Brasil)](SECURITY.pt-BR.md)

## Supported versions

Only the latest version of each program on [GitHub Releases](https://github.com/julianoAffonso/hxpad/releases) gets fixes: the Android app, HXpad for computers and HXpad Bridge. Each tells you when a new version is out.

## Reporting a vulnerability

Please don't open a public issue for a security problem.

Report it privately on GitHub: open the [Security tab](https://github.com/julianoAffonso/hxpad/security) and choose **Report a vulnerability**. Only the maintainer sees the report.

Tell us what you found, the HXpad or Bridge version, the device and its system version, the HX Stomp's firmware, and the steps to reproduce it. A proof of concept helps, but don't access other people's data or devices to make one.

## What happens next

- You get an answer within a week.
- Once confirmed, the fix goes out in a new release, and the release notes mention it.
- You're credited in the advisory, unless you'd rather stay anonymous.

## Scope

The Android app and HXpad for computers; what they send to and read from the HX Stomp over USB; the bridge that carries that over a local network (the Bridge program, Remote control in the computer version and `desk bridge`: pairing, encryption, what it listens on); the files they open and write (presets, `.hlx` files, IRs, NAM captures and backups); the TONE3000 sign-in and downloads; their own updates from GitHub Releases; on Windows, Prepare Windows, which asks for an administrator; the automatic error reports; and the GitHub workflows in this repository.

What HXpad does on the internet, so you can judge it: it has no account of its own and no tracking. It signs in to TONE3000 in your browser (OAuth with PKCE) only when you ask for a tone from there, and keeps only the tokens. It reads the published version from this repository's Releases and downloads updates from there. On Android, Android asks you to confirm every install. The computer program and a Bridge installed by `bridge.sh` check the package's SHA-256 before they put it in place (a `.deb` copy only tells you of the new version). A serious error is sent to a topic the maintainer follows, with the error, the screen's name and a small picture of HXpad's own window, the device or computer system, the version and the unit's firmware: never a preset, an IR or a setting as a file. On the local network HXpad talks only to a bridge you paired it with, or, with Remote control on, to devices that have your pairing code: what the bridge keeps out and what it cannot is in [docs/BRIDGE.md](docs/BRIDGE.md#who-can-do-what).

Out of scope: problems in Android, macOS, Windows or Linux themselves, in a device maker's software, in the HX Stomp's firmware (Line 6's or a customised one) or in TONE3000's service.
