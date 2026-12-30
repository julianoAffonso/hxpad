// One Durable Object for each paired app. The app holds a WebSocket here (it goes out from the tablet, so nothing there has
// to be reachable); Claude's requests come in over MCP and are passed down it. What is kept: the count of revocations,
// whether Claude is paired, and the app's own list of tools. Nothing of a call or of its answer is stored or logged.

import { DurableObject } from "cloudflare:workers";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { BATCH, BUDGET, capFor } from "./budget.js";
import { gate, sha256, type Env } from "./env.js";
import { RelayClient } from "./relay-client.js";
import { openServer } from "../../mcp/src/server.js";
import { CUT_OFF, HxpadError, type AppTool } from "../../mcp/src/client.js";

export const OFFLINE =
  "HXpad isn't connected right now, so nothing was done. Ask the person to open HXpad on the tablet or phone, turn on Claude there " +
  "and keep the device online, then try again.";
const SLOW = "HXpad took too long to answer. Ask the person to check its screen, then call get_preset to see what was done.";
const BUSY = "Too many requests are waiting for HXpad, so this one was not done. Send fewer at once and try again in a moment.";
const NOT_DONE = "The connection to HXpad ended while this call was waiting its turn: it was not done.";
const GIVEN_UP = "This call was given up while it waited its turn: it was not done.";
export const QUEUED_NOTE =
  "Many requests came at the same time, so they are being done one after the other. Send fewer at once. " +
  "If the person needs it faster, HXpad on a computer has no queue.";

/** What needs a computer's files or its way of measuring sound: the app refuses them too. */
export const NOT_HERE = new Set([
  "list_local_tones", "import_file", "export_file", "import_preset", "read_reference",
  "measure_start", "measure_status", "measure_stop", "list_own_playing", "record_own_playing", "own_playing_status",
]);
const NOTE =
  "This is a remote connection: HXpad runs on the person's Android tablet or phone, not on a computer, and every mention below of " +
  "\"this computer\" means that device. hxpad_connect is not needed. Files cannot be read or written and sound cannot be measured from here. ";

/**
 * Calls of one device in a day (UTC, as the free plan counts) while there is plenty for everybody (budget.ts). One app at full
 * speed would use 90,000 of the day's requests in five hours. The Android app is built with this number.
 */
export const DAILY_CALLS = 2000;
/** The count is in memory and on the app's socket, which outlive hibernation; it is written to storage this often only. */
const WRITE_EVERY = 50;
const DAY_MS = 86_400_000;
/** When the day turns, by the device's clock. */
const renews = (offsetMinutes: number) => {
  const local = ((offsetMinutes % 1440) + 1440) % 1440;
  return `${String(Math.floor(local / 60)).padStart(2, "0")}:${String(local % 60).padStart(2, "0")} on the device (00:00 UTC)`;
};
const WAY_OUT =
  "HXpad on a computer has no such limit, because there Claude talks to it directly; the person's Claude plan still has its own " +
  "limits. Tell the person, and do not try again before then.";
/** This device used up its [most] calls; [lowered]: fewer than usual, for everybody's budget is running low. */
export const deviceOver = (most: number, offsetMinutes: number, lowered = false) =>
  `Today's limit of ${most} calls for Claude on this Android device was reached, so this was not done. ` +
  (lowered ? "It is lower than usual because HXpad's relay is near its limit for everybody. " : "") +
  `It renews at ${renews(offsetMinutes)}. ${WAY_OUT}`;
export const allOver = (offsetMinutes: number) =>
  `HXpad's relay reached today's limit for everybody together, so this was not done. It renews at ${renews(offsetMinutes)}. ${WAY_OUT}`;
/** A tools/call refused, as the answer to the request [id]. */
export const refusal = (id: unknown, text: string, headers: Record<string, string> = {}) =>
  Response.json({ jsonrpc: "2.0", id, result: { content: [{ type: "text", text }], isError: true } }, { headers });

/** [n] calls of this app; [spent] of everybody's, as last heard (-1: not heard yet); [owed]: this app's not reported yet. */
type Day = { day: number; n: number; spent: number; owed: number };

export const CODE_SECONDS = 5 * 60;
/** Crockford's 32: no I, L, O or U, so a code read aloud or copied by hand is not mistaken */
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export const MESSAGE_MAX = 512 * 1024;
/** from this share of the day's calls on, the app shows what is left */
const WARN_AT = 0.8;

