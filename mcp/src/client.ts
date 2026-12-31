// Talks to the HXpad app running on this computer: its local API on 127.0.0.1 (shared/…/Assistant.kt in the app).
// Every call carries the X-HXpad header and, once allowed on the app's screen, this computer's key. The key is only sent
// after the app proves it is the one that gave it: another program listening on the same port does not get it.

import { createHash, createHmac, randomBytes, timingSafeEqual } from "node:crypto";
import { chmod, mkdir, readFile, writeFile } from "node:fs/promises";
import { homedir } from "node:os";
import { dirname, join } from "node:path";
import { VERSION } from "./version.js";

/** The app listens on the first of these that is free. */
export const PORTS = [47831, 47832, 47833];

export interface Saved {
  client?: string;
  key?: string;
}

/** Where this computer's key is kept between sessions (or HXPAD_CONFIG). */
export function configPath(): string {
  return process.env.HXPAD_CONFIG ?? join(homedir(), ".config", "hxpad-mcp", "config.json");
}

export async function loadSaved(): Promise<Saved> {
  try {
    return JSON.parse(await readFile(configPath(), "utf8")) as Saved;
  } catch {
    return {};
  }
}

export async function save(s: Saved): Promise<void> {
  await mkdir(dirname(configPath()), { recursive: true });
  // the key lets a program edit presets: readable by this user only. The mode applies only to a new file, so it is set again
  await writeFile(configPath(), JSON.stringify(s, null, 2), { mode: 0o600 });
  await chmod(configPath(), 0o600);
}

/** A problem the assistant should explain to the person, with what to do. */
export class HxpadError extends Error {
  constructor(message: string, readonly status?: number) {
    super(message);
  }
}

/** The app went away with a call under way: what was asked may be done or not, and asking again could do it twice. */
export const CUT_OFF =
  "HXpad closed or stopped answering in the middle of this: it may have been done or not. Do not repeat it yet. Ask the person to open HXpad if it closed, " +
  "then see what was done (get_preset, job_status, or a list) and tell them.";

export const NOT_FOUND =
  "HXpad wasn't found on this computer. Ask the person to open HXpad (the computer version), then ⋮ → AI assistant → " +
  "Allow an AI assistant. It has to stay open. The Android app does not have this yet.";

/** Only this computer: the key never goes over a network. */
export function localAddress(url: string): string {
  let u: URL;
  try {
    u = new URL(url);
  } catch {
    throw new HxpadError(`HXPAD_URL is no address: ${url}`);
  }
  if (u.protocol !== "http:" || !["127.0.0.1", "localhost"].includes(u.hostname)) {
    throw new HxpadError(`HXPAD_URL must be on this computer (http://127.0.0.1:port), not ${url}.`);
  }
  return `http://${u.host}`;
}

export function proofFor(key: string, nonce: string, port: string): string {
  const digest = createHash("sha256").update(key).digest("hex");
  return createHmac("sha256", digest).update(`${nonce}:${port}`).digest("hex");
}

/** What HXpad has only from API 3 on. */
const NEEDS_API_3 = new Set(["get_footswitch_holds", "set_footswitch_hold", "tone3000_sign_in", "list_local_tones", "import_file"]);

/** One tool as the app tells it. */
export interface AppTool {
  name: string;
  title: string;
  description: string;
  inputSchema: Record<string, unknown>;
  annotations: Record<string, boolean>;
}

interface Found {
  url: string;
  /** it proved it holds this computer's key */
  known: boolean;
}

export class HxpadClient {
  url?: string;
  /** the API of the app that was found; 1 before it could choose where a preset is saved */
  api = 1;
  /** the version of the app that was found, for what it can do may change with it */
  version = "";

  constructor(private saved: Saved = {}, private readonly fixed?: string) {}

  static async fromEnv(): Promise<HxpadClient> {
    const url = process.env.HXPAD_URL;
    return new HxpadClient(await loadSaved(), url ? localAddress(url) : undefined);
  }

