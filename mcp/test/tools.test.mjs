// A real MCP client calls the tools; the fake app answers like HXpad does.
import { test, before, after } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { HxpadClient } from "../dist/client.js";
import { buildServer } from "../dist/server.js";
import { fakeApp } from "./fake-app.mjs";

let app, mcp;
const call = async (name, args = {}) => {
  const r = await mcp.callTool({ name, arguments: args });
  const body = r.content[0].text;
  return { error: !!r.isError, body, json: (() => { try { return JSON.parse(body); } catch { return body; } })() };
};

before(async () => {
  process.env.HXPAD_CONFIG = join(mkdtempSync(join(tmpdir(), "hxmcp-")), "config.json");
  app = await fakeApp();
  const server = buildServer(new HxpadClient({}, app.url));
  const [a, b] = InMemoryTransport.createLinkedPair();
  await server.connect(a);
  mcp = new Client({ name: "test", version: "1" });
  await mcp.connect(b);
});
after(() => app.server.close());

test("lists every tool, with what changes or destroys marked", async () => {
  const { tools } = await mcp.listTools();
  assert.deepEqual(tools.map((t) => t.name).sort(), [
    "add_block", "answer_question", "choose_snapshot", "find_empty_slots", "get_footswitch_holds", "get_model", "get_preset", "get_tone", "hxpad_connect", "hxpad_do", "hxpad_more", "hxpad_status", "import_file", "import_tone", "job_cancel", "job_status", "list_irs", "list_local_tones", "list_presets", "measure_start", "measure_status", "measure_stop", "move_block", "open_preset", "redo", "remove_block", "rename_snapshot", "replace_block", "save_preset", "search_models", "search_tones", "set_block_on", "set_footswitch_hold", "set_routing", "set_snapshot_values", "set_values", "tone3000_sign_in", "undo",
  ]);
  const hint = (n) => tools.find((t) => t.name === n).annotations;
  for (const n of ["hxpad_status", "list_presets", "get_preset", "search_models", "get_model", "get_footswitch_holds", "list_local_tones"]) assert.equal(hint(n).readOnlyHint, true, n);
  for (const n of ["save_preset", "answer_question", "remove_block", "replace_block", "import_tone", "import_file", "set_footswitch_hold"]) assert.equal(hint(n).destructiveHint, true, n);
  for (const n of ["add_block", "set_values", "undo", "set_routing", "set_snapshot_values", "job_cancel"]) assert.equal(hint(n).destructiveHint, false, n);
  assert.match(mcp.getInstructions(), /cannot hear/);
  assert.match(tools.find((t) => t.name === "save_preset").description, /question for the person/);
  assert.match(tools.find((t) => t.name === "set_footswitch_hold").description, /ALL presets[^]*question for the person, every time/);
  assert.match(mcp.getInstructions(), /you never answer for them/);
});

test("before being allowed, a call says what to do", async () => {
  const r = await call("get_preset");
  assert.equal(r.error, true);
  assert.match(r.body, /hxpad_connect/);
});

test("connect gives the code, and then the tools reach the app with their arguments", async () => {
  assert.match((await call("hxpad_connect")).body, /4821/);
  assert.equal((await call("hxpad_status")).json.tool, "status");
  const set = await call("set_values", { preset: 3, block: "A1", values: { Drive: 5 } });
  assert.deepEqual(set.json, { tool: "set_values", args: { preset: 3, block: "A1", values: { Drive: 5 } } });
  assert.match((await call("hxpad_connect")).body, /already allows/);
});

test("a hold, a folder and a file go to the app as they were asked", async () => {
  assert.deepEqual((await call("set_footswitch_hold", { footswitch: 2, function: "Preset down" })).json, { tool: "set_footswitch_hold", args: { footswitch: 2, function: "Preset down" } });
  assert.equal((await call("get_footswitch_holds")).json.tool, "get_footswitch_holds");
  assert.deepEqual((await call("import_file", { preset: 1, block: "A1", path: "~/a.wav" })).json.args, { preset: 1, block: "A1", path: "~/a.wav" });
  assert.equal((await call("import_file", { preset: 1, block: "A1" })).error, true);
  assert.deepEqual((await call("answer_question", { job: "a", question_id: "b", yes: true })).json.args, { job: "a", question_id: "b", yes: true });
  assert.deepEqual((await call("list_local_tones", { folder: "~/IRs", kind: "ir" })).json.args, { folder: "~/IRs", kind: "ir" });
  assert.equal((await call("tone3000_sign_in")).json.tool, "tone3000_sign_in");
});

test("the app's refusal comes back as an error with its reason", async () => {
  const r = await call("remove_block", { preset: 0, block: "A3" });
  assert.equal(r.error, true);
  assert.match(r.body, /no block at A3/);
});

test("arguments that make no sense stop before the app", async () => {
  const before = app.seen.length;
  for (const [name, args] of [["add_block", { preset: 0, block: "C1", model_id: 1 }], ["set_block_on", { block: "A1", on: true }], ["save_preset", { preset: 0, name: "x".repeat(65) }],
    ["import_tone", { preset: 0, block: "A1", tone: "1", model: "2", slot: 129 }], ["search_tones", { kind: "wav", text: "x" }], ["set_footswitch_hold", { footswitch: 6, function: "Tuner" }], ["set_footswitch_hold", { footswitch: 1 }], ["list_local_tones", {}]]) {
    const r = await mcp.callTool({ name, arguments: args }).catch((e) => ({ isError: true, e }));
    assert.equal(r.isError, true, name);
  }
  assert.equal(app.seen.length, before);
});

test("resources and the prompt", async () => {
  const r = await mcp.readResource({ uri: "hxpad://preset" });
  assert.equal(JSON.parse(r.contents[0].text).tool, "get_preset");
  const { prompts } = await mcp.listPrompts();
  assert.deepEqual(prompts.map((p) => p.name), ["build_tone"]);
  const guide = (await mcp.readResource({ uri: "hxpad://guide" })).contents[0].text;
  for (const said of [guide, mcp.getInstructions()]) assert.match(said.replace(/\s+/g, " "), /naming a song.*does not tell the instrument, and assuming one is not asking/);
  // a cabinet: what the person has, then TONE3000, then what to look for; the stock cab meanwhile
  assert.match(guide.replace(/\s+/g, " "), /What they have: read list_irs.*list_local_tones.*b\. TONE3000: .*NAM capture.*get or buy one.*never buy for them.*stock cab/);
  // the guitar and the pickup are asked first: in the guide, and in what every program is given without asking for it
  for (const said of [guide, mcp.getInstructions()]) assert.match(said.replace(/\s+/g, " "), /before any edit.{0,60}what the.{0,20}not said.*what they play.{0,60}acoustic guitar or bass, and its make and model.*specific.*yourself.*what they want.*where it will be heard/);
  for (const said of [/-18 dB/, /at most 2 amps/, /NAM A2 Lite/, /never that it matches/, /strangers/, /never invent/]) assert.match(guide, said);
  const prompt = await mcp.getPrompt({ name: "build_tone", arguments: { sound: "Eruption" } });
  assert.ok(prompt.messages[0].content.text.includes(guide));
});
