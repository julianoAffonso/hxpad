// Wraps hxpad-mcp, as it is, into a Claude Desktop extension (.mcpb: a zip with manifest.json and the server with what it
// runs on), which the computer's HXpad carries and hands to Claude ("Install in Claude"). Claude Desktop brings its own Node,
// so the person needs none. The extension has nothing of its own: the server, the name and the version are this folder's,
// and the manifest is written here from package.json. No dependency:  node mcp/mcpb.mjs [out.mcpb]
// It builds in a folder of its own, from the sources and package-lock.json alone: nothing of this checkout's node_modules or
// dist is used or changed, and nothing else lying here can go in. The same sources give the same bytes.

import { execSync } from "node:child_process";
import { cpSync, mkdirSync, mkdtempSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { crc32, deflateRawSync } from "node:zlib";

const here = dirname(fileURLToPath(import.meta.url));
const out = resolve(process.argv[2] ?? join(here, "hxpad.mcpb"));
const pkg = JSON.parse(readFileSync(join(here, "package.json"), "utf8"));

const manifest = {
  manifest_version: "0.3",
  name: pkg.name,
  display_name: "HXpad",
  version: pkg.version,
  description: pkg.description,
  author: { name: pkg.author },
  license: pkg.license,
  homepage: pkg.homepage,
  icon: "icon.png",
  server: {
    type: "node",
    entry_point: "server/dist/index.js",
    mcp_config: { command: "node", args: ["${__dirname}/server/dist/index.js"] },
  },
  tools_generated: true,
  prompts_generated: true,
  compatibility: { platforms: ["darwin", "win32", "linux"], runtimes: { node: pkg.engines.node } },
};

/** The files under [dir], as [path in the zip, bytes]; links (node_modules/.bin) and npm's own notes are left out. */
function files(dir, at) {
  return readdirSync(dir, { withFileTypes: true }).flatMap((e) => {
    if (e.name === ".bin" || e.name === ".package-lock.json") return [];
    const path = join(dir, e.name);
    if (e.isDirectory()) return files(path, `${at}/${e.name}`);
    return e.isFile() ? [[`${at}/${e.name}`, readFileSync(path)]] : [];
  });
}

/** A zip with nothing in it that changes from one run to the next: names in order, one date, one mode. */
function zip(entries) {
  const parts = [], central = [];
  let offset = 0;
  for (const [name, data] of entries.sort(([a], [b]) => (a < b ? -1 : 1))) {
    const path = Buffer.from(name), packed = deflateRawSync(data, { level: 9 });
    // version 2.0, names in UTF-8, deflate, 1980-01-01 00:00
    const common = Buffer.alloc(26);
    common.writeUInt16LE(20, 0); common.writeUInt16LE(0x0800, 2); common.writeUInt16LE(8, 4); common.writeUInt16LE(0x21, 8);
    common.writeUInt32LE(crc32(data), 10); common.writeUInt32LE(packed.length, 14); common.writeUInt32LE(data.length, 18);
    common.writeUInt16LE(path.length, 22);
    const local = Buffer.concat([Buffer.from("PK\x03\x04"), common, path, packed]);
    const tail = Buffer.alloc(14);
    tail.writeUInt32LE((0o100644 << 16) >>> 0, 6); tail.writeUInt32LE(offset, 10);
    central.push(Buffer.concat([Buffer.from("PK\x01\x02\x14\x03"), common, tail, path]));
    parts.push(local);
    offset += local.length;
  }
  const size = central.reduce((n, c) => n + c.length, 0);
  const end = Buffer.alloc(22);
  end.write("PK\x05\x06"); end.writeUInt16LE(central.length, 8); end.writeUInt16LE(central.length, 10);
  end.writeUInt32LE(size, 12); end.writeUInt32LE(offset, 16);
  return Buffer.concat([...parts, ...central, end]);
}

const work = mkdtempSync(join(tmpdir(), "hxpad-mcpb-"));
try {
  for (const f of ["package.json", "package-lock.json", "tsconfig.json", "src"]) cpSync(join(here, f), join(work, f), { recursive: true });
  const run = (command) => execSync(command, { cwd: work, stdio: ["ignore", "ignore", "inherit"] });
  run("npm ci --ignore-scripts --no-audit --no-fund");
  run(`node "${join("node_modules", "typescript", "bin", "tsc")}"`);
  run("npm ci --omit=dev --ignore-scripts --no-audit --no-fund");
  const entries = [
    ["manifest.json", Buffer.from(JSON.stringify(manifest, null, 2) + "\n")],
    ["icon.png", readFileSync(join(here, "..", "desktop", "package", "icons", "hxpad.png"))],
    ["LICENSE", readFileSync(join(here, "..", "LICENSE"))],
    ["server/package.json", readFileSync(join(work, "package.json"))],
    ...files(join(work, "dist"), "server/dist"),
    ...files(join(work, "node_modules"), "server/node_modules"),
  ];
  mkdirSync(dirname(out), { recursive: true });
  writeFileSync(out, zip(entries));
  console.log(`${out}: hxpad ${pkg.version}, ${entries.length} files`);
} finally {
  rmSync(work, { recursive: true, force: true });
}