export interface Limits {
  callMs: number;
  confirmMs: number;
  /** calls of Claude sent at once, and a second after that; past it they wait their turn */
  burst: number;
  perSecond: number;
  dailyCalls: number;
  /** everybody's calls of the day, and how many are counted before they are reported (budget.ts) */
  budget: number;
  batch: number;
  /** calls with the app at once */
  pending: number;
  queueMax: number;
  /** the longest a call waits its turn: with [callMs] for the work, well under Claude's 240 s */
  queueWaitMs: number;
  /** a wait this long is worth telling Claude of, and not more often than [noteEveryMs] */
  noticeMs: number;
  noteEveryMs: number;
}
/** Under Claude's 240 s, and above what the app's own calls take (40 s). Tests shorten them. */
export const LIMITS: Limits = {
  callMs: 60_000, confirmMs: 90_000, burst: 40, perSecond: 5, dailyCalls: DAILY_CALLS, budget: BUDGET, batch: BATCH,
  pending: 4, queueMax: 40, queueWaitMs: 90_000, noticeMs: 3000, noteEveryMs: 60_000,
};

type Answer = { ok: boolean; status?: number; result?: unknown; error?: string };
/** A call that waits its turn. */
type Queued = { socket: WebSocket; go: () => void; fail: (e: Error) => void };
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
  /** the clock of the day's count; a test moves it */
  now = () => Date.now();
  private readonly queue: Queued[] = [];
  private inFlight = 0;
  /** one that left the queue is still with the app: the next of the queue waits for it, so that they are done in order */
  private behind = false;
  private pumping?: ReturnType<typeof setTimeout>;
  private noted = 0;

  // ---- the day's share

  /** The calls of today: the most that memory, the app's socket or storage has. */
  private async today(socket?: WebSocket): Promise<Day> {
    const day = Math.floor(this.now() / DAY_MS);
    if (this.counted?.day !== day) {
      const stored = await this.ctx.storage.get<Day>("calls");
      // another call may have got here first
      if (this.counted?.day !== day) {
        this.counted = stored?.day === day ? { ...stored } : { day, n: 0, spent: -1, owed: 0 };
        this.written = this.counted.n;
      }
    }
    const carried = (socket?.deserializeAttachment() as { calls?: Day } | null)?.calls;
    if (carried?.day === day && carried.n > this.counted.n) Object.assign(this.counted, carried);
    return this.counted;
  }

  private async write() {
    if (!this.counted || this.counted.n === this.written) return;
    this.written = this.counted.n;
    await this.ctx.storage.put("calls", this.counted);
  }

  private keep(socket: WebSocket, today: Day) {
    socket.serializeAttachment({ ...(socket.deserializeAttachment() as object), calls: today });
  }

  /** Tells the Gate what is owed to everybody's budget, and hears what is used of it. */
  private async report(today: Day) {
    const owed = today.owed;
    today.owed = 0;
    today.spent = await gate(this.env).spend(today.day, owed);
  }

  private cap(today: Day) {
    return capFor(this.limits.dailyCalls, this.limits.budget, Math.max(0, today.spent + today.owed));
  }

  private allSpent(today: Day) {
    return today.spent >= 0 && today.spent + today.owed >= this.limits.budget;
  }

  /** Why nothing more is done today, or null. */
  private async over(today: Day): Promise<string | null> {
    const all = this.allSpent(today);
    if (!all && today.n < this.cap(today)) return null;
    const kept = await this.ctx.storage.get<string>("app");
    const offset = Number(kept ? JSON.parse(kept).utcOffset : 0) || 0;
    return all ? allOver(offset) : deviceOver(this.cap(today), offset, this.cap(today) < this.limits.dailyCalls);
  }

  private tellUsage(socket: WebSocket, today: Day) {
    const most = this.cap(today);
    const all = this.allSpent(today);
    if (!all && today.n < most * WARN_AT) return;
    this.send(socket, { t: "usage", used: Math.min(today.n, most), most, all, seconds: Math.ceil(((today.day + 1) * DAY_MS - this.now()) / 1000) });
  }

  // ---- turns: past the rate, or with [pending] calls under way, a call waits; those that waited are done one after another

  private token(): boolean {
    const now = Date.now();
    this.tokens = Math.min(this.limits.burst, this.tokens + ((now - this.filled) / 1000) * this.limits.perSecond);
    this.filled = now;
    if (this.tokens < 1) return false;
    this.tokens -= 1;
    return true;
  }

  /** Waits until a call may be sent; says whether it had to, and gives what is called when it is over. */
  private async turn(socket: WebSocket, signal?: AbortSignal): Promise<{ waited: number; done: () => void }> {
    const over = (queued: boolean) => {
      this.inFlight--;
      if (queued) this.behind = false;
      this.pump();
    };
    if (!this.queue.length && !this.behind && this.inFlight < this.limits.pending && this.token()) {
      this.inFlight++;
      return { waited: 0, done: () => over(false) };
    }
    if (this.queue.length >= this.limits.queueMax) throw new HxpadError(BUSY);
    const since = Date.now();
    await new Promise<void>((go, fail) => {
      const leave = (why: string) => {
        const at = this.queue.indexOf(entry);
        if (at < 0) return;
        this.queue.splice(at, 1);
        entry.fail(new HxpadError(why));
      };
      const timer = setTimeout(() => leave(BUSY), this.limits.queueWaitMs);
      const givenUp = () => leave(GIVEN_UP);
      const settle = () => {
        clearTimeout(timer);
        signal?.removeEventListener("abort", givenUp);
      };
      const entry: Queued = {
        socket,
        go: () => (settle(), go()),
        fail: (e) => (settle(), fail(e)),
      };
      this.queue.push(entry);
      if (signal?.aborted) givenUp();
      else signal?.addEventListener("abort", givenUp);
      this.pump();
    });
    return { waited: Date.now() - since, done: () => over(true) };
  }

  private pump() {
    if (!this.queue.length || this.behind || this.inFlight >= this.limits.pending || this.pumping) return;
    if (!this.token()) {
      this.pumping = setTimeout(() => {
        this.pumping = undefined;
        this.pump();
      }, Math.ceil(((1 - this.tokens) / this.limits.perSecond) * 1000));
      return;
    }
    this.behind = true;
    this.inFlight++;
    this.queue.shift()!.go();
  }

  /** Those waiting on [socket] (all of them with none) are not done. */
  private unqueue(socket?: WebSocket) {
    for (const entry of this.queue.filter((q) => !socket || q.socket === socket)) {
      this.queue.splice(this.queue.indexOf(entry), 1);
      entry.fail(new HxpadError(NOT_DONE));
    }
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
    const today = await this.today(socket);
    if (today.owed > 0) await this.report(today);
    this.written = -1;
    if (today.n > 0) await this.write();
  }

  /** What was under way on [socket] is given up: it may have been done or not. */
  private lost(socket: WebSocket) {
    this.unqueue(socket);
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
        const utcOffset = Math.trunc(Number(m.utcOffset) || 0) % 1440;
        const list = JSON.stringify({ version, tools, utcOffset });
        // written only when it changed: a tablet that reconnects often costs no writes
        if ((await this.ctx.storage.get("app")) !== list) await this.ctx.storage.put("app", list);
        this.send(socket, { t: "linked", linked: (await this.state()).linked });
        const today = await this.today(socket);
        this.tellUsage(socket, today);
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
        this.unqueue();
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
    this.unqueue();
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

  /** One tool of the app's. [signal] aborts when whoever asked is gone: a call still waiting is then never sent. */
  async callApp(tool: string, args: Record<string, unknown>, signal?: AbortSignal): Promise<unknown> {
    let socket = this.socket();
    if (!socket) throw new HxpadError(OFFLINE);
    const before = await this.today(socket);
    // one request to hear how everybody's budget stands, the first time of the day
    if (before.spent < 0) await this.report(before);
    const why = await this.over(before);
    if (why) {
      this.tellUsage(socket, before);
      throw new HxpadError(why);
    }
    const turn = await this.turn(socket, signal);
    try {
      if (signal?.aborted) throw new HxpadError(GIVEN_UP);
      if (socket !== this.socket()) throw new HxpadError(NOT_DONE);
      const today = await this.today(socket);
      if (today.spent < 0) await this.report(today);
      const still = await this.over(today);
      if (still) throw new HxpadError(still);
      today.n++;
      today.owed++;
      if (today.owed >= this.limits.batch) await this.report(today);
      this.keep(socket, today);
      if (today.n - this.written >= WRITE_EVERY || today.n >= this.cap(today)) await this.write();
      this.tellUsage(socket, today);
      const result = await this.sent(socket, tool, args);
      if (turn.waited < this.limits.noticeMs || Date.now() - this.noted < this.limits.noteEveryMs) return result;
      if (!result || typeof result !== "object" || Array.isArray(result)) return result;
      this.noted = Date.now();
      return { ...result, relay_note: QUEUED_NOTE };
    } finally {
      turn.done();
    }
  }

  private async sent(socket: WebSocket, tool: string, args: Record<string, unknown>): Promise<unknown> {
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

  private async mcp(request: Request): Promise<Response> {
    // no streams of its own: nothing to GET, and no session to DELETE
    if (request.method !== "POST") return new Response(null, { status: 405, headers: { Allow: "POST" } });
    // over the day's share: answered before anything is built, and the Worker is told to answer the next ones by itself
    const socket = this.socket();
    const today = await this.today(socket);
    const why = await this.over(today);
    if (why) {
      const asked = (await request.clone().json().catch(() => null)) as { method?: string; id?: unknown } | null;
      if (asked?.method === "tools/call") {
        if (socket) this.tellUsage(socket, today);
        return refusal(asked.id, why, { "x-over": encodeURIComponent(why) });
      }
    }
    const server = await openServer(new RelayClient(this, request.signal), { without: NOT_HERE, note: NOTE });
    const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
    await server.connect(transport);
    return transport.handleRequest(request);
  }
}
