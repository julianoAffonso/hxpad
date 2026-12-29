// What HXpad can do is told by HXpad itself (AssistantBook.kt): its tools are offered beside the package's own, so an update of
// the app is enough for an assistant to reach what is new in it.

import type { McpServer, RegisteredTool } from "@modelcontextprotocol/sdk/server/mcp.js";
import { z } from "zod";
import type { AppTool, HxpadClient } from "./client.js";

type Answer = { content: { type: "text"; text: string }[]; isError?: boolean };
type Run = (name: string, args: Record<string, unknown>, signal?: AbortSignal) => Promise<Answer>;

export class AppTools {
  private readonly offered = new Map<string, RegisteredTool>();
  private list: AppTool[] = [];
  private version?: string;

  constructor(private readonly server: McpServer, private readonly client: HxpadClient, private readonly own: Set<string>, private readonly run: Run) {}

  /** Looks at what the app tells, once for each version of it; the assistant is told when the list changed. */
  async look(): Promise<AppTool[]> {
    const told = await this.client.told();
    if (!told || (told.version === this.version && this.list.length > 0)) return this.list;
    this.version = told.version;
    this.list = told.tools.filter((t) => typeof t?.name === "string" && /^[a-z][a-z0-9_]{1,63}$/.test(t.name) && !this.own.has(t.name) && t.inputSchema?.type === "object");
    for (const [name, tool] of this.offered) {
      if (this.list.some((t) => t.name === name)) continue;
      tool.remove();
      this.offered.delete(name);
    }
    for (const t of this.list) {
      this.offered.get(t.name)?.remove();
      this.offered.delete(t.name);
      try {
        this.offered.set(
          t.name,
          this.server.registerTool(
            t.name,
            { title: t.title, description: t.description, inputSchema: z.fromJSONSchema(t.inputSchema as never) as z.ZodObject, annotations: t.annotations },
            async (args: Record<string, unknown>, extra: { signal?: AbortSignal }) => this.run(t.name, args, extra?.signal),
          ),
        );
      } catch {
        // a newer app may describe one in a way this package does not know: hxpad_more and hxpad_do still reach it, and the others stay
      }
    }
    return this.list;
  }
}
