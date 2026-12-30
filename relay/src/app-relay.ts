// One Durable Object for each paired app. The app holds a WebSocket here (it goes out from the tablet, so nothing there has
// to be reachable); Claude's requests come in over MCP and are passed down it. What is kept: the count of revocations,
// whether Claude is paired, and the app's own list of tools. Nothing of a call or of its answer is stored or logged.

import { DurableObject } from "cloudflare:workers";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { gate, sha256, type Env } from "./env.js";
import { RelayClient } from "./relay-client.js";
import { openServer } from "../../mcp/src/server.js";
import { CUT_OFF, HxpadError, type AppTool } from "../../mcp/src/client.js";

export const OFFLINE =
  "HXpad isn't connected right now, so nothing was done. Ask the person to open HXpad on the tablet or phone, turn on Claude there " +
  "and keep the device online, then try again.";
const SLOW = "HXpad took too long to answer. Ask the person to check its screen, then call get_preset to see what was done.";
const BUSY = "HXpad is still answering other calls: wait a moment and try again. Nothing was done.";

/** What needs a computer's files or its way of measuring sound: the app refuses them too. */
export const NOT_HERE = new Set([
  "list_local_tones", "import_file", "export_file", "import_preset", "read_reference",
  "measure_start", "measure_status", "measure_stop", "list_own_playing", "record_own_playing", "own_playing_status",
]);
const NOTE =
  "This is a remote connection: HXpad runs on the person's Android tablet or phone, not on a computer, and every mention below of " +
  "\"this computer\" means that device. hxpad_connect is not needed. Files cannot be read or written and sound cannot be measured from here. ";

/**
 * Calls of one app in a day (UTC, as the free plan counts): its share of what everybody has. One app at full speed would use
 * 90,000 of the day's requests in five hours; this leaves room for dozens of apps that each use all of theirs.
 */
export const DAILY_CALLS = 2000;
/** The count is in memory and on the app's socket, which outlive hibernation; it is written to storage this often only. */
const WRITE_EVERY = 50;
const DAY_MS = 86_400_000;
export const overDay = (most: number) =>
  `This HXpad has used its ${most} calls for today on this relay, so nothing was done. It starts again at 00:00 UTC. ` +
  "Tell the person; do not try again before then.";
/** A tools/call refused, as the answer to the request [id]. */
export const refusal = (id: unknown, text: string, headers: Record<string, string> = {}) =>
  Response.json({ jsonrpc: "2.0", id, result: { content: [{ type: "text", text }], isError: true } }, { headers });

type Day = { day: number; n: number };

export const CODE_SECONDS = 5 * 60;
/** Crockford's 32: no I, L, O or U, so a code read aloud or copied by hand is not mistaken */
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export const MESSAGE_MAX = 512 * 1024;
const PENDING_MAX = 4;

export interface Limits {
  callMs: number;
  confirmMs: number;
  /** requests of Claude at once, and a second after that */
  burst: number;
  perSecond: number;
  dailyCalls: number;
}
/** Under Claude's 240 s, and above what the app's own calls take (40 s). Tests shorten them. */
export const LIMITS: Limits = { callMs: 60_000, confirmMs: 90_000, burst: 40, perSecond: 5, dailyCalls: DAILY_CALLS };

type Answer = { ok: boolean; status?: number; result?: unknown; error?: string };
type Waiting = { done: (a: Answer) => void; fail: (e: Error) => void; timer: ReturnType<typeof setTimeout>; socket: WebSocket };

export class AppRelay extends DurableObject<Env> {
  limits = { ...LIMITS };
  private readonly calls = new Map<string, Waiting>();
  private readonly pairs = new Map<string, (yes: boolean) => void>();
  private tokens = LIMITS.burst;
  private filled = Date.now();
  private heard = 0;
  private heardSince = 0;
  private counted?: Day;
  private written = 0;
  /** the day whose limit the app was told of */
  private toldOver = 0;

  // ---- the day's share

  /** The calls of today: the most that memory, the app's socket or storage has. */
  private async today(socket?: WebSocket): Promise<Day> {
    const day = Math.floor(Date.now() / DAY_MS);
    if (this.counted?.day !== day) {
      const stored = await this.ctx.storage.get<Day>("calls");
      // another call may have got here first
      if (this.counted?.day !== day) {
        this.written = stored?.day === day ? stored.n : 0;
        this.counted = { day, n: this.written };
      }
    }
    const carried = (socket?.deserializeAttachment() as { calls?: Day } | null)?.calls;
    if (carried?.day === day && carried.n > this.counted.n) this.counted.n = carried.n;
    return this.counted;
  }

