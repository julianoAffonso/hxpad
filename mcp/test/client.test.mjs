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
