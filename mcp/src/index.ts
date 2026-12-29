#!/usr/bin/env node
// HXpad MCP server over stdio: what Claude Code, Claude Desktop, Cursor, VS Code, Gemini CLI, Codex and other MCP
// clients start as a local command.

import { StdioServerTransport } from "@modelcontextprotocol/sdk/server/stdio.js";
import { HxpadClient, HxpadError } from "./client.js";
import { openServer } from "./server.js";

// Run by hand in a terminal it just waits for an assistant, which looks frozen: say so (stderr, never the protocol)
if (process.stdin.isTTY) {
  process.stderr.write(
    "HXpad MCP server: running and waiting for an AI assistant. Nothing to do here: your assistant starts it by\n" +
      "itself (setup: https://github.com/julianoAffonso/hxpad/tree/main/mcp). Press Ctrl+C to close.\n",
  );
}

let client: HxpadClient;
try {
  client = await HxpadClient.fromEnv();
} catch (e) {
  if (!(e instanceof HxpadError)) throw e;
  process.stderr.write(`HXpad MCP server: ${e.message}\n`);
  process.exit(1);
}
const server = await openServer(client);
await server.connect(new StdioServerTransport());
