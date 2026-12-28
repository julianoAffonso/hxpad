// What npm publishes: the versions agree everywhere, the packed file starts as a command, the MCP registry's entry matches.
import { test } from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { VERSION } from "../dist/server.js";

const read = (f) => readFileSync(new URL("../" + f, import.meta.url), "utf8");
const pkg = JSON.parse(read("package.json"));

test("the server reports package.json's version", () => {
  assert.equal(VERSION, pkg.version);
});

test("the command npx runs is an executable script", () => {
  assert.ok(read(pkg.bin["hxpad-mcp"]).startsWith("#!/usr/bin/env node\n"));
});

test("package-lock.json and server.json carry the same version and name", () => {
  const lock = JSON.parse(read("package-lock.json"));
  assert.equal(lock.version, pkg.version);
  assert.equal(lock.packages[""].version, pkg.version);
  const server = JSON.parse(read("server.json"));
  assert.equal(server.name, pkg.mcpName);
  assert.equal(server.version, pkg.version);
  assert.equal(server.packages[0].version, pkg.version);
  assert.equal(server.packages[0].identifier, pkg.name);
});
