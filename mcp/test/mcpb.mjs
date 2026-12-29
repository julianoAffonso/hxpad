// The Claude Desktop extension as it is installed: made by mcpb.mjs, opened into a folder of its own, its server started by
// the manifest's own command with a home of its own and next to no PATH, and asked for its tools. Not part of `npm test`
// (it downloads the packages; needs `npm ci` done here):  npm run test:mcpb
import { test } from "node:test";
import assert from "node:assert/strict";
import { execFileSync, execSync, spawn } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { createServer } from "node:http";
import { tmpdir } from "node:os";
import { dirname, join, sep } from "node:path";
import { createInterface } from "node:readline";
import { fileURLToPath } from "node:url";
import { inflateRawSync } from "node:zlib";

const here = dirname(fileURLToPath(import.meta.url));
const pkg = JSON.parse(readFileSync(join(here, "..", "package.json"), "utf8"));

/** Opens a zip into [to]; its names, as they are in it. */
function unzip(zip, to) {
  const names = [];
  const end = zip.lastIndexOf("PK\x05\x06");
  let at = zip.readUInt32LE(end + 16);
  for (let n = zip.readUInt16LE(end + 10); n > 0; n--) {
    const method = zip.readUInt16LE(at + 10), packed = zip.readUInt32LE(at + 20), name = zip.readUInt16LE(at + 28);
    const local = zip.readUInt32LE(at + 42), path = zip.toString("utf8", at + 46, at + 46 + name);
    const from = local + 30 + zip.readUInt16LE(local + 26) + zip.readUInt16LE(local + 28);
    const data = zip.subarray(from, from + packed);
    const file = join(to, path);
    assert.ok(file.startsWith(to + sep), `outside the folder: ${path}`);
    mkdirSync(dirname(file), { recursive: true });
    writeFileSync(file, method === 8 ? inflateRawSync(data) : data);
    names.push(path);
    at += 46 + name + zip.readUInt16LE(at + 30) + zip.readUInt16LE(at + 32);
  }
  return names;
}

test("the extension starts from where it is opened and lists its tools", { timeout: 300_000 }, async (t) => {
  const dir = mkdtempSync(join(tmpdir(), "hxpad-mcpb-test-"));
  // in one place and in this order: the server lives in this folder, and Windows does not delete a folder in use. A step that
  // fails does not keep the next from being done: a server left running would keep this program open for good
  let child, app;
  t.after(async () => {
    if (child && child.exitCode === null && child.signalCode === null) { const gone = new Promise((r) => child.once("exit", r)); child.kill(); await gone; }
    if (app) { app.closeAllConnections(); app.close(); }
    rmSync(dir, { recursive: true, force: true, maxRetries: 10, retryDelay: 200 });
  });
  const build = (name) => {
    execFileSync(process.execPath, [join(here, "..", "mcpb.mjs"), join(dir, name)], { stdio: ["ignore", "ignore", "inherit"] });
    return readFileSync(join(dir, name));
  };
  const made = build("hxpad.mcpb");
  const root = join(dir, "open");
  const names = unzip(made, root);
  const manifest = JSON.parse(readFileSync(join(root, "manifest.json"), "utf8"));
  assert.equal(manifest.manifest_version, "0.3");
  assert.deepEqual([manifest.name, manifest.version, manifest.description, manifest.author.name, manifest.license],
    [pkg.name, pkg.version, pkg.description, pkg.author, pkg.license]);
  for (const needed of ["manifest.json", "icon.png", "LICENSE", "server/package.json", "server/dist/index.js"]) assert.ok(names.includes(needed), needed);
  // only what runs it: no sources, no tests, no compiler, nothing of this computer's
  const extra = names.filter((n) => !/^(manifest\.json|icon\.png|LICENSE|server\/(package\.json|dist\/|node_modules\/))/.test(n));
  assert.deepEqual(extra, []);
  assert.ok(!names.some((n) => /node_modules\/(typescript|@types\/node)\/|\/\.env$|\/\.npmrc$|\/config\.json$/.test(n)));

  // the server is the one npm publishes, byte for byte: the same files of dist/, and the same package.json
  const npm = (command) => execSync(command, { cwd: join(here, ".."), stdio: ["ignore", "pipe", "inherit"] }).toString();
  npm("npm run build");
  const [packed] = JSON.parse(npm("npm pack --dry-run --json --ignore-scripts"));
  const published = packed.files.map((f) => f.path).filter((f) => f.startsWith("dist/")).sort();
  assert.deepEqual(names.filter((n) => n.startsWith("server/dist/")).map((n) => n.slice("server/".length)).sort(), published);
  for (const f of [...published, "package.json"]) assert.ok(readFileSync(join(root, "server", f)).equals(readFileSync(join(here, "..", f))), f);

  // a stand-in for HXpad on a port of its own: the real one, if it is open on this computer, is never reached
  app = createServer((req, res) => { res.writeHead(404).end("{}"); });
  await new Promise((r) => app.listen(0, "127.0.0.1", r));
  const config = manifest.server.mcp_config;
  const fill = (s) => s.replaceAll("${__dirname}", root);
  const home = join(dir, "home");
  mkdirSync(home);
  const env = {
    PATH: process.platform === "win32" ? `${process.env.SystemRoot}\\System32` : "/usr/bin:/bin",
    ...(process.platform === "win32" ? { SystemRoot: process.env.SystemRoot } : {}),
    HOME: home, USERPROFILE: home, HXPAD_CONFIG: join(home, "config.json"), HXPAD_URL: `http://127.0.0.1:${app.address().port}`,
  };
  // the manifest's "node" is Claude Desktop's own; here it is the one running this test
  assert.equal(config.command, "node");
  child = spawn(process.execPath, config.args.map(fill), { env, cwd: home, stdio: ["pipe", "pipe", "inherit"] });
  const answers = createInterface({ input: child.stdout })[Symbol.asyncIterator]();
  const send = (m) => child.stdin.write(JSON.stringify({ jsonrpc: "2.0", ...m }) + "\n");
  const answer = async (id) => {
    for (;;) {
      const { value, done } = await answers.next();
      assert.ok(!done, "the server ended");
      const m = JSON.parse(value);
      if (m.id === id) return m.result;
    }
  };
  send({ id: 1, method: "initialize", params: { protocolVersion: "2025-06-18", capabilities: {}, clientInfo: { name: "test", version: "1" } } });
  assert.deepEqual((await answer(1)).serverInfo, { name: "hxpad", version: pkg.version });
  send({ method: "notifications/initialized" });
  send({ id: 2, method: "tools/list" });
  const tools = (await answer(2)).tools.map((x) => x.name);
  for (const name of ["hxpad_connect", "hxpad_status", "get_preset", "save_preset"]) assert.ok(tools.includes(name), name);
  assert.ok(build("again.mcpb").equals(made), "the same sources give the same file");
});