  private async write() {
    if (!this.counted || this.counted.n === this.written) return;
    this.written = this.counted.n;
    await this.ctx.storage.put("calls", this.counted);
  }

  private tellOver(socket: WebSocket, day: number) {
    this.toldOver = day;
    this.send(socket, { t: "limit", most: this.limits.dailyCalls, seconds: Math.ceil(((day + 1) * DAY_MS - Date.now()) / 1000) });
  }

  private socket(): WebSocket | undefined {
    return this.ctx.getWebSockets("app").find((s) => s.readyState === WebSocket.OPEN);
  }

  private async state() {
    const got = await this.ctx.storage.get(["epoch", "linked"]);
    return { epoch: (got.get("epoch") as number) ?? 0, linked: (got.get("linked") as boolean) ?? false };
  }

  override async fetch(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/app/socket") return this.accept(request.headers.get("x-app")!);
    if (request.headers.get("x-epoch") !== String((await this.state()).epoch)) {
      const about = `${this.env.RELAY_URL}/.well-known/oauth-protected-resource/mcp`;
      return new Response("This connection was revoked in HXpad.", { status: 401, headers: { "WWW-Authenticate": `Bearer error="invalid_token", resource_metadata="${about}"` } });
    }
    return this.mcp(request);
  }

  // ---- the app's side

  private accept(app: string): Response {
    const [client, server] = Object.values(new WebSocketPair());
    for (const old of this.ctx.getWebSockets("app")) this.drop(old, 4000, "replaced");
    this.ctx.acceptWebSocket(server!, ["app"]);
    server!.serializeAttachment({ app });
    return new Response(null, { status: 101, webSocket: client! });
  }

  private async drop(socket: WebSocket, code: number, why: string) {
    try {
      socket.close(code, why);
    } catch {
      // closed already
    }
    this.lost(socket);
    // the socket takes its copy of the count with it
    await this.today(socket);
    await this.write();
  }

  /** What was under way on [socket] is given up: it may have been done or not. */
  private lost(socket: WebSocket) {
    for (const [id, w] of this.calls) {
      if (w.socket !== socket) continue;
      this.calls.delete(id);
      clearTimeout(w.timer);
      w.fail(new HxpadError(CUT_OFF));
    }
  }

  private send(socket: WebSocket | undefined, message: unknown) {
    try {
      socket?.send(JSON.stringify(message));
    } catch {
      // gone: its close will be told
    }
  }

  override async webSocketMessage(socket: WebSocket, data: string | ArrayBuffer) {
    const now = Date.now();
    if (now - this.heardSince > 10_000) {
      this.heardSince = now;
      this.heard = 0;
    }
    if (++this.heard > 200) return this.drop(socket, 1008, "too many messages");
    if (typeof data !== "string" || data.length > MESSAGE_MAX) return this.drop(socket, 1009, "too large");
    let m: any;
    try {
      m = JSON.parse(data);
    } catch {
      return this.drop(socket, 1007, "not JSON");
    }
    const { app } = socket.deserializeAttachment() as { app: string };
    switch (m?.t) {
      case "hello": {
        const version = String(m.version ?? "").slice(0, 100);
        const tools = Array.isArray(m.tools) ? m.tools : [];
        const list = JSON.stringify({ version, tools });
        // written only when it changed: a tablet that reconnects often costs no writes
        if ((await this.ctx.storage.get("app")) !== list) await this.ctx.storage.put("app", list);
        this.send(socket, { t: "linked", linked: (await this.state()).linked });
        const today = await this.today(socket);
        if (today.n >= this.limits.dailyCalls) this.tellOver(socket, today.day);
        break;
      }
      case "code": {
        if (!(await gate(this.env).allow(`new:${app}`, 20, 3600))) return this.send(socket, { t: "code", error: "too_many" });
        const bytes = crypto.getRandomValues(new Uint8Array(10));
        const code = [...bytes].map((b) => ALPHABET[b % 32]).join("");
        await gate(this.env).putCode(await sha256(code), app, CODE_SECONDS);
        this.send(socket, { t: "code", code: `${code.slice(0, 5)}-${code.slice(5)}`, seconds: CODE_SECONDS });
        break;
      }
      case "pair":
        this.pairs.get(String(m.id))?.(m.yes === true);
        break;
      case "result": {
        const w = this.calls.get(String(m.id));
        if (!w || w.socket !== socket) break;
        this.calls.delete(String(m.id));
        clearTimeout(w.timer);
        w.done({ ok: m.ok === true, status: m.status, result: m.result, error: typeof m.error === "string" ? m.error : undefined });
        break;
      }
      case "revoke": {
        await this.ctx.storage.put({ epoch: (await this.state()).epoch + 1, linked: false });
        await gate(this.env).dropCode(app);
        for (const answer of this.pairs.values()) answer(false);
        this.send(socket, { t: "linked", linked: false });
        break;
      }
    }
  }

