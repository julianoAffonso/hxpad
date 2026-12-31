// An hxpad-mcp published before this one (HXPAD_MCP_SERVER: its dist/index.js) against the HXpad of now: somebody whose
// assistant was not updated yet still reads and edits, and nothing is stored without a yes. Run as e2e.mjs is, by
// AssistantEndToEndTest.kt with HXPAD_E2E_SCRIPT=test/older.mjs.
import assert from "node:assert/strict";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { StdioClientTransport } from "@modelcontextprotocol/sdk/client/stdio.js";

const mcp = new Client({ name: "older", version: "1" });
await mcp.connect(new StdioClientTransport({ command: process.execPath, args: [process.env.HXPAD_MCP_SERVER], env: { ...process.env } }));
const call = async (name, args = {}) => { const r = await mcp.callTool({ name, arguments: args }, undefined, { timeout: 20_000 }); return { error: !!r.isError, body: r.content[0].text }; };
const ok = async (name, args) => { const r = await call(name, args); assert.ok(!r.error, `${name}: ${r.body}`); return r.body.startsWith("{") ? JSON.parse(r.body) : r.body; };
const names = (await mcp.listTools()).tools.map((t) => t.name);
assert.match(await ok("hxpad_connect", { name: "older" }), /code \d{4}/);
assert.equal((await ok("hxpad_status")).demo, true);
await ok("list_presets"); await ok("list_irs"); await ok("find_empty_slots", { limit: 2 });
await ok("open_preset", { number: 10 });
const amp = (await ok("search_models", { category: "amp", limit: 1 })).models[0].model_id;
await ok("add_block", { preset: 10, block: "A1", model_id: amp });
const knob = (await ok("get_preset")).path_a[0].values.find((v) => v.min !== undefined && !v.options);
await ok("set_values", { preset: 10, block: "A1", values: { [knob.knob]: knob.max } });
await ok("undo", { preset: 10 });
assert.equal((await ok("get_preset")).path_a[0].values.find((v) => v.knob === knob.knob).value, knob.value);
const before = (await ok("list_presets")).presets[10].name;
const save = await call("save_preset", { preset: 10, name: "Unasked" });
console.log("save says:", save.body.slice(0, 600));
assert.equal((await ok("list_presets")).presets[10].name, before, "nothing is stored before a yes");
await mcp.close();
console.log("older ok", names.length, "tools");
