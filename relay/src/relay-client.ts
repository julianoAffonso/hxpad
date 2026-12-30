// What hxpad-mcp's server (mcp/src/server.ts) calls the app with, going down the app's socket instead of to 127.0.0.1: the
// same tools, descriptions and refusals are served here as on a computer.

import { HxpadClient, type AppTool } from "../../mcp/src/client.js";
import type { AppRelay } from "./app-relay.js";

export class RelayClient extends HxpadClient {
  constructor(private readonly relay: AppRelay) {
    super({});
  }

  override async connect(): Promise<string | null> {
    return null; // paired already, or this request would not be here
  }

  override async told(): Promise<{ version: string; tools: AppTool[] }> {
    return this.relay.told();
  }

  override async tool(name: string, args: Record<string, unknown> = {}): Promise<any> {
    return this.relay.callApp(name, args);
  }
}