  private async request(url: string, path: string, init: RequestInit = {}, timeoutMs = 5000, signal?: AbortSignal): Promise<{ status: number; json: any }> {
    const limit = AbortSignal.timeout(timeoutMs);
    let res: Response;
    try {
      res = await fetch(url + path, {
        ...init,
        redirect: "error",
        // the version: the app tells the person when this package is too old for it
        headers: { "X-HXpad": "1", "X-HXpad-Package": VERSION, ...(init.headers as Record<string, string> | undefined) },
        signal: signal ? AbortSignal.any([limit, signal]) : limit,
      });
    } catch {
      if (signal?.aborted) throw new HxpadError("The call was cancelled.");
      if (limit.aborted) throw new HxpadError("HXpad took too long to answer. Check its screen, then call get_preset to see what was done.");
      throw new HxpadError(NOT_FOUND);
    }
    let json: any;
    try {
      json = await res.json();
    } catch {
      json = undefined;
    }
    return { status: res.status, json };
  }

  /** Looks for the app. The one that knows this computer's key comes before any other. */
  async find(again = false): Promise<Found> {
    const candidates = this.fixed ? [this.fixed] : PORTS.map((p) => `http://127.0.0.1:${p}`);
    let other: Found | undefined;
    for (const url of candidates) {
      const nonce = randomBytes(16).toString("hex");
      let r;
      try {
        r = await this.request(url, `/api/hello?client=${this.saved.client ?? ""}&nonce=${nonce}`, {}, 2000);
      } catch {
        continue;
      }
      if (r.status === 429) throw new HxpadError("HXpad is getting too many requests: wait a moment and try again.", 429);
      if (r.json?.app !== "HXpad") continue;
      const api = typeof r.json.api === "number" ? r.json.api : 1;
      const version = typeof r.json.version === "string" ? r.json.version : "";
      const proof = typeof r.json.proof === "string" ? r.json.proof : "";
      const wanted = this.saved.key ? proofFor(this.saved.key, nonce, new URL(url).port) : "";
      const known = !!wanted && proof.length === wanted.length && timingSafeEqual(Buffer.from(proof), Buffer.from(wanted));
      if (known) {
        this.api = api;
        this.version = version;
        this.url = url;
        return { url, known };
      }
      if (!other) {
        other = { url, known };
        this.api = api;
        this.version = version;
      }
    }
    if (!other) throw new HxpadError(NOT_FOUND);
    // another assistant's program may have been let in meanwhile, with the same file: its key is this computer's too
    if (!again) {
      const now = await loadSaved();
      if (now.key && now.key !== this.saved.key) {
        this.saved = now;
        return this.find(true);
      }
    }
    this.url = other.url;
    return other;
  }

  /** What the app itself says can be asked of it (from API 4 on); null when it is not there, or does not let this computer in yet. */
  async told(): Promise<{ version: string; tools: AppTool[] } | null> {
    try {
      if (!(await this.find()).known) return null;
      if (this.api < 4) return { version: this.version, tools: [] };
      const { tools } = await this.tool("tools");
      return { version: this.version, tools: Array.isArray(tools) ? tools : [] };
    } catch {
      return null;
    }
  }

