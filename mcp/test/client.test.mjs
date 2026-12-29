// The client against the fake app: the key, pairing and addresses.
import { test } from "node:test";
import assert from "node:assert/strict";
import { mkdtempSync, writeFileSync, statSync, readFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { HxpadClient, HxpadError, localAddress, save } from "../dist/client.js";
import { fakeApp } from "./fake-app.mjs";

process.env.HXPAD_CONFIG = join(mkdtempSync(join(tmpdir(), "hxmcp-c-")), "config.json");

test("connecting returns the app's code, saves the key, and is not asked again", async () => {
  const app = await fakeApp();
  try {
    const c = new HxpadClient({}, app.url);
    assert.equal(await c.connect("test"), "4821");
    assert.equal(await c.connect("test"), "4821", "a second call is the same request");
    assert.deepEqual(await c.tool("status"), { tool: "status", args: {} });   // waits for Allow
    assert.equal(JSON.parse(readFileSync(process.env.HXPAD_CONFIG, "utf8")).key, "k123");
    assert.equal(await c.connect("test"), null, "allowed already");
  } finally { app.server.close(); }
});

test("a denied request is told in words", async () => {
  const app = await fakeApp({ approve: false });
  try {
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    await assert.rejects(c.tool("status"), (e) => e instanceof HxpadError && /denied/.test(e.message));
  } finally { app.server.close(); }
});

test("a denial that came before the next call is still told, once", async () => {
  const app = await fakeApp({ approve: false });
  try {
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    while (c.pending) await new Promise((ok) => setTimeout(ok, 20));
    await assert.rejects(c.tool("status"), /denied/);
    await assert.rejects(c.tool("status"), /isn't allowed/);
  } finally { app.server.close(); }
});

test("the key another assistant was given meanwhile is used, with nobody asked again", async () => {
  const app = await fakeApp();
  try {
    await save({});
    const first = new HxpadClient({}, app.url), second = new HxpadClient({}, app.url);
    await assert.rejects(second.tool("status"), /isn't allowed/);
    await first.connect("one"); await first.tool("status");
    assert.deepEqual(await second.tool("status"), { tool: "status", args: {} });
    assert.equal(app.seen.filter((r) => r.path === "/api/pair" && r.method === "POST").length, 1);
  } finally { app.server.close(); }
});

test("an app already asking something says so", async () => {
  const app = await fakeApp({ busy: true });
  try {
    await assert.rejects(new HxpadClient({}, app.url).connect("test"), (e) => e.status === 429 && /already asking/.test(e.message));
  } finally { app.server.close(); }
});

test("the key is never sent to a program that cannot prove it gave it", async () => {
  const app = await fakeApp({ impostor: true });
  try {
    const c = new HxpadClient({ client: "c1", key: "secret-key" }, app.url);
    await assert.rejects(c.tool("status"), /isn't allowed/);
    assert.ok(app.seen.every((r) => !r.headers.authorization), "the key went out");
    assert.ok(!JSON.stringify(app.seen).includes("secret-key"));
  } finally { app.server.close(); }
});

test("only an address on this computer is taken", () => {
  assert.equal(localAddress("http://127.0.0.1:5000/x"), "http://127.0.0.1:5000");
  assert.equal(localAddress("http://localhost:5000"), "http://localhost:5000");
  for (const bad of ["http://192.168.0.10:47831", "https://127.0.0.1:1", "http://127.0.0.1.evil.example:1", "nonsense"]) {
    assert.throws(() => localAddress(bad), HxpadError, bad);
  }
});

test("with nothing there, the person is told how to turn it on", async () => {
  const app = await fakeApp();
  const url = app.url;
  await new Promise((ok) => app.server.close(ok));
  await assert.rejects(new HxpadClient({}, url).tool("status"), /AI assistant/);
});

test("the saved key is readable only by this user, even in a file that already existed", async () => {
  const file = join(mkdtempSync(join(tmpdir(), "hxmcp-k-")), "config.json");
  writeFileSync(file, "{}", { mode: 0o644 });
  const before = process.env.HXPAD_CONFIG;
  process.env.HXPAD_CONFIG = file;
  try {
    await save({ client: "c", key: "k" });
    if (process.platform !== "win32") assert.equal(statSync(file).mode & 0o777, 0o600);
  } finally { process.env.HXPAD_CONFIG = before; }
});

test("an app too old to choose where to save is not asked to", async () => {
  const app = await fakeApp({ api: 1 });
  try {
    await save({});
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    await assert.rejects(c.tool("save_preset", { preset: 1, slot: 4 }), /older than hxpad-mcp/);
    assert.ok(app.seen.every((r) => r.path !== "/api/tool/save_preset"), "it went out");
    assert.deepEqual(await c.tool("save_preset", { preset: 1 }), { tool: "save_preset", args: { preset: 1 } });
  } finally { app.server.close(); }
});

test("an app without the newest tools is told to be updated, and asked nothing", async () => {
  const app = await fakeApp({ api: 2 });
  try {
    await save({});
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    for (const name of ["get_footswitch_holds", "set_footswitch_hold", "tone3000_sign_in", "list_local_tones", "import_file"]) await assert.rejects(c.tool(name), /update HXpad/, name);
    assert.ok(app.seen.every((r) => !r.path.startsWith("/api/tool/")), "it went out");
    assert.equal((await c.tool("get_preset")).tool, "get_preset");
    await assert.rejects(c.tool("answer_question", { yes: true }), /asks on its own screen/);
  } finally { app.server.close(); }
});

test("every call tells the app the package's version", async () => {
  const app = await fakeApp();
  try {
    await save({});
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    await c.tool("status");
    const version = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")).version;
    assert.ok(app.seen.length >= 4, "hello, pairing and the tool");
    for (const r of app.seen) assert.equal(r.headers["x-hxpad-package"], version, `${r.method} ${r.path}`);
  } finally { app.server.close(); }
});

test("an app that goes away with a call under way is not said to be missing: what was asked may have been done", async () => {
  const app = await fakeApp();
  try {
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    await c.tool("status");
    for (const cut of ["before", "within"]) {
      app.state.cut = cut;
      await assert.rejects(c.tool("answer_question"), (e) => e instanceof HxpadError && /may have been done/.test(e.message) && !/wasn't found/.test(e.message), cut);
    }
  } finally { app.server.close(); }
});

test("a key that cannot be kept is told without the folder's name", async () => {
  const app = await fakeApp();
  const before = process.env.HXPAD_CONFIG;
  process.env.HXPAD_CONFIG = join(before, "under-a-file", "config.json");
  try {
    const c = new HxpadClient({}, app.url);
    await c.connect("test");
    await assert.rejects(c.tool("status"), (e) => e instanceof HxpadError && /could not be kept/.test(e.message) && !e.message.includes("/"));
    assert.deepEqual(await c.tool("status"), { tool: "status", args: {} });
  } finally { process.env.HXPAD_CONFIG = before; app.server.close(); }
});
