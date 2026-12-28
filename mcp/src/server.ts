// The MCP side: tools, resources and a prompt over the HXpad app's local API (client.ts). The limits are the app's own
// (AssistantTools.kt): what is written here only tells the assistant about them.

import { readFileSync } from "node:fs";
import { McpServer } from "@modelcontextprotocol/sdk/server/mcp.js";
import { z } from "zod";
import { HxpadClient, HxpadError } from "./client.js";

// the one in package.json (it ships beside dist/), so the two never disagree
export const VERSION: string = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")).version;

const EAR =
  "You cannot hear the unit: never say a preset sounds like a song, artist or recording, or that a tone was matched by ear. " +
  "Say what you set and why, and ask the person to listen.";

const text = (value: unknown) => ({ content: [{ type: "text" as const, text: typeof value === "string" ? value : JSON.stringify(value, null, 2) }] });

// every tool answers a problem as a readable message instead of failing the call
function safe<A>(run: (args: A, signal?: AbortSignal) => Promise<ReturnType<typeof text>>) {
  return async (args: A, extra?: { signal?: AbortSignal }) => {
    try {
      return await run(args, extra?.signal);
    } catch (e) {
      const msg = e instanceof HxpadError ? e.message : `Unexpected error: ${(e as Error).message}`;
      return { ...text(msg), isError: true };
    }
  };
}

const PRESET = z.number().int().min(0).describe("The number of the open preset, as get_preset gave it. The edit is refused if another preset is open by now.");
const POSITION = z.string().regex(/^[ABab][1-8]$/, "A1 to A8, or B1 to B8").describe("A position in the chain: A1 to A8 (upper path), B1 to B8 (lower path).");
const MODEL = z.number().int().describe("A model's model_id, from search_models.");

const READ = { readOnlyHint: true, openWorldHint: false };
const EDIT = { readOnlyHint: false, destructiveHint: false, openWorldHint: false };
const DESTRUCTIVE = { readOnlyHint: false, destructiveHint: true, openWorldHint: false };

