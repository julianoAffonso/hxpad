// One Durable Object for each paired app. The app holds a WebSocket here (it goes out from the tablet, so nothing there has
// to be reachable); Claude's requests come in over MCP and are passed down it. What is kept: the count of revocations,
// whether Claude is paired, and the app's own list of tools. Nothing of a call or of its answer is stored or logged.

import { DurableObject } from "cloudflare:workers";
import { WebStandardStreamableHTTPServerTransport } from "@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js";
import { addressOf, gate, sha256, type Env } from "./env.js";
import { quotaSpent, refusal, spentText, untilRenewed } from "./quota.js";
import { HOURLY_CALLS, paused, REPEATS, repeating, STEP_REPEATS, STEPS, TOLD, WAITING_REPEATS, WAITS } from "./brake.js";
import { RelayClient } from "./relay-client.js";
import { openServer } from "../../mcp/src/server.js";
import { CUT_OFF, HxpadError, type AppTool } from "../../mcp/src/client.js";

export const OFFLINE =
  "HXpad isn't connected right now, so nothing was done. Ask the person to open HXpad on the tablet or phone, turn on Claude there " +
  "and keep the device online, then try again.";
const NOT_SENT = "The relay failed before sending this to HXpad, so it was not done. Try again in a moment.";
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

export const CODE_SECONDS = 5 * 60;
/** Crockford's 32: no I, L, O or U, so a code read aloud or copied by hand is not mistaken */
const ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ";
export const MESSAGE_MAX = 512 * 1024;

// What a socket nobody is paired with can spend: any stranger can open one, and the free plan's writes of a day are
// everybody's. The app's hello is under 20 KB (30/12/2026), and changes when the app does.
export const HELLO_MAX = 64 * 1024;
/** changed hellos of one app an hour */
const HELLOS = 6;
/** pairing codes an hour: for one app, paired or not, and for all the apps of one address */
const CODES_PAIRED = 20;
const CODES_UNPAIRED = 10;
const CODES_AT_ADDRESS = 30;
/** how long what a never-paired app left is kept */
const UNPAIRED_MS = 24 * 3600_000;

export interface Limits {
  callMs: number;
  confirmMs: number;
  /** calls of Claude sent at once, and a second after that; past it they wait their turn */
  burst: number;
  perSecond: number;
  /** calls with the app at once */
  pending: number;
  queueMax: number;
  /** the longest a call waits its turn: with [callMs] for the work, well under Claude's 240 s */
  queueWaitMs: number;
  /** a wait this long is worth telling Claude of, and not more often than [noteEveryMs] */
  noticeMs: number;
  noteEveryMs: number;
  /** brake.ts */
  repeats: number;
  waitingRepeats: number;
  stepRepeats: number;
  hourly: number;
}
/** Under Claude's 240 s, and above what the app's own calls take (40 s). Tests shorten them. */
export const LIMITS: Limits = {
  callMs: 60_000, confirmMs: 90_000, burst: 40, perSecond: 5, pending: 4, queueMax: 40, queueWaitMs: 90_000, noticeMs: 3000, noteEveryMs: 60_000, repeats: REPEATS, waitingRepeats: WAITING_REPEATS, stepRepeats: STEP_REPEATS, hourly: HOURLY_CALLS,
};

