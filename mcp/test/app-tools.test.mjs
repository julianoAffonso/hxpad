// What the app tells it can do reaches the assistant with no new package.
import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { Client } from "@modelcontextprotocol/sdk/client/index.js";
import { InMemoryTransport } from "@modelcontextprotocol/sdk/inMemory.js";
import { ToolListChangedNotificationSchema } from "@modelcontextprotocol/sdk/types.js";
import { HxpadClient, loadSaved } from "../dist/client.js";
import { openServer } from "../dist/server.js";
import { fakeApp } from "./fake-app.mjs";

const tempo = {
  name: "set_tempo", title: "Set the tempo", description: "Beats per minute.",
  inputSchema: { type: "object", properties: { preset: { type: "integer", minimum: 0, maximum: 999, description: "Which." }, bpm: { type: "number", description: "Beats." },
    list: { type: "array", minItems: 1, maxItems: 4, items: { type: "object", properties: { slot: { type: "integer", minimum: 1, maximum: 9 } }, required: ["slot"], additionalProperties: false } } },
    required: ["preset", "bpm"], additionalProperties: false },
  annotations: { readOnlyHint: false, destructiveHint: true, openWorldHint: false },
};
const erase = { ...tempo, name: "erase_presets" };

async function open(app, saved = {}) {
  const server = await openServer(new HxpadClient(saved, app.url));
  const [a, b] = InMemoryTransport.createLinkedPair();
  await server.connect(a);
  const mcp = new Client({ name: "test", version: "1" });
  let changed = 0;
  mcp.setNotificationHandler(ToolListChangedNotificationSchema, () => { changed++; });
  await mcp.connect(b);
  return { mcp, changes: () => changed, names: async () => (await mcp.listTools()).tools.map((t) => t.name), call: async (name, args = {}) => {
    const r = await mcp.callTool({ name, arguments: args }).catch((e) => ({ isError: true, content: [{ text: e.message }] }));
    return { error: !!r.isError, body: r.content[0].text };
  } };
}

test("one described in a way this package does not know leaves the others in place, and is still reached", async () => {
  process.env.HXPAD_CONFIG = join(mkdtempSync(join(tmpdir(), "hxmcp-")), "config.json");
  const odd = { ...tempo, name: "from_later", inputSchema: { type: "object", properties: { a: { type: "whatever" } } } };
  const app = await fakeApp({ api: 5, told: [null, { ...tempo, name: undefined }, odd, tempo] });
  try {
    const { names, call } = await open(app);
    await call("hxpad_connect");
    assert.equal((await call("hxpad_status")).error, false);
    assert.ok((await names()).includes("set_tempo"));
    assert.ok(!(await names()).includes("from_later"));
    assert.match((await call("hxpad_do", { tool: "from_later", arguments: { a: 1 } })).body, /from_later/);
    // and one that starts beside it does start
    const later = await open(app, await loadSaved());
    assert.ok((await later.names()).includes("set_tempo"));
  } finally { app.server.close(); }
});

test("what the app tells is offered once it lets this computer in, and follows its version", async () => {
  process.env.HXPAD_CONFIG = join(mkdtempSync(join(tmpdir(), "hxmcp-")), "config.json");
  // one that would take the place of a tool of the package, and one with no sound name, are not offered
  const app = await fakeApp({ api: 4, told: [tempo, { ...tempo, name: "save_preset" }, { ...tempo, name: "Bad name" }] });
  try {
    const { names, call, mcp, changes } = await open(app);
    assert.ok(!(await names()).includes("set_tempo"));
    assert.match((await call("hxpad_more")).body, /hxpad_connect/);
    await call("hxpad_connect");
    await call("hxpad_status");
    assert.ok((await names()).includes("set_tempo"));
    assert.ok(changes() > 0);
    const t = (await mcp.listTools()).tools;
    assert.equal(t.filter((x) => x.name === "save_preset").length, 1);
    assert.ok(!t.some((x) => x.name === "Bad name"));
    const shown = t.find((x) => x.name === "set_tempo");
    assert.equal(shown.description, "Beats per minute.");
    assert.equal(shown.annotations.destructiveHint, true);
    assert.deepEqual(shown.inputSchema.required, ["preset", "bpm"]);
    assert.equal(shown.inputSchema.properties.preset.description, "Which.");
    assert.equal(shown.inputSchema.properties.list.items.properties.slot.maximum, 9);

    assert.deepEqual(JSON.parse((await call("set_tempo", { preset: 1, bpm: 120.5, list: [{ slot: 2 }] })).body), { tool: "set_tempo", args: { preset: 1, bpm: 120.5, list: [{ slot: 2 }] } });
    assert.ok((await call("set_tempo", { preset: 1 })).error);
    // for a program that does not look at its list again
    assert.match((await call("hxpad_more")).body, /set_tempo/);
    assert.deepEqual(JSON.parse((await call("hxpad_do", { tool: "set_tempo", arguments: { preset: 1, bpm: 90 } })).body), { tool: "set_tempo", args: { preset: 1, bpm: 90 } });
    assert.match((await call("hxpad_do", { tool: "install_firmware" })).body, /tells of no/);

    app.state.version = "0.1.2"; app.state.told = [erase];
    await call("hxpad_status");
    const now = await names();
    assert.ok(now.includes("erase_presets") && !now.includes("set_tempo"));

    // started anew on a computer already let in, the first list has them
    assert.ok((await (await open(app, await loadSaved())).names()).includes("erase_presets"));
  } finally { app.server.close(); }
});

test("an app from before says it tells of nothing else, and none is a reason in words", async () => {
  process.env.HXPAD_CONFIG = join(mkdtempSync(join(tmpdir(), "hxmcp-")), "config.json");
  const app = await fakeApp({ api: 3 });
  const { call } = await open(app);
  await call("hxpad_connect"); await call("hxpad_status");
  assert.match((await call("hxpad_more")).body, /nothing else/);
  await new Promise((ok) => { app.server.closeAllConnections(); app.server.close(ok); });
  const gone = await call("hxpad_more");
  assert.ok(gone.error); assert.match(gone.body, /wasn't found/);
});
