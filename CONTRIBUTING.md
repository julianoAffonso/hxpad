# Contributing to HXpad

**English** · [Português (Brasil)](CONTRIBUTING.pt-BR.md)

Kotlin and Compose. `core` is the HX Stomp's USB protocol and the preset format (plain Kotlin), `shared` the screens and the
session, `app` the Android app, `desktop` the computer version, `bridge` the code of remote control (and the last version of the HXpad Bridge program) and `desk` a command line that
runs `core` against a unit from a computer. `shared` is compiled by both `app` and `desktop`, and so are its tests; what each
system does its own way is in a `platform` package of the same names.
`./gradlew :app:assembleDebug` builds and `./gradlew :core:test :bridge:test :desktop:test` runs those tests (Java 21; the code is
Java 17 level).
`./gradlew :app:testDebugUnitTest` draws every screen and its windows at the sizes of a phone and of a tablet, each
standing and lying down, with no device and no unit, into `app/build/outputs/pictures`: look at them when you change a
screen, and add yours there when you make one.
Releases are published by GitHub Actions: the app (**Release**) and the computer version (**Desktop packages**).
**Bridge packages** is kept only for the last version of HXpad Bridge. Everyone here follows the [Code of Conduct](CODE_OF_CONDUCT.md). Found a
security problem? See the [security policy](SECURITY.md). Want to translate the app? See
[Translating HXpad](docs/TRANSLATING.md).

## What is covered, and how to see it
[docs/COVERAGE.md](docs/COVERAGE.md) lists every capability of the app with the code that does it, the commands it sends
the unit, the tests that check it and whether it ever ran on a real unit. Bring it up to date in the pull request that
adds or changes a capability.
- **A fake unit** (`core/src/testFixtures/.../FakeUnit.kt`) speaks enough of the protocol for the real session and the
  real view model to run in a test, end to end: `SessionTest` in `core`, `HxViewModelTest` in `app`. Anything that writes
  a whole preset, saves, restores or writes a Global Setting gets its test there, with the answers a unit has been seen to
  give: a refusal, a preset accepted and dropped, a command the firmware does not have. Break the code on purpose once
  and see the test fail.
- **Line coverage**: `./gradlew :core:koverXmlReport :app:koverXmlReportDebug && tools/coverage.py` prints, file by file,
  how many lines the tests ran (`--save FILE` and `--against FILE` compare two runs). It is for finding code that talks to
  the unit and that no test runs, not a number to raise.

## Pull requests
Day-to-day work is on `dev`. Pull requests go to `main`. They pass these checks:
- **Check:** build, unit tests and lint, the release notes (`tools/release_notes.py`) and the translations
  (`tools/translations_check.py`). A pull request that only changes documents skips the build.
- **Privacy:** no session links, credentials or personal data (`tools/privacy-check.sh`). To run it on your own commits
  before they leave your machine, once per clone: `git config core.hooksPath .githooks`.

One request, one thing: what does not touch the app does not wait for it. A change to the documents, the site or the assistant's
server (`mcp/`) gets a branch of its own from `main` and a request of its own. Those build no app (the server's own tests try it
against the program), the site is published when its request is merged, and the server by **Actions → MCP publish**. Two things
stay with the app's request: the help of something new in the app, because the help goes online at the merge, and a change of the
server that needs the app changed too. After such a merge, bring `main` into `dev`.

Each commit that changes something people notice ends with `Release-Note: English sentence · Frase em português`,
short and in the musician's words; one nobody notices ends with `Release-Note: none`. A change to the app is anything
under `app/`, `core/` or `shared/`. When a later commit changes again something an earlier one already described in the same pull
request, it carries `Release-Note-Replaces: <commit>`, and only its own sentence goes into the version. The Check lists
every sentence of the pull request, to read them against what it finally does.

The Check also asks that the help follows the app: rebuild it (`tools/help_pages.py`) when people will notice the change, and
take new screenshots (`tools/screenshots.sh`) when a screen changed. A change that needs neither says `Help: none` or
`Screens: none` in a commit message.

## On a real HX Stomp
The tests run without a unit, and they don't replace one: where you can, check your change on a real HX Stomp and say
in the pull request what you tried and on which firmware (stock or HXtra, and its version). If you have no unit, say so.
- Test on an **empty preset**, and only in its **edit buffer**: never save to the unit during a test. Discard the
  edits at the end, as `tools/smoke.sh` does.
- `tools/unit-check.sh <empty preset>` walks every way the app talks to the unit from a computer with the unit on its
  USB port, by the cable and through the remote control on the loopback, each step read back from the unit, and compares the unit's
  state before and after. It keeps to the same rule: the edit buffer of an empty preset, nothing saved. A command the unit
  refuses ends that part: switch the unit off and on before going on, and never send the refused command again changed.
- What only a person with the unit in hand can check is listed, in order, in
  [docs/DEVICE-CHECKLIST.md](docs/DEVICE-CHECKLIST.md).
- Presets, IRs, captures and backups read from someone's unit are theirs. They **never go into the repository**, not
  even as test data: a test that needs one reads it from a folder outside the repository and is skipped when the folder
  isn't there (`core/build.gradle.kts`, `hxpad.presets`).

## Hotfix
A bug in a published version that people can't wait for (an update that doesn't install, a crash at a gig) doesn't wait
for the work on `dev`:
1. Branch `hotfix/<name>` from `main` (the last release) with only the fix and its test. Its commit carries a
   `Release-Note` that tells people what to do, if anything (it shows in the update window).
2. Open a pull request into `main`. The required checks are **Check** and **Privacy**.
3. Merge it and run **Actions → Release** on `main` with "publish" ticked.
4. Bring `main` back into `dev`, where the same fix is committed too.

A published version with a bug that blocks people (for example, updating from the app) is deleted from Releases, tag
included, so nobody new downloads it, and a pinned issue in both languages explains who is affected and how to get out
of it. The next release counts its notes from the version before, so nobody misses a change.

## Notices on Telegram
The maintainer can get a Telegram message when a release is published or fails, when a check fails on a pull request or
on `main`, on a security alert, and when someone else opens or comments on an issue, pull request or discussion (plus a
daily summary, only when there is news). GitHub doesn't start workflows on security alerts, so those are checked by the
scheduled runs, three times a day, not the moment they happen. To set it up on a fork:
1. In Telegram, talk to `@BotFather`, send `/newbot` and copy the token. Send any message to the new bot.
2. Get your chat id (for example from `https://api.telegram.org/bot<token>/getUpdates`, in `message.chat.id`).
3. In the repository, Settings → Secrets and variables → Actions, add the secrets `TELEGRAM_BOT_TOKEN` and
   `TELEGRAM_CHAT_ID`. Optional: the secret `SECURITY_ALERTS_TOKEN` (a token that can read Dependabot alerts).

Without the secrets the workflow runs and skips. It never checks out or runs code from a pull request; titles and
texts are only data, sent as plain text.