/** What the socket carries through hibernation for the brake: the last call and its answer, and the calls of each minute. */
type Run = { key: string; outcome: string; times: number };
type Carried = { app: string; at?: string; run?: Run; minutes?: [number, number][] };
type Asked = { method?: string; id?: unknown; params?: { name?: string; arguments?: unknown } };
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
  /** a test makes the storage fail as it does when the day's quota is spent */
  broken?: string;
  private readonly queue: Queued[] = [];
  private inFlight = 0;
  /** one that left the queue is still with the app: the next of the queue waits for it, so that they are done in order */
  private behind = false;
  private pumping?: ReturnType<typeof setTimeout>;
  private noted = 0;
  private run?: Run;
  private minutes?: [number, number][];
  /** refusals of a repeated call, or while paused, since the last one that went through */
  private refused = 0;

  // ---- the brake (brake.ts)

  // It looks at Claude's tools/call requests themselves, so that those that never reach the app count too: a tool that is not
  // there, arguments refused, no unit, no app. With an app connected, its socket carries the count through hibernation.

  private carried(): void {
    const kept = this.socket()?.deserializeAttachment() as Carried | undefined;
    this.run ??= kept?.run;
    this.minutes ??= kept?.minutes ?? [];
  }

  private keep() {
    const socket = this.socket();
    if (!socket) return;
    const { app, at } = socket.deserializeAttachment() as Carried;
    socket.serializeAttachment({ app, at, run: this.run, minutes: this.minutes });
  }

  private lately(): number {
    const from = Math.floor(Date.now() / 60_000) - 59;
    this.minutes = (this.minutes ?? []).filter(([m]) => m >= from);
    return this.minutes.reduce((all, [, n]) => all + n, 0);
  }

  /** The count a pause began at, when there is one: written once as it begins, gone once it ends. */
  private async pause(): Promise<number | undefined> {
    return this.ctx.storage.get<number>("paused");
  }

  /** What the call [key] of [tool] is refused with, or null when it may go on, counted. */
  private async brake(tool: string, key: string): Promise<string | null> {
    this.carried();
    const since = await this.pause();
    if (since !== undefined) return paused(since);
    const most = WAITS.has(tool) ? this.limits.waitingRepeats : STEPS.has(tool) ? this.limits.stepRepeats : this.limits.repeats;
    if (this.run?.key === key && this.run.times >= most) return repeating(this.run.times);
    const calls = this.lately();
    if (calls >= this.limits.hourly) {
      await this.ctx.storage.put("paused", calls);
      this.send(this.socket(), { t: "paused", count: calls });
      return paused(calls);
    }
    const now = Math.floor(Date.now() / 60_000);
    const last = this.minutes!.at(-1);
    if (last?.[0] === now) last[1]++;
    else this.minutes!.push([now, 1]);
    this.refused = 0;
    this.keep();
    return null;
  }

  /** How the call [key] was answered: the same again adds to its repetitions. */
  private ran(key: string, outcome: string) {
    this.run = this.run?.key === key && this.run.outcome === outcome ? { key, outcome, times: this.run.times + 1 } : { key, outcome, times: 1 };
    this.keep();
  }

  /** The person says to go on, or ends the access: the pause is over and the hour starts anew. */
  private async release() {
    this.minutes = [];
    this.run = undefined;
    this.refused = 0;
    // the socket's copy too: it is what comes back after a sleep
    this.keep();
    if ((await this.pause()) !== undefined) await this.ctx.storage.delete("paused");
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
    try {
      return await this.answer(request);
    } catch (e) {
      // the Worker answers Claude and the app; an app already connected is told on its socket
      if (quotaSpent(e)) this.tellSpent();
      throw e;
    }
  }

  private tellSpent() {
    this.send(this.socket(), { t: "quota", seconds: untilRenewed() });
  }

  private async offset(): Promise<number> {
    const kept = await this.ctx.storage.get<string>("app");
    return Number(kept ? JSON.parse(kept).utcOffset : 0) || 0;
  }

  private async answer(request: Request): Promise<Response> {
    const url = new URL(request.url);
    if (url.pathname === "/app/socket") {
      if (this.broken) throw new Error(this.broken);
      return this.accept(request.headers.get("x-app")!, addressOf(request));
    }
    const asked = request.method === "POST" ? ((await request.clone().json().catch(() => null)) as Asked | null) : null;
    // several requests in one would go past the brake; no client of today sends them
    if (Array.isArray(asked)) return new Response("One request at a time.", { status: 400 });
    let sent = false;
    try {
      if (this.broken) throw new Error(this.broken);
      if (request.headers.get("x-epoch") !== String((await this.state()).epoch)) {
        const about = `${this.env.RELAY_URL}/.well-known/oauth-protected-resource/mcp`;
        return new Response("This connection was revoked in HXpad.", { status: 401, headers: { "WWW-Authenticate": `Bearer error="invalid_token", resource_metadata="${about}"` } });
      }
      return await this.mcp(request, asked, () => (sent = true));
    } catch (e) {
      // a call that surely never left is answered here as not done; what else fails, the Worker says may have been done
      if (sent || asked?.method !== "tools/call") throw e;
      if (!quotaSpent(e)) return refusal(asked.id, NOT_SENT);
      this.tellSpent();
      return refusal(asked.id, spentText(await this.offset().catch(() => undefined)));
    }
  }

  // ---- the app's side

  private accept(app: string, at: string): Response {
    const [client, server] = Object.values(new WebSocketPair());
    // the brake's count goes over to the new socket: a reconnection is no new start
    this.carried();
    for (const old of this.ctx.getWebSockets("app")) this.drop(old, 4000, "replaced");
    this.ctx.acceptWebSocket(server!, ["app"]);
    server!.serializeAttachment({ app, at, run: this.run, minutes: this.minutes });
    return new Response(null, { status: 101, webSocket: client! });
  }

  private drop(socket: WebSocket, code: number, why: string) {
    try {
      socket.close(code, why);
    } catch {
      // closed already
    }
    this.lost(socket);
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
    if (m?.t === "hello" && data.length > HELLO_MAX) return this.drop(socket, 1009, "too large");
    const { app, at } = socket.deserializeAttachment() as Carried;
    try {
      await this.heardFrom(socket, app, at ?? "local", m);
    } catch (e) {
      if (!quotaSpent(e)) throw e;
      this.tellSpent();
    }
  }

  private async heardFrom(socket: WebSocket, app: string, at: string, m: any) {
    switch (m?.t) {
      case "hello": {
        const version = String(m.version ?? "").slice(0, 100);
        const tools = Array.isArray(m.tools) ? m.tools : [];
        const utcOffset = Math.trunc(Number(m.utcOffset) || 0) % 1440;
        await this.keepHello({ version, tools, utcOffset });
        this.send(socket, { t: "linked", linked: (await this.state()).linked });
        const since = await this.pause();
        this.send(socket, since === undefined ? { t: "resumed" } : { t: "paused", count: since });
        break;
      }
      case "code": {
        const { epoch, linked } = await this.state();
        const most = epoch || linked ? CODES_PAIRED : CODES_UNPAIRED;
        if (!(await gate(this.env).allow(`new:${app}`, most, 3600)) || !(await gate(this.env).allow(`newat:${at}`, CODES_AT_ADDRESS, 3600))) {
          return this.send(socket, { t: "code", error: "too_many" });
        }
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
      case "continue": {
        await this.release();
        this.send(socket, { t: "resumed" });
        break;
      }
      case "revoke": {
        await this.release();
        // with nothing paired there is nothing to end, and nothing is written
        const { epoch, linked } = await this.state();
        if (linked) await this.ctx.storage.put({ epoch: epoch + 1, linked: false });
        await gate(this.env).dropCode(app);
        for (const answer of this.pairs.values()) answer(false);
        this.unqueue();
        this.send(socket, { t: "linked", linked: false });
        break;
      }
    }
  }

  /**
   * The app's version and tools, written only when they changed, so that a tablet that reconnects often costs no writes; and
   * changed only a few times an hour, counted in the same record.
   */
  private async keepHello(said: { version: string; tools: unknown[]; utcOffset: number }) {
    const kept = await this.ctx.storage.get<string>("app");
    const was = kept ? JSON.parse(kept) : undefined;
    if (was && JSON.stringify({ version: was.version, tools: was.tools, utcOffset: was.utcOffset }) === JSON.stringify(said)) return;
    const hour = Math.floor(Date.now() / 3600_000);
    const changes = was?.hour === hour ? was.changes : 0;
    if (changes >= HELLOS) return;
    await this.ctx.storage.put("app", JSON.stringify({ ...said, hour, changes: changes + 1 }));
    const { epoch, linked } = await this.state();
    if (!epoch && !linked && (await this.ctx.storage.getAlarm()) === null) await this.ctx.storage.setAlarm(Date.now() + UNPAIRED_MS);
  }

  /** A day after it first said hello: one never paired is forgotten. One that was, its access ended or not, is kept. */
  override async alarm() {
    const { epoch, linked } = await this.state();
    if (epoch || linked) return;
    // an app still there connects again and says hello anew
    for (const socket of this.ctx.getWebSockets("app")) this.drop(socket, 1012, "not paired in a day");
    await this.ctx.storage.deleteAll();
  }

  override async webSocketClose(socket: WebSocket) {
    this.drop(socket, 1000, "closed");
  }

  override async webSocketError(socket: WebSocket) {
    this.drop(socket, 1011, "error");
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
    await this.release();
    this.send(socket, { t: "resumed" });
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
    const turn = await this.turn(socket, signal);
    try {
      if (signal?.aborted) throw new HxpadError(GIVEN_UP);
      if (socket !== this.socket()) throw new HxpadError(NOT_DONE);
      let result: unknown;
      try {
        if (this.broken) throw new Error(this.broken);
        result = await this.sent(socket, tool, args);
      } catch (e) {
        // what HXpad refused is in its own words, whatever they are
        if (e instanceof HxpadError || !quotaSpent(e)) throw e;
        this.tellSpent();
        throw new HxpadError(spentText(await this.offset().catch(() => undefined)));
      }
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

  private async mcp(request: Request, asked: Asked | null, sending: () => void): Promise<Response> {
    // no streams of its own: nothing to GET, and no session to DELETE
    if (request.method !== "POST") return new Response(null, { status: 405, headers: { Allow: "POST" } });
    let key: string | undefined;
    if (asked?.method === "tools/call") {
      const tool = String(asked.params?.name);
      key = await sha256(JSON.stringify([tool, asked.params?.arguments ?? {}]));
      const why = await this.brake(tool, key);
      if (why !== null) {
        const answer = refusal(asked.id, why);
        // said as the tool's answer a few times, then marked for the Worker to answer by itself
        if (++this.refused > TOLD) answer.headers.set("x-brake", (await this.pause()) === undefined ? "call" : "all");
        return answer;
      }
    }
    const server = await openServer(new RelayClient(this, request.signal), { without: NOT_HERE, note: NOTE });
    const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
    await server.connect(transport);
    sending();
    const answer = await transport.handleRequest(request);
    if (key) {
      const said = (await answer.clone().json().catch(() => null)) as { result?: unknown; error?: unknown } | null;
      this.ran(key, await sha256(JSON.stringify(said?.result ?? said?.error ?? null)));
    }
    return answer;
  }
}
