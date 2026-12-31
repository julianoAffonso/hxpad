// End to end: the server as npm ships it (dist/index.js, over stdio) against a running HXpad in its demonstration.
// Run by the app's own test (desktop's AssistantEndToEndTest.kt), which lets the program in on HXpad's screen, against a TONE3000
// of its own (HXPAD_E2E_TONES says it is there). Every other question comes back to this script, which answers it as the person would
// in the conversation. By hand, with HXpad open in the demonstration: node test/e2e.mjs, and allow it.
import assert from "node:assert/strict";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { fileURLToPath } from "node:url";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";

assert.ok(process.env.HXPAD_CONFIG, "set HXPAD_CONFIG to a throwaway file");
const mcp = new Client({ name: "e2e", version: "1" });
await mcp.connect(new StdioClientTransport({
  command: process.execPath,
  args: [process.env.HXPAD_MCP_SERVER || fileURLToPath(new URL("../dist/index.js", import.meta.url))],   // or the one in the Claude extension, opened
  env: { ...process.env },
}));

const call = async (name, args = {}) => {
  const r = await mcp.callTool({ name, arguments: args });
  const body = r.content[0].text;
  return { error: !!r.isError, body, json: r.isError ? undefined : JSON.parse(body.startsWith("{") ? body : JSON.stringify(body)) };
};
const ok = async (name, args) => {
  const r = await call(name, args);
  assert.ok(!r.error, `${name}: ${r.body}`);
  return r.json;
};
/** Asks for something the person has to agree to, looks at the question, and brings their answer back. */
const asked = async (name, args, look, yes = true) => {
  const q = await ok(name, args);
  assert.equal(q.state, "waiting_for_person", JSON.stringify(q));
  look(q.question);
  return call("answer_question", { job: q.job, question_id: q.question_id, yes });
};

assert.match((await ok("hxpad_connect", { name: "e2e" })), /code \d{4}/);
const status = await ok("hxpad_status");
assert.equal(status.demo, true);
assert.match(status.note, /demonstration/);
const presets = await ok("list_presets");
assert.equal(presets.open, 0);
await ok("open_preset", { number: 10 });
let p = await ok("get_preset");
assert.equal(p.preset.number, 10);
assert.equal(p.path_a.length, 0);

const amps = await ok("search_models", { category: "amp", limit: 3 });
const delays = await ok("search_models", { category: "delay", limit: 2 });
const cabs = await ok("search_models", { category: "cab_ir_interp", limit: 1 });
const model = await ok("get_model", { model_id: delays.models[0].model_id });
assert.ok(model.knobs.length > 0);
await ok("add_block", { preset: 10, block: "A1", model_id: amps.models[0].model_id, cab_model_id: cabs.models[0].model_id });
await ok("add_block", { preset: 10, block: "A3", model_id: delays.models[0].model_id });
await ok("replace_block", { preset: 10, block: "A3", model_id: delays.models[1].model_id });
await ok("move_block", { preset: 10, from: "A3", to: "A4" });
await ok("set_block_on", { preset: 10, block: "A4", on: false });
p = await ok("get_preset");
assert.deepEqual(p.path_a.map((b) => [b.block, b.on]), [["A1", true], ["A4", false]]);
assert.ok(p.path_a[0].cab);
const knob = p.path_a[0].values.find((v) => v.min !== undefined && !v.options);
await ok("set_values", { preset: 10, block: "A1", values: { [knob.knob]: knob.max } });
p = await ok("get_preset");
assert.equal(p.path_a[0].values.find((v) => v.knob === knob.knob).value, knob.max);
await ok("undo", { preset: 10 });
assert.equal((await ok("get_preset")).path_a[0].values.find((v) => v.knob === knob.knob).value, knob.value);
await ok("redo", { preset: 10 });
await ok("choose_snapshot", { preset: 10, snapshot: 2 });
await ok("remove_block", { preset: 10, block: "A4" });
assert.equal((await ok("get_preset")).path_a.length, 1);

const first = await asked("save_preset", { preset: 10, name: "From e2e" }, (q) => assert.deepEqual([q.into_slot, q.under_the_name], [10, "From e2e"]));
assert.equal(first.json.saved, true, first.body);
assert.equal((await ok("list_presets")).presets[10].name, "From e2e");
await ok("set_block_on", { preset: 10, block: "A1", on: false });
const denied = await asked("save_preset", { preset: 10 }, (q) => assert.match(q.lost, /before these edits/), false);
assert.equal(denied.json.state, "not_done"); assert.match(denied.json.message, /did not say yes/);
const wrong = await call("set_block_on", { preset: 0, block: "A1", on: true });
assert.match(wrong.body, /open preset is now 010/);

// the demonstration plays Line 6's firmware, which has no holds
assert.match((await call("get_footswitch_holds")).body, /no hold functions/);

