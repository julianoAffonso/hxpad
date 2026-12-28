# HXpad MCP

**English** · [Português (Brasil)](README.pt-BR.md)

[![npm](https://img.shields.io/npm/v/hxpad-mcp)](https://www.npmjs.com/package/hxpad-mcp)

Lets AI assistants read and edit the open preset of your HX Stomp, and build tones on it, through [HXpad](https://github.com/julianoAffonso/hxpad):
"what does this preset do?", "put a plate reverb after the amp", "less drive on snapshot 2", "I want the guitar tone of the
Eruption solo".
It's a [Model Context Protocol](https://modelcontextprotocol.io) server that talks to the HXpad app running on the same
computer. Changes show on HXpad's screen at once, you hear them, and they are in the app's own Undo.

Works with Claude Code, Claude Desktop and any assistant that runs local MCP servers (Cursor, VS Code with Copilot,
Windsurf, Gemini CLI, OpenAI Codex CLI…).

HXpad is an independent project, not affiliated with, endorsed by or supported by Line 6 or Yamaha Guitar Group.
Line 6 and HX Stomp are their trademarks, named here only to say what HXpad works with.

## What it needs

- [**HXpad for computers**](https://hxpad.app.br/download/) (Mac, Windows or Linux), a version that has **⋮ → AI assistant**,
  open. The tools for holds, for your own files and `tone3000_sign_in` need the newest one: an older HXpad is told to be updated. The Android app does not have it yet. [The help has the same steps](https://hxpad.app.br/help/#computer-assistant).
- [Node.js](https://nodejs.org) 20 or newer.
- An HX Stomp on that computer, or none: HXpad's demonstration ("Try without an HX Stomp connected") answers too, and says
  it is one.

## What it can do

| Area | Tools |
|---|---|
| Connection | `hxpad_connect` (asks HXpad to let the assistant in), `hxpad_status` |
| Reading | `list_presets`, `get_preset` (blocks of both paths, values as the unit writes them with their ranges, split and mixer, snapshots, footswitches, pedals, MIDI CC, DSP), `search_models`, `get_model` |
| Editing the open preset | `add_block`, `replace_block`, `remove_block`, `move_block`, `set_block_on`, `set_values`, `set_routing`, `set_snapshot_values`, `rename_snapshot`, `choose_snapshot`, `undo`, `redo` |
| Presets and slots | `open_preset`, `save_preset`, `find_empty_slots`, `list_irs` |
| Holding a footswitch | `get_footswitch_holds`, `set_footswitch_hold` (what holding FS1 to FS5 does, in every preset) |
| IRs and captures of your computer | `list_local_tones` (a folder you name), `import_file` (one of them, or one you pick in a file window) |
| TONE3000 | `tone3000_sign_in` (a link and a code for you to sign in with), `search_tones`, `get_tone`, `import_tone`, `job_status`, `job_cancel` |
| Measuring (Mac, Linux) | `measure_start`, `measure_status`, `measure_stop`: HXpad plays a test signal through the unit over USB and compares it with a recording **you** choose on its screen |

`search_models` tells the real gear each model is based on (or "unknown") and whether it is mono or stereo, so "Marshall",
"Phase 90" or "Echoplex" find them.

Also **resources** (`hxpad://preset`, `hxpad://presets`, `hxpad://guide`: how a tone is built) and a **prompt** (`build_tone`).

TONE3000 is reached with your own sign-in in HXpad; the assistant never sees it: it can only pass on
the link and the code you sign in with. Its text search is literal: search by gear,
not by song. NAM captures need a firmware with NAM slots; on Line 6's own, use an IR and the stock amps.

## What it cannot do

The limits are in the app, not only in this package.

- Edits go to the open preset only, and each one can be undone.
- Opening another preset with unsaved edits: HXpad asks **you** what to do with them. No answer, nothing changes.
- **Nothing is stored in the unit without you**: every save and every import is asked on HXpad's screen, **where** it goes
  included, with an empty slot suggested.
- A slot that holds something is shown to you (its name, and a preset's blocks) and asked about **a second time**, read again
  right before the write, and copied first into the `replaced` folder of HXpad's data, from where you can import it back.
  Other presets may use an IR you replace. A slot that cannot be read is never written.
- **What holding a footswitch does applies to every preset, so each change is asked on HXpad's screen, every time**, with what it
  is and what it becomes, and what else it reaches. No answer, or Deny, and nothing is written. If it changed while you were
  being asked, it is refused. It is read back from the unit afterwards. Undo does not bring it back. It needs a customised
  firmware (HXtra) that has hold functions. **No other Global Setting can be read or changed.**
- **Files of your computer:** the assistant sees a folder only after you allow it on HXpad's screen, until HXpad closes, and then only
  the names and sizes of its `.wav` and `.nam` files. The folder and those names go to the AI service you use. If you would
  rather it knew nothing, ask it to let you pick: HXpad opens the file window, and the assistant is not told where the file
  is, only the name you store it under (the file's own, unless you change it). Nothing on your computer is changed.
- No firmware, no backup or restore, no deleting or reordering presets or IRs, and the remote control's
  pairing code is never given out.
- On a firmware HXpad does not know, nothing is edited.
- The assistant **cannot hear** your unit. Measuring gives it numbers about the difference from your recording, which can
  bring a tone closer; it does not tell that it sounds the same: your ears do that. You start each measurement, and the
  files stay on your computer.

## Install

The server is on npm as [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp). You don't run it by hand: your assistant
starts it with the settings below (`npx` downloads it the first time). Run by hand, it just waits: Ctrl+C closes it.

**Claude Code**

```sh
claude mcp add hxpad -- npx -y hxpad-mcp
```

**Claude Desktop** — Settings → Developer → Edit config (`claude_desktop_config.json`):

```json
{ "mcpServers": { "hxpad": { "command": "npx", "args": ["-y", "hxpad-mcp"] } } }
```

**Cursor** (`~/.cursor/mcp.json`) and **Windsurf** (`~/.codeium/windsurf/mcp_config.json`): the same `mcpServers` block.

**VS Code** (`.vscode/mcp.json` in a project, or the user `mcp.json`):

```json
{ "servers": { "hxpad": { "type": "stdio", "command": "npx", "args": ["-y", "hxpad-mcp"] } } }
```

**Gemini CLI** (`~/.gemini/settings.json`): the same `mcpServers` block as Claude Desktop.

**OpenAI Codex CLI** (`~/.codex/config.toml`):

```toml
[mcp_servers.hxpad]
command = "npx"
args = ["-y", "hxpad-mcp"]
```

ChatGPT's own app only connects to remote servers (over the internet), so it can't reach HXpad.

## First use

1. In HXpad on the computer: **⋮ → AI assistant → Allow an AI assistant**.
2. Ask your assistant to connect to HXpad. HXpad shows a request with a code.
3. If the code matches the one the assistant gave you, tap **Allow**. The key is saved on this computer
   (`~/.config/hxpad-mcp/config.json`, readable only by you); next time it connects without asking.

HXpad's switch stays as you left it. **Remove all**, in the same window, takes every assistant's access away.

### Settings

| Variable | What for |
|---|---|
| `HXPAD_URL` | HXpad's address, skipping the search. Only `http://127.0.0.1:port` is accepted. |
| `HXPAD_CONFIG` | Another place for the saved key. |

## If it doesn't connect

- **"HXpad wasn't found"**: open HXpad and turn on **⋮ → AI assistant**. It listens on 127.0.0.1, ports 47831 to 47833.
- **The assistant runs in a container, a virtual machine, WSL or over SSH**: it has its own 127.0.0.1 and cannot reach
  HXpad. Run it on the same computer.
- **"Already asking something"**: answer what is on HXpad's screen. After a Deny it takes no new request for a minute.

## Privacy

The connection stays inside your computer. The assistant sees what its tools return (preset names, blocks and values) and
sends that to its AI provider like the rest of your conversation. For tones, HXpad itself talks to TONE3000.

## Development

```sh
git clone https://github.com/julianoAffonso/hxpad.git
cd hxpad/mcp
npm ci
npm test   # builds and runs the tests against a fake app
cd .. && ./gradlew :desktop:test --tests '*AssistantEndToEndTest'   # the built package against HXpad's demonstration
```

The tools are in `src/server.ts`, the calls in `src/client.ts`. The app's side, where the limits live, is in
`shared/src/main/kotlin/br/app/hxpad/Assistant.kt` and `AssistantTools.kt`.

## Licence

[GPL-3.0-or-later](https://github.com/julianoAffonso/hxpad/blob/main/LICENSE), as HXpad.
