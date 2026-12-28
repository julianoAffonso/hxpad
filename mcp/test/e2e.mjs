// End to end: the server as npm ships it (dist/index.js, over stdio) against a running HXpad in its demonstration.
// Run by the app's own test (desktop's AssistantEndToEndTest.kt), which plays the person: it allows the program in, allows
// the first save and denies the second. By hand, with HXpad open in the demonstration: node test/e2e.mjs, and answer.
import assert from "node:assert/strict";
import { fileURLToPath } from "node:url";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";

assert.ok(process.env.HXPAD_CONFIG, "set HXPAD_CONFIG to a throwaway file");
const mcp = new Client({ name: "e2e", version: "1" });
await mcp.connect(new StdioClientTransport({
  command: process.execPath,
  args: [fileURLToPath(new URL("../dist/index.js", import.meta.url))],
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

assert.match((await ok("hxpad_connect", { name: "e2e" })), /code \d{4}/);
const status = await ok("hxpad_status");
assert.equal(status.demo, true);
assert.match(status.note, /demonstration/);
const presets = await ok("list_presets");
assert.equal(presets.open, 0);
await ok("open_preset", { number: 1 });
let p = await ok("get_preset");
assert.equal(p.preset.number, 1);
assert.equal(p.path_a.length, 0);

const amps = await ok("search_models", { category: "amp", limit: 3 });
const delays = await ok("search_models", { category: "delay", limit: 2 });
const cabs = await ok("search_models", { category: "cab_ir_interp", limit: 1 });
const model = await ok("get_model", { model_id: delays.models[0].model_id });
assert.ok(model.knobs.length > 0);
await ok("add_block", { preset: 1, block: "A1", model_id: amps.models[0].model_id, cab_model_id: cabs.models[0].model_id });
await ok("add_block", { preset: 1, block: "A3", model_id: delays.models[0].model_id });
await ok("replace_block", { preset: 1, block: "A3", model_id: delays.models[1].model_id });
await ok("move_block", { preset: 1, from: "A3", to: "A4" });
await ok("set_block_on", { preset: 1, block: "A4", on: false });
p = await ok("get_preset");
assert.deepEqual(p.path_a.map((b) => [b.block, b.on]), [["A1", true], ["A4", false]]);
assert.ok(p.path_a[0].cab);
const knob = p.path_a[0].values.find((v) => v.min !== undefined && !v.options);
await ok("set_values", { preset: 1, block: "A1", values: { [knob.knob]: knob.max } });
p = await ok("get_preset");
assert.equal(p.path_a[0].values.find((v) => v.knob === knob.knob).value, knob.max);
await ok("undo", { preset: 1 });
assert.equal((await ok("get_preset")).path_a[0].values.find((v) => v.knob === knob.knob).value, knob.value);
await ok("redo", { preset: 1 });
await ok("choose_snapshot", { preset: 1, snapshot: 2 });
await ok("remove_block", { preset: 1, block: "A4" });
assert.equal((await ok("get_preset")).path_a.length, 1);

assert.equal((await ok("save_preset", { preset: 1, name: "From e2e" })).saved, true);
assert.equal((await ok("list_presets")).presets[1].name, "From e2e");
await ok("set_block_on", { preset: 1, block: "A1", on: false });
const denied = await call("save_preset", { preset: 1 });
assert.ok(denied.error);
assert.match(denied.body, /did not allow/);
const wrong = await call("set_block_on", { preset: 0, block: "A1", on: true });
assert.match(wrong.body, /open preset is now 001/);

await mcp.close();
console.log("e2e ok");