// "I want the guitar tone of the Eruption solo": what an assistant would do with it, in the order the guide says.
if (process.env.HXPAD_E2E_TONES) {
  const guide = (await mcp.readResource({ uri: "hxpad://guide" })).contents[0].text;
  assert.match(guide, /-18 dB/);
  const limits = (await ok("hxpad_status")).limits;
  assert.deepEqual([limits.dsp_percent, limits.max_blocks, limits.max_amps, limits.nam_blocks_per_preset], [90, 8, 2, 0]);
  const find = async (query, category, name) => {
    const found = (await ok("search_models", { query, category })).models;
    const m = found.find((x) => x.name === name);
    assert.ok(m, `${query}: ${found.map((x) => x.name)}`);
    return m;
  };
  const amp = await find("marshall super lead", "amp", "Brit Plexi Brt");
  const phaser = await find("phase 90", "modulation", "Script Mod Phase");
  const echo = await find("echoplex", "delay", "Transistor Tape");
  const ir = (await ok("search_models", { category: "ir" })).models.find((m) => m.name === "IR" && m.channels === "mono");
  assert.equal(echo.gear, "Maestro Echoplex EP-3");

  const none = await ok("search_tones", { kind: "ir", text: "eruption" });
  assert.equal(none.found, 0);
  assert.match(none.hint, /not by song/);
  const tones = await ok("search_tones", { kind: "ir", text: "Greenback" });
  const tone = await ok("get_tone", { id: tones.tones[0].id });
  assert.equal(tone.license, "t3k");

  const open = (await ok("get_preset")).preset.number;
  for (const b of (await ok("get_preset")).path_a) await ok("remove_block", { preset: open, block: b.block });
  await ok("add_block", { preset: open, block: "A1", model_id: phaser.model_id });
  await ok("add_block", { preset: open, block: "A2", model_id: amp.model_id });
  await ok("add_block", { preset: open, block: "A3", model_id: ir.model_id });
  await ok("add_block", { preset: open, block: "A4", model_id: echo.model_id });
  assert.equal((await ok("get_preset")).path_a[2].values.find((v) => v.name === "Level").value, -18);

  const imported = (await asked("import_tone", { preset: open, block: "A3", tone: tone.id, model: tone.models[0].id }, (q) => assert.equal(q.licence, "t3k"))).json;
  assert.equal(imported.state, "done");
  assert.equal(imported.block_plays_it, true);
  assert.equal((await ok("list_irs")).used.find((u) => u.slot === imported.slot).name, imported.name);

  // from a folder of this computer: a .wav of one sample, 32-bit float at 48 kHz
  const irs = mkdtempSync(join(tmpdir(), "hxirs-"));
  try {
    const wav = Buffer.alloc(48);
    wav.write("RIFF", 0); wav.writeInt32LE(40, 4); wav.write("WAVEfmt ", 8); wav.writeInt32LE(16, 16); wav.writeInt16LE(3, 20); wav.writeInt16LE(1, 22);
    wav.writeInt32LE(48000, 24); wav.writeInt32LE(192000, 28); wav.writeInt16LE(4, 32); wav.writeInt16LE(32, 34); wav.write("data", 36); wav.writeInt32LE(4, 40); wav.writeFloatLE(0.5, 44);
    writeFileSync(join(irs, "Cab one.wav"), wav); writeFileSync(join(irs, "notes.txt"), "x");
    const local = (await asked("list_local_tones", { folder: irs }, (q) => assert.match(q.folder, /hxirs-/))).json;
    assert.deepEqual(local.files.map((f) => f.file), ["Cab one.wav"]);
    const own = (await asked("import_file", { preset: open, block: "A3", path: `${local.folder}/${local.files[0].file}` }, (q) => assert.match(q.file, /Cab one/))).json;
    assert.equal(own.name, "Cab one"); assert.equal(own.block_plays_it, true);
    assert.ok((await call("import_file", { preset: open, block: "A3" })).error);
    await ok("set_values", { preset: open, block: "A3", values: { "IR Select": imported.slot } });
  } finally { rmSync(irs, { recursive: true }); }
  assert.equal((await ok("get_preset")).path_a[2].values.find((v) => v.name === "IR Select").ir, imported.name);

  const drive = (await ok("get_preset")).path_a[1].values.find((v) => v.name === "Drive");
  await ok("set_snapshot_values", { preset: open, block: "A2", knob: "Drive", values: { 1: drive.min, 2: drive.max } });
  await ok("rename_snapshot", { preset: open, snapshot: 1, name: "Rhythm" });
  await ok("rename_snapshot", { preset: open, snapshot: 2, name: "Solo" });

  const empty = await ok("find_empty_slots", { limit: 3 });
  assert.ok(empty.empty_preset_slots.length > 0);
  const saved = (await asked("save_preset", { preset: open, name: "Eruption" }, (q) => assert.equal(q.that_slot, "is empty"))).json;
  assert.equal(saved.saved, true);
  assert.equal(saved.preset, empty.empty_preset_slots[0].number, "an empty slot, not the one that holds another preset");
  assert.equal((await ok("list_presets")).presets[10].name, "From e2e");
  assert.equal((await ok("list_presets")).presets[saved.preset].name, "Eruption");
}

await mcp.close();
console.log("e2e ok");