export function buildServer(client: HxpadClient): McpServer {
  const server = new McpServer(
    { name: "hxpad", version: VERSION },
    {
      instructions:
        "HXpad is an editor for the Line 6 HX Stomp guitar effects unit. These tools work on the preset that is open in the " +
        "HXpad app on this computer; changes show on its screen and are heard at once, and go into the app's undo. " +
        "First use: call hxpad_connect (the person allows it on HXpad's screen). Read get_preset before editing, and pass its " +
        "preset number to every edit. Nothing is stored in the unit until save_preset, which the person has to allow on the " +
        "app's screen; choosing another preset with unsaved edits also needs their answer there. There are no tools for " +
        "firmware, Global Settings, backups, erasing or moving presets, or importing IRs, on purpose. If get_preset or " +
        "status says demo, it is a made-up unit with no sound: tell the person. " + EAR,
    },
  );

  const tool = (
    name: string,
    title: string,
    description: string,
    inputSchema: Record<string, z.ZodTypeAny>,
    annotations: Record<string, boolean>,
    app: string = name,
  ) =>
    server.registerTool(
      name,
      { title, description, inputSchema, annotations },
      safe(async (args: Record<string, unknown>, signal) => text(await client.tool(app, args, signal))),
    );

  server.registerTool(
    "hxpad_connect",
    {
      title: "Connect to HXpad",
      description:
        "Finds HXpad running on this computer and asks it to let this assistant in. HXpad shows a request with a code: this " +
        "returns at once with the code; tell the person, ask them to check it and tap Allow in HXpad, then call hxpad_status, " +
        "which waits for it. HXpad must be open with ⋮ → AI assistant turned on. A computer allowed before is not asked again.",
      inputSchema: { name: z.string().max(40).optional().describe("How this program is named on HXpad's screen (default: 'AI assistant').") },
      annotations: EDIT,
    },
    safe(async ({ name }: { name?: string }) => {
      const code = await client.connect(name ?? "AI assistant");
      return text(
        code === null
          ? "HXpad already allows this computer: no need to tap anything. Go on."
          : `HXpad now shows a request with the code ${code}: ask the person to check it and tap Allow there. Then call ` +
              "hxpad_status (it waits for the answer).",
      );
    }),
  );

  tool("hxpad_status", "HXpad status", "Whether HXpad has a unit connected (or its demonstration), its firmware, the open preset and whether it has unsaved edits.", {}, READ, "status");

  tool("list_presets", "List presets", "The unit's presets by number and name, and which is open. Read only: presets cannot be erased or moved from here, and only the open one gets a new name, with save_preset.", {}, READ);

  tool(
    "get_preset",
    "Read the open preset",
    "The open preset: the blocks of both paths in order, every value as the unit's screen writes it (shown) with the number " +
      "set_values takes (value, unit, min, max, options), routing (split, mixer, input, output), snapshots, what each " +
      "footswitch, expression pedal and MIDI CC does, and the DSP used.",
    {},
    READ,
  );

  tool(
    "search_models",
    "Search the models",
    "The models this unit's blocks may hold (amps, cabs, effects), by words of the name and by category, with what each costs " +
      "in DSP. Names are the unit's own.",
    {
      query: z.string().max(80).optional().describe("Words that must be in the name or category, e.g. 'tube' or 'plate'."),
      category: z.string().max(30).optional().describe("One category, e.g. amp, cab, distortion, delay, reverb."),
      limit: z.number().int().min(1).max(500).optional().describe("How many at most (default 50)."),
    },
    READ,
  );

  tool("get_model", "A model's knobs", "A model's knobs, with their ranges, choices and default values.", { model_id: MODEL }, READ);

  tool(
    "open_preset",
    "Open a preset",
    "Selects another preset, which the unit then plays. If the open one has unsaved edits, HXpad asks the person on its " +
      "screen to save or drop them, and nothing changes unless they answer (the call waits for them a while). Tell the person " +
      "before calling this when there are unsaved edits.",
    { number: z.number().int().min(0).describe("From list_presets.") },
    EDIT,
  );

  tool(
    "add_block",
    "Add a block",
    "Puts a model in a free position of the open preset. Adding the first block to path B creates the split and the mixer. " +
      "The unit refuses a block that does not fit in its DSP, and the refusal is returned: do not retry the same thing. " +
      "cab_model_id gives an amp its cab (or a cab a second one). Undoable; not saved.",
    { preset: PRESET, block: POSITION, model_id: MODEL, cab_model_id: MODEL.optional().describe("A cab's model_id, for an amp or a cab block.") },
    EDIT,
  );

  tool(
    "replace_block",
    "Change a block's model",
    "Puts another model in a position that holds a block; that block's values are replaced by the new model's starting ones. Undoable; not saved.",
    { preset: PRESET, block: POSITION, model_id: MODEL },
    DESTRUCTIVE,
  );

  tool("remove_block", "Remove a block", "Takes a block out of the open preset. Undoable; not saved.", { preset: PRESET, block: POSITION }, DESTRUCTIVE);

  tool("move_block", "Move a block", "Moves a block to a free position (a taken one is refused). Undoable; not saved.", { preset: PRESET, from: POSITION, to: POSITION }, EDIT);

  tool(
    "set_block_on",
    "Turn a block on or off",
    "Turns a block on or off, in the snapshot that is playing. Undoable; not saved.",
    { preset: PRESET, block: POSITION, on: z.boolean() },
    EDIT,
  );

  tool(
    "set_values",
    "Set values",
    "Sets knobs of one block, or of the input, output, split or mixer, in one undoable step. Give numbers in the units " +
      "get_preset shows (a percentage 0 to 100, a time in milliseconds, a frequency in hertz), a choice by its name, on/off " +
      "as true or false. If one value does not fit, none is set. A value the snapshots change is set for the snapshot that " +
      "is playing. Not saved.",
    {
      preset: PRESET,
      block: z.string().max(10).describe("A position (A1…B8), or input, output, split or mixer."),
      part: z.enum(["block", "cab"]).optional().describe("cab: the cab of an amp, or the second of a pair."),
      values: z.record(z.string(), z.union([z.number(), z.boolean(), z.string()])).describe('By knob name (or "#2"), e.g. {"Drive": 4.5, "Level": -3}.'),
    },
    EDIT,
  );

  tool(
    "choose_snapshot",
    "Choose a snapshot",
    "Changes which snapshot of the open preset is playing. It is not an undo step: choose the previous one to go back.",
    { preset: PRESET, snapshot: z.number().int().min(1).max(9) },
    EDIT,
  );

  tool("undo", "Undo", "Takes back the last step in the open preset, whether it was made here, in the app or on the unit. Say so to the person.", { preset: PRESET }, EDIT);

  tool("redo", "Redo", "Brings back the step undo took away.", { preset: PRESET }, EDIT);

  tool(
    "save_preset",
    "Save the preset",
    "Stores the open preset in its own slot, replacing what was stored there; it cannot be undone. HXpad asks the person on " +
      "its screen every time, and the call waits for their answer. Call it only when the person asked to save.",
    { preset: PRESET, name: z.string().min(1).max(16).optional().describe("Save under this name (plain characters). Without it, the name stays.") },
    DESTRUCTIVE,
  );

  // ---------- resources ----------

  const resource = (name: string, uri: string, title: string, app: string) =>
    server.registerResource(name, uri, { title, mimeType: "application/json" }, async (u) => ({
      contents: [{ uri: u.href, mimeType: "application/json", text: JSON.stringify(await client.tool(app), null, 2) }],
    }));

  resource("preset", "hxpad://preset", "The open preset", "get_preset");
  resource("presets", "hxpad://presets", "The unit's presets", "list_presets");

  // ---------- prompts ----------

  server.registerPrompt(
    "build_tone",
    {
      title: "Build a tone",
      description: "Builds a sound in the open preset from a description, step by step.",
      argsSchema: { sound: z.string().describe("The sound you want: style, song, instrument, pickups, where it plays.") },
    },
    ({ sound }) => ({
      messages: [{
        role: "user",
        content: {
          type: "text",
          text:
            `Build this sound in HXpad's open preset: ${sound}. Read get_preset first, tell me what is there and what you plan ` +
            "to change, then use search_models and the edit tools. Watch the DSP. Do not save unless I ask. " + EAR,
        },
      }],
    }),
  );

  return server;
}
