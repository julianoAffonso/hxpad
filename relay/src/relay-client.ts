// What hxpad-mcp's server (mcp/src/server.ts) calls the app with, going down the app's socket instead of to 127.0.0.1: the
// same tools, descriptions and refusals are served here as on a computer.

import { HxpadClient, HxpadError, type AppTool } from "../../mcp/src/client.js";
import type { AppRelay } from "./app-relay.js";

export class RelayClient extends HxpadClient {
  constructor(private readonly relay: AppRelay, private readonly gone?: AbortSignal, private readonly braked?: () => void) {
    super({});
  }

  override async connect(): Promise<string | null> {
    return null; // paired already, or this request would not be here
  }

  override async told(): Promise<{ version: string; tools: AppTool[] }> {
    return this.relay.told();
  }

  override async tool(name: string, args: Record<string, unknown> = {}, signal?: AbortSignal): Promise<any> {
    // given up by the server (the request's own notice) or by the connection
    const both = [signal, this.gone].filter((s): s is AbortSignal => !!s);
    try {
      return await this.relay.callApp(name, args, both.length ? AbortSignal.any(both) : undefined);
    } catch (e) {
      // 429 without an answer of the app's: the brake's, and the asker went on past what it was told
      if (e instanceof HxpadError && e.status === 429) this.braked?.();
      throw e;
    }
  }
}
