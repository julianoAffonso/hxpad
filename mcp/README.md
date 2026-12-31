# HXpad MCP

**English** · [Português (Brasil)](README.pt-BR.md)

[![npm](https://img.shields.io/npm/v/hxpad-mcp)](https://www.npmjs.com/package/hxpad-mcp)

Lets AI assistants use your HX Stomp for you, from building a tone to arranging presets, through [HXpad](https://github.com/julianoAffonso/hxpad):
"what does this preset do?", "put a plate reverb after the amp", "less drive on snapshot 2", "I want the guitar tone of the
Eruption solo".
It's a [Model Context Protocol](https://modelcontextprotocol.io) server that talks to the HXpad app running on the same
computer. Changes to the open preset show on HXpad's screen at once, you hear them, and nearly all are in the app's own Undo.

Works with Claude Code, Claude Desktop and any assistant that runs local MCP servers (Cursor, VS Code with Copilot,
Windsurf, Gemini CLI, OpenAI Codex CLI…).

HXpad is an independent project, not affiliated with, endorsed by or supported by Line 6 or Yamaha Guitar Group.
Line 6 and HX Stomp are their trademarks, named here only to say what HXpad works with.

## What it needs

- [**HXpad for computers**](https://hxpad.app.br/download/) (Mac, Windows or Linux), a version that has **⋮ → AI assistant**,
  open. Use the newest one: an older HXpad asks on its own screen, and has fewer tools. The Android app does not have it yet. [The help has the same steps](https://hxpad.app.br/help/#computer-assistant).
- Nothing else for the Claude app on your computer. The other assistants need [Node.js](https://nodejs.org) 20 or newer.
- An HX Stomp on that computer, or none: HXpad's demonstration ("Try without an HX Stomp connected") answers too, and says
  it is one.

## What it can do

| Area | Tools |
|---|---|
| Connection | `hxpad_connect` (asks HXpad to let the assistant in), `hxpad_status` |
| Reading | `list_presets`, `get_preset` (blocks of both paths, values as the unit writes them with their ranges, split and mixer, snapshots, footswitches, pedals, MIDI CC, DSP), `search_models`, `get_model` |
| Editing the open preset | `add_block`, `replace_block`, `remove_block`, `move_block`, `set_block_on`, `set_values`, `set_routing`, `set_snapshot_values`, `rename_snapshot`, `choose_snapshot`, `undo`, `redo` |
| Presets and slots | `open_preset`, `save_preset`, `find_empty_slots`, `list_irs` |
| Playing | `set_tempo`, `set_footswitch`, `set_controller` (pedals, MIDI CC), `set_commands` (Command Center) |
| More on the open preset | `edit_blocks` (copy, cab, clear), `edit_snapshot`, `set_paths` |
| Stored presets and IRs | `read_preset`, `arrange_presets`, `arrange_irs` (rename, copy, move, delete) |
| The unit | `get_global_settings`, `set_global_settings`, `set_volume`, `app_control` |
| Files | `export_file` (a preset, all of them, an IR, a backup), `import_preset` |
| A recording as reference | `read_reference` (a file you name), `tone_guide` |
| Holding a footswitch | `get_footswitch_holds`, `set_footswitch_hold` (what holding FS1 to FS5 does, in every preset) |
| IRs and captures of your computer | `list_local_tones` (a folder you name), `import_file` (one you name) |
| TONE3000 | `tone3000_sign_in` (a link and a code for you to sign in with), `search_tones`, `get_tone`, `import_tone` |
| Your answers | `answer_question` (brings your yes or no), `job_status`, `job_cancel` |
| Measuring (Mac, Linux) | `measure_start`, `measure_status`, `measure_stop`: HXpad plays a test signal, or a recording of you playing, through the unit over USB and compares it with the reference; HXpad shows a Stop button |
| Your playing (Mac, Linux) | `list_own_playing`, `record_own_playing`, `own_playing_status`: optional; HXpad records 12 seconds of the clean input, and the knobs are only turned by measurement with it |

The tools from "Playing" to "A recording as reference" come from the app itself: a newer HXpad brings its own, with no new version of this package.

`search_models` tells the real gear each model is based on (or "unknown") and whether it is mono or stereo, so "Marshall",
"Phase 90" or "Echoplex" find them.

Also **resources** (`hxpad://preset`, `hxpad://presets`, `hxpad://guide`: how a tone is built) and a **prompt** (`build_tone`).

TONE3000 is reached with your own sign-in in HXpad; the assistant never sees it: it can only pass on
the link and the code you sign in with. Its text search is literal: search by gear,
not by song. NAM captures need a firmware with NAM slots; on Line 6's own, use an IR and the stock amps.

## What it cannot do

The limits are in the app, not only in this package.

- The assistant edits the open preset without asking; the app's Undo takes nearly all of it back (not the tempo, nor a model's saved default).
- **Nothing is stored in the unit without your yes, given in the conversation.** Every save, import, change of a stored preset or IR
  and change of a setting of the whole unit comes back as a question: the assistant tells you what will be done, where and what is
  lost, and brings your answer to HXpad (`answer_question`). A yes is for that one question alone, only from an assistant on this
  computer, and only while the preset and the unit are as they were. Without an answer nothing is written.
- **The assistants of your user on this computer share one permission:** allowing one allows all that use hxpad-mcp.
- **Your yes reaches HXpad through the assistant.** HXpad cannot see who gave it: allow only a program you trust. Most assistants
  can also ask you before each call; leave that on for `answer_question` if you want a second look.
- **Copies come first.** What a save, an import, a copy over or a delete replaces or erases (a move only what it would lose) is copied into the `replaced` folder of
  HXpad's data before the write; without the copy nothing is written. Ask the assistant to put one back (`list_kept_copies`,
  `restore_kept_copy`), which it asks about like any write. HXpad keeps the last 500, whoever made the change (also ⋮ → Kept copies), and removing the program leaves them. A slot is read again right
  before the write, and one that cannot be read is never written. Undo does not bring these back. Other presets may use an IR you replace.
- Unsaved edits are never dropped without a copy: opening another preset, writing over the open one, restoring or moving keeps them in that same folder first, and the assistant tells you.
- **Global Settings, the volume and what holding a footswitch does** apply to every preset: the question tells the value before and
  after, and what else it reaches. If it changed while you were being asked, it is refused. The hold functions need a customised
  firmware (HXtra).
- **Files of your computer:** it can bring in an IR, a capture or a preset, or have a recording measured, by the path you give in the
  conversation. A recording given by name alone is looked for in Downloads, Desktop, Music and Documents. Files it exports are
  new ones: none is overwritten. It can list a folder only after your yes, until HXpad closes, and then only
  the names and sizes of the IRs, captures and presets in it. The folder and those names go to the AI service you use. Nothing on
  your computer is changed.
- It cannot install firmware or restore a whole backup, and the remote control's pairing code is never given out.
- On a firmware HXpad does not know, nothing is edited.
- The assistant **cannot hear** your unit. Measuring gives it numbers about the difference from your recording, which can
  bring a tone closer; it does not tell that it sounds the same: your ears do that. A measurement starts at once, **with sound**: the
  assistant tells you before. HXpad shows a Stop button, and after it the next one is refused until you have talked about it.
- A reference is read from WAV or AIFF and, on a Mac, also MP3, M4A, AAC and FLAC. The assistant gets numbers and words about it;
  the recording stays on your computer.

## Install

### Claude app: one click

In HXpad on the computer: **⋮ → AI assistant → Install in Claude**. Claude shows its own installation screen: confirm it, then
write **connect to HXpad**. No Node.js, no terminal, no file to edit. The button also turns on **Allow an AI assistant**;
HXpad still asks you to check a code the first time.

It installs this same server as a Claude Desktop extension (`.mcpb`) that comes inside HXpad. An extension installed this way
does not update by itself: when HXpad or the assistant says it is out of date, click the same button and start a new conversation. If the button is not there, your HXpad
is an older one (or a build of your own without the extension): update it, or set it up by hand as below. On Linux, whether
Claude takes the extension has not been confirmed.

### Other assistants

The server is on npm as [`hxpad-mcp`](https://www.npmjs.com/package/hxpad-mcp). You don't run it by hand: your assistant
starts it with the settings below (`npx` downloads it the first time). Run by hand, it just waits: Ctrl+C closes it.
`@latest` makes `npx` look for a newer version each time the assistant starts it, not settle for a copy it already has.

**Claude Code** (HXpad's **Copy the Claude Code command** puts this in the clipboard)

```sh
claude mcp add --scope user hxpad -- npx -y hxpad-mcp@latest
```

**Claude Desktop, by hand** — Settings → Developer → Edit config (`claude_desktop_config.json`):

```json
{ "mcpServers": { "hxpad": { "command": "npx", "args": ["-y", "hxpad-mcp@latest"] } } }
```

**Cursor** (`~/.cursor/mcp.json`) and **Windsurf** (`~/.codeium/windsurf/mcp_config.json`): the same `mcpServers` block.

**VS Code** (`.vscode/mcp.json` in a project, or the user `mcp.json`):

```json
{ "servers": { "hxpad": { "type": "stdio", "command": "npx", "args": ["-y", "hxpad-mcp@latest"] } } }
```

**Gemini CLI** (`~/.gemini/settings.json`): the same `mcpServers` block as Claude Desktop.

**OpenAI Codex CLI** (`~/.codex/config.toml`):

```toml
[mcp_servers.hxpad]
command = "npx"
args = ["-y", "hxpad-mcp@latest"]
```

ChatGPT's own app only connects to remote servers (over the internet), so it can't reach HXpad.

## First use

1. In HXpad on the computer: **⋮ → AI assistant → Allow an AI assistant** (**Install in Claude** turns it on by itself).
2. Ask your assistant to connect to HXpad. HXpad shows a request with a code.
3. If the code matches the one the assistant gave you, tap **Allow**. The key is saved on this computer
   (`~/.config/hxpad-mcp/config.json`, readable only by you); next time it connects without asking. From then on you stay in the conversation.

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
- **It says it is out of date, or that there is no `answer_question`**: hxpad-mcp is older than HXpad. HXpad's **AI assistant** window says so too.
  Claude app: click **Install in Claude** again and start a new conversation. Set up with `npx`: close the assistant program and open it again;
  if it stays, put `hxpad-mcp@latest` where its settings say `hxpad-mcp`.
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
node mcpb.mjs   # wraps the server as the Claude Desktop extension, hxpad.mcpb
npm run test:mcpb   # makes it, opens it and asks its server for the tools
cd .. && ./gradlew :desktop:test --tests '*AssistantEndToEndTest'   # the built package against HXpad's demonstration
```

The tools are in `src/server.ts`, the calls in `src/client.ts`. The app's side, where the limits live, is in
`shared/src/main/kotlin/br/app/hxpad/Assistant.kt` and `AssistantTools.kt`.

## Licence

[GPL-3.0-or-later](https://github.com/julianoAffonso/hxpad/blob/main/LICENSE), as HXpad.