  /** One tool of the app's. */
  async tool(name: string, args: Record<string, unknown> = {}, signal?: AbortSignal): Promise<any> {
    await this.awaitApproval();
    const found = await this.find();
    if (!found.known) throw new HxpadError("This computer isn't allowed in HXpad yet (or was removed there): use the hxpad_connect tool first.", 401);
    // an app before API 2 ignores the slot and would save over the preset's own: it is not asked at all
    if (name === "save_preset" && args.slot !== undefined && this.api < 2) {
      throw new HxpadError("This HXpad is older than hxpad-mcp and cannot choose where to save. Ask the person to update HXpad, or call save_preset without slot.");
    }
    if (NEEDS_API_3.has(name) && this.api < 3) {
      throw new HxpadError("This HXpad is older than hxpad-mcp and has no such tool. Ask the person to update HXpad (hxpad.app.br), then try again. Nothing was changed.");
    }
    // an older app asks on its own screen, and has nothing to be answered
    if (name === "answer_question" && this.api < 5) {
      throw new HxpadError("This HXpad is older than hxpad-mcp and asks on its own screen: ask the person to answer there, and to update HXpad.");
    }
    // it answered a moment ago: one that cannot be reached now went away with this call
    const r = await this.request(found.url, `/api/tool/${name}`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${this.saved.client}.${this.saved.key}` },
      body: JSON.stringify(args),
    }, 58000, signal).catch((e) => {
      throw e instanceof HxpadError && e.message === NOT_FOUND ? new HxpadError(CUT_OFF) : e;
    });
    if (r.status === 200) {
      if (!r.json) throw new HxpadError(CUT_OFF);
      return r.json.result;
    }
    if (r.status === 401) throw new HxpadError("HXpad no longer lets this computer in: use the hxpad_connect tool again.", 401);
    throw new HxpadError(r.json?.error ?? `HXpad answered ${r.status}.`, r.status);
  }

  /** The approval being waited for: it runs past the tool call, since assistants give up on a call after about a minute. */
  pending?: Promise<void>;
  private pendingCode = "";
  /** why the last request was not allowed, until a call has told it */
  private refusal?: unknown;

  /** Asks to come in. Returns the code the app shows, or null when this computer is allowed already. */
  async connect(name: string, waitMs = 120000): Promise<string | null> {
    // connecting twice while the request is on the screen is one request
    if (this.pending) return this.pendingCode;
    const found = await this.find();
    if (found.known) return null;
    const asked = await this.request(found.url, "/api/pair", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ name }),
    });
    const { id, code, error } = asked.json ?? {};
    if (asked.status !== 200 || !id) throw new HxpadError(error ?? `HXpad answered ${asked.status}.`, asked.status);
    this.pendingCode = String(code);
    this.refusal = undefined;
    const p: Promise<void> = this.waitApproval(found.url, String(id), waitMs).finally(() => {
      if (this.pending === p) this.pending = undefined;
    });
    this.pending = p;
    p.catch((e) => { this.refusal = e; }); // told once, by the call that waits on it or by the next one
    return this.pendingCode;
  }

  private async waitApproval(url: string, id: string, waitMs: number): Promise<void> {
    const until = Date.now() + waitMs;
    while (Date.now() < until) {
      const r = await this.request(url, `/api/pair?id=${encodeURIComponent(id)}`);
      if (r.status === 200 && r.json?.key) {
        this.saved = { client: String(r.json.client), key: String(r.json.key) };
        // what the system says of it names the person's folder: it is not told
        await save(this.saved).catch(() => {
          throw new HxpadError("HXpad allowed this computer, but its key could not be kept on the disk: it works now, and will be asked again the next time.");
        });
        return;
      }
      if (r.status === 403) throw new HxpadError("The request was denied on HXpad's screen.", 403);
      if (r.status === 404) throw new HxpadError("The request expired in HXpad: connect again.", 404);
      await new Promise((ok) => setTimeout(ok, 1000));
    }
    throw new HxpadError("Nobody answered on HXpad's screen: connect again.");
  }

  /** Waits a while for an approval under way, within one tool call's time. */
  async awaitApproval(maxMs = 40000): Promise<void> {
    if (!this.pending) {
      const e = this.refusal;
      this.refusal = undefined;
      if (e) throw e;
      return;
    }
    let timer: ReturnType<typeof setTimeout> | undefined;
    let waiting = true;
    try {
      await Promise.race([
        this.pending.then(() => { waiting = false; }),
        new Promise<void>((ok) => { timer = setTimeout(ok, maxMs); }),
      ]);
    } catch (e) {
      this.refusal = undefined;
      throw e;
    } finally {
      clearTimeout(timer);
    }
    if (waiting) throw new HxpadError("Still waiting for the person to tap Allow on HXpad's screen: ask them, then try again.");
  }
}