  override async webSocketClose(socket: WebSocket) {
    await this.drop(socket, 1000, "closed");
  }

  override async webSocketError(socket: WebSocket) {
    await this.drop(socket, 1011, "error");
  }

  // ---- pairing

  /**
   * Asks the app's screen whether Claude, which showed the right code, may come in. A yes ends what was paired before:
   * there is one Claude for each app.
   */
  async confirmPairing(number: string): Promise<{ epoch: number } | "offline" | "no"> {
    const socket = this.socket();
    if (!socket) return "offline";
    const id = crypto.randomUUID();
    const yes = await new Promise<boolean>((done) => {
      const timer = setTimeout(() => done(false), this.limits.confirmMs);
      this.pairs.set(id, (answer) => {
        clearTimeout(timer);
        done(answer);
      });
      this.send(socket, { t: "pair", id, number });
    });
    this.pairs.delete(id);
    if (!yes) {
      this.send(socket, { t: "pair_over", id });
      return "no";
    }
    const epoch = (await this.state()).epoch + 1;
    await this.ctx.storage.put({ epoch, linked: true });
    this.send(socket, { t: "linked", linked: true });
    return { epoch };
  }

  async currentEpoch(): Promise<number> {
    return (await this.state()).epoch;
  }

  // ---- Claude's side

  /** What the app told of itself the last time it connected. */
  async told(): Promise<{ version: string; tools: AppTool[] }> {
    const kept = await this.ctx.storage.get<string>("app");
    const { version, tools } = kept ? JSON.parse(kept) : { version: "", tools: [] };
    return { version, tools: tools.filter((t: AppTool) => !NOT_HERE.has(t?.name)) };
  }

  /** One tool of the app's. */
  async callApp(tool: string, args: Record<string, unknown>): Promise<unknown> {
    const socket = this.socket();
    if (!socket) throw new HxpadError(OFFLINE);
    if (this.calls.size >= PENDING_MAX) throw new HxpadError(BUSY);
    const today = await this.today(socket);
    if (today.n >= this.limits.dailyCalls) throw new HxpadError(overDay(this.limits.dailyCalls));
    today.n++;
    socket.serializeAttachment({ ...(socket.deserializeAttachment() as object), calls: today });
    if (today.n - this.written >= WRITE_EVERY || today.n >= this.limits.dailyCalls) await this.write();
    const id = crypto.randomUUID();
    const answer = await new Promise<Answer>((done, fail) => {
      const timer = setTimeout(() => {
        this.calls.delete(id);
        fail(new HxpadError(SLOW));
      }, this.limits.callMs);
      this.calls.set(id, { done, fail, timer, socket });
      this.send(socket, { t: "call", id, tool, args });
    });
    if (!answer.ok) throw new HxpadError(answer.error ?? "HXpad could not do this.", answer.status);
    return answer.result;
  }

  private allowed() {
    const now = Date.now();
    this.tokens = Math.min(this.limits.burst, this.tokens + ((now - this.filled) / 1000) * this.limits.perSecond);
    this.filled = now;
    if (this.tokens < 1) return false;
    this.tokens -= 1;
    return true;
  }

  private async mcp(request: Request): Promise<Response> {
    if (!this.allowed()) return new Response("Too many requests: wait a moment.", { status: 429, headers: { "Retry-After": "2" } });
    // no streams of its own: nothing to GET, and no session to DELETE
    if (request.method !== "POST") return new Response(null, { status: 405, headers: { Allow: "POST" } });
    // over the day's share: answered before anything is built, and the Worker is told to answer the next ones by itself
    const socket = this.socket();
    const today = await this.today(socket);
    if (today.n >= this.limits.dailyCalls) {
      const asked = (await request.clone().json().catch(() => null)) as { method?: string; id?: unknown } | null;
      if (asked?.method === "tools/call") {
        if (socket && this.toldOver !== today.day) this.tellOver(socket, today.day);
        return refusal(asked.id, overDay(this.limits.dailyCalls), { "x-over": String(this.limits.dailyCalls) });
      }
    }
    const server = await openServer(new RelayClient(this), { without: NOT_HERE, note: NOTE });
    const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
    await server.connect(transport);
    return transport.handleRequest(request);
  }
}
