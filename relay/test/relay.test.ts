// The relay in workerd, with the app played by a WebSocket here and Claude by plain requests.
import { SELF, env, evictDurableObject, runDurableObjectAlarm, runInDurableObject } from "cloudflare:test";
import { vi, describe, expect, it } from "vitest";
import { TOLD } from "../src/brake.js";
import { addressOf, sha256, type Env } from "../src/env.js";
import { CUT_OFF } from "../../mcp/src/client.js";

const URL_ = "https://relay.test";
const CALLBACK = "https://claude.ai/api/mcp/auth_callback";
const bindings = env as unknown as Env;
let next = 1;
const address = () => `10.0.${(next >> 8) & 255}.${next++ & 255}`;
const b64 = (b: Uint8Array) => btoa(String.fromCharCode(...b)).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
const random = (n = 32) => b64(crypto.getRandomValues(new Uint8Array(n)));

/** The app: connects, says hello, answers calls with [answer], and allows or denies a pairing. */
class FakeApp {
  readonly got: any[] = [];
  readonly calls: any[] = [];
  answer: (call: any) => object | null = (c) => ({ ok: true, result: { from: this.name, tool: c.tool, args: c.args } });
  allow = true;
  closed = 0;
  private constructor(readonly name: string, readonly secret: string, readonly ws: WebSocket) {}

  static async open(name: string, secret = random(), from = address()) {
    const r = await SELF.fetch(`${URL_}/app/socket`, { headers: { Upgrade: "websocket", Authorization: `Bearer ${secret}`, "CF-Connecting-IP": from } });
    expect(r.status).toBe(101);
    const app = new FakeApp(name, secret, r.webSocket!);
    app.ws.accept();
    app.ws.addEventListener("close", (e) => void (app.closed = e.code));
    app.ws.addEventListener("message", (e) => {
      const m = JSON.parse(e.data as string);
      app.got.push(m);
      if (m.t === "pair") app.send({ t: "pair", id: m.id, yes: app.allow });
      if (m.t === "call") {
        app.calls.push(m);
        const a = app.answer(m);
        if (a) app.send({ t: "result", id: m.id, ...a });
      }
    });
    app.send({ t: "hello", version: "test", tools: [
      { name: "set_tempo", title: "Set the tempo", description: "d", inputSchema: { type: "object", properties: { bpm: { type: "number" } } }, annotations: {} },
      { name: "export_file", title: "x", description: "x", inputSchema: { type: "object" }, annotations: {} },
    ] });
    await app.next("linked");
    return app;
  }
  send(m: unknown) { this.ws.send(JSON.stringify(m)); }
  async until(f: () => unknown) {
    for (let i = 0; i < 200 && !f(); i++) await new Promise((ok) => setTimeout(ok, 10));
    expect(f()).toBeTruthy();
  }
  async next(t: string) {
    await this.until(() => this.got.some((m) => m.t === t));
    return this.got.splice(this.got.findIndex((m) => m.t === t), 1)[0];
  }
  async code(): Promise<string> {
    this.send({ t: "code" });
    return (await this.next("code")).code;
  }
}

const register = (redirect = CALLBACK) =>
  SELF.fetch(`${URL_}/register`, {
    method: "POST",
    headers: { "Content-Type": "application/json", "CF-Connecting-IP": address() },
    body: JSON.stringify({ client_name: "Claude", redirect_uris: [redirect], token_endpoint_auth_method: "none" }),
  });
const cookies = (r: Response) => r.headers.getSetCookie().map((c) => c.split(";")[0]).join("; ");

/** The browser's part of the flow up to the form. */
async function opened(asked: Record<string, string> = {}) {
  const { client_id } = (await (await register()).json()) as { client_id: string };
  const verifier = random();
  const challenge = b64(new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(verifier))));
  const q = new URLSearchParams({ response_type: "code", client_id, redirect_uri: CALLBACK, state: "s1", code_challenge: challenge, code_challenge_method: "S256", resource: `${URL_}/mcp` });
  const r = await SELF.fetch(`${URL_}/authorize?${q}`, { headers: asked });
  const html = await r.text();
  expect(r.status, html).toBe(200);
  return { client_id, verifier, html, cookie: cookies(r), ip: address() };
}

function submit(flow: { html: string; cookie: string; ip: string }, code: string, extra: Record<string, string> = {}) {
  const field = (n: string) => new RegExp(`name="${n}" value="([^"]*)"`).exec(flow.html)![1]!;
  return SELF.fetch(`${URL_}/authorize`, {
    method: "POST",
    redirect: "manual",
    headers: { "Content-Type": "application/x-www-form-urlencoded", Cookie: flow.cookie, Origin: URL_, "CF-Connecting-IP": flow.ip, ...extra },
    body: new URLSearchParams({ handle: field("handle"), number: field("number"), code, decision: "approve" }),
  });
}

const token = (body: Record<string, string>) =>
  SELF.fetch(`${URL_}/token`, { method: "POST", headers: { "Content-Type": "application/x-www-form-urlencoded" }, body: new URLSearchParams(body) });

async function pair(app: FakeApp) {
  const flow = await opened();
  const r = await submit(flow, await app.code());
  expect(r.status, await r.clone().text()).toBe(302);
  const to = new URL(r.headers.get("Location")!);
  expect(to.origin + to.pathname).toBe(CALLBACK);
  expect(to.searchParams.get("state")).toBe("s1");
  const t = await token({ grant_type: "authorization_code", code: to.searchParams.get("code")!, client_id: flow.client_id, redirect_uri: CALLBACK, code_verifier: flow.verifier, resource: `${URL_}/mcp` });
  expect(t.status, await t.clone().text()).toBe(200);
  return { ...((await t.json()) as { access_token: string; refresh_token: string }), client_id: flow.client_id };
}

let ids = 1;
const mcp = (access: string, method: string, params: object = {}, headers: Record<string, string> = {}) =>
  SELF.fetch(`${URL_}/mcp`, {
    method: "POST",
    headers: { "Content-Type": "application/json", Accept: "application/json, text/event-stream", "MCP-Protocol-Version": "2025-11-25", Authorization: `Bearer ${access}`, ...headers },
    body: JSON.stringify({ jsonrpc: "2.0", id: ids++, method, params }),
  });
async function call(access: string, name: string, args: object = {}) {
  const r = await mcp(access, "tools/call", { name, arguments: args });
  expect(r.status, await r.clone().text()).toBe(200);
  const { result } = (await r.json()) as any;
  return { text: result.content[0].text as string, isError: !!result.isError };
}
const names = async (access: string) => ((await (await mcp(access, "tools/list")).json()) as any).result.tools.map((t: any) => t.name);
const appObject = async (app: FakeApp) => bindings.APPS.get(bindings.APPS.idFromName(await sha256(app.secret)));
const gateObject = () => bindings.GATE.get(bindings.GATE.idFromName("gate"));

describe("discovery", () => {
  it("answers 401 with where to sign in, all of it under the one address, S256 only", async () => {
    const r = await mcp("nothing", "tools/list");
    expect(r.status).toBe(401);
    const at = /resource_metadata="([^"]+)"/.exec(r.headers.get("WWW-Authenticate")!)![1]!;
    expect(at.startsWith(`${URL_}/`)).toBe(true);
    const resource = (await (await SELF.fetch(at)).json()) as any;
    expect(resource.resource).toBe(`${URL_}/mcp`);
    expect(resource.authorization_servers).toEqual([URL_]);
    const as = (await (await SELF.fetch(`${URL_}/.well-known/oauth-authorization-server`)).json()) as any;
    expect(as.issuer).toBe(URL_);
    expect(as.code_challenge_methods_supported).toEqual(["S256"]);
    expect(as.registration_endpoint).toBe(`${URL_}/register`);
    expect((await SELF.fetch("https://hxpad-relay.someone.workers.dev/mcp")).status).toBe(421);
  });

  it("registers Claude's callback and no other, and takes no other metadata document", async () => {
    expect((await register()).status).toBe(201);
    for (const other of ["https://evil.example/cb", "https://claude.ai/api/mcp/auth_callback/x", "http://localhost:1/callback"]) expect((await register(other)).status).toBe(400);
    const r = await SELF.fetch(`${URL_}/authorize?response_type=code&client_id=${encodeURIComponent("https://evil.example/c.json")}&redirect_uri=${encodeURIComponent(CALLBACK)}`);
    expect(r.status).toBe(400);
  });
});

describe("pairing and calls", () => {
  it("pairs, lists, reads and edits", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    expect((await mcp(access_token, "initialize", { protocolVersion: "2025-11-25", capabilities: {}, clientInfo: { name: "c", version: "1" } })).status).toBe(200);
    const listed = await names(access_token);
    expect(listed).toContain("get_preset");
    expect(listed).toContain("set_tempo");
    for (const gone of ["export_file", "import_file", "measure_start", "list_local_tones"]) expect(listed).not.toContain(gone);
    expect(JSON.parse((await call(access_token, "get_preset")).text).tool).toBe("get_preset");
    expect(JSON.parse((await call(access_token, "set_tempo", { bpm: 90 })).text)).toMatchObject({ tool: "set_tempo", args: { bpm: 90 } });
  });

  it("shows the same number on both sides, and a no on the app ends it", async () => {
    const app = await FakeApp.open("A");
    app.allow = false;
    const flow = await opened();
    const r = await submit(flow, await app.code());
    expect(r.status).toBe(400);
    expect(await r.text()).toContain("not allowed on HXpad");
    expect(flow.html).toContain(app.got.find((m) => m.t === "pair").number);
  });

  it("refuses a wrong, a replaced, an expired and a used code", async () => {
    const app = await FakeApp.open("A");
    const old = await app.code();
    const code = await app.code();
    for (const bad of ["AAAAA-AAAAA", old]) expect((await submit(await opened(), bad)).status).toBe(400);
    await runInDurableObject(gateObject(), (_, state) => void state.storage.sql.exec("UPDATE codes SET exp = 1"));
    expect((await submit(await opened(), code)).status).toBe(400);
    const fresh = await app.code();
    expect((await submit(await opened(), fresh.toLowerCase().replace("-", " "))).status).toBe(302);
    expect((await submit(await opened(), fresh)).status).toBe(400);
  });

  it("stops an address after five wrong codes, even with the right one then", async () => {
    const app = await FakeApp.open("A");
    const ip = address();
    for (let i = 0; i < 5; i++) expect((await submit({ ...(await opened()), ip }, "AAAAA-AAAA" + i)).status).toBe(400);
    expect((await submit({ ...(await opened()), ip }, await app.code())).status).toBe(429);
    expect(app.got.some((m) => m.t === "pair")).toBe(false);
  });

  it("takes one try for each sign-in, within its three minutes", async () => {
    const app = await FakeApp.open("A");
    const once = await opened();
    expect((await submit(once, "AAAAA-AAAAA")).status).toBe(400);
    expect((await submit(once, await app.code())).status).toBe(400);
    const late = await opened();
    const code = await app.code();
    vi.useFakeTimers({ toFake: ["Date"], now: Date.now() + 200_000 });
    const r = await submit(late, code).finally(() => vi.useRealTimers());
    expect(r.status).toBe(400);
    expect(await r.text()).toContain("open for too long");
    expect(app.got.some((m) => m.t === "pair")).toBe(false);
  });

  it("says first who gets control, in Portuguese or English as the browser asks", async () => {
    for (const [accept, lang, warning, only] of [
      [undefined, "en", "Whoever opened this page gets control of your HX Stomp.", "just now, in your own Claude"],
      ["pt-BR,pt;q=0.9,en;q=0.8", "pt-BR", "Quem abriu esta página passa a controlar o seu HX Stomp.", "agora há pouco, no seu próprio Claude"],
      ["de, en;q=0.9, pt;q=0.5", "en", "Whoever opened this page", "your own Claude"],
    ] as const) {
      const { html } = await opened(accept ? { "Accept-Language": accept } : {});
      expect(html).toContain(`<html lang="${lang}">`);
      expect(html.indexOf(warning)).toBeGreaterThan(0);
      expect(html.indexOf(warning)).toBeLessThan(html.indexOf('name="code"'));
      expect(html).toContain(only);
    }
  });

  it("runs no script but its own, and loads nothing from outside", async () => {
    const { html } = await opened();
    const nonce = /<script nonce="([^"]+)">/.exec(html)![1]!;
    const other = /<script nonce="([^"]+)">/.exec((await opened()).html)![1]!;
    expect(nonce).not.toBe(other);
    expect(html).not.toMatch(/(src|href)=/);
    // Enter in the code's field sends the form's first button: it has to be the one that goes on
    expect(html.match(/<button[^>]*value="(\w+)"/)![1]).toBe("approve");
  });

  it("takes the form only from the browser that opened it, and from this page", async () => {
    const app = await FakeApp.open("A");
    const code = await app.code();
    const flow = await opened();
    expect((await submit({ ...flow, cookie: "" }, code)).status).toBe(400);
    expect((await submit(flow, code, { Origin: "https://evil.example" })).status).toBe(403);
    expect(app.got.some((m) => m.t === "pair")).toBe(false);
  });
});

describe("one person's token never reaches another's app", () => {
  it("routes by the token alone", async () => {
    const a = await FakeApp.open("A");
    const b = await FakeApp.open("B");
    const ta = await pair(a);
    const tb = await pair(b);
    for (const [access, mine, other] of [[ta.access_token, "A", b], [tb.access_token, "B", a]] as const) {
      // every place a client could try to name the other app
      const id = await sha256(other.secret);
      const r = await mcp(access, "tools/call", { name: "get_preset", arguments: { app: id }, _meta: { app: id } }, { "x-app": id, "MCP-Session-Id": id });
      expect(JSON.parse(((await r.json()) as any).result.content[0].text).from).toBe(mine);
    }
    expect([a.calls.length, b.calls.length]).toEqual([1, 1]);
  });
});

describe("revoked, offline, dropped, hibernated", () => {
  it("revoking ends the access and the refresh token at once", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    app.got.length = 0;
    app.send({ t: "revoke" });
    expect((await app.next("linked")).linked).toBe(false);
    expect((await mcp(t.access_token, "tools/call", { name: "get_preset", arguments: {} })).status).toBe(401);
    const again = await token({ grant_type: "refresh_token", refresh_token: t.refresh_token, client_id: t.client_id });
    expect(((await again.json()) as any).error).toBe("invalid_grant");
    expect(app.calls.length).toBe(0);
  });

  it("changes the refresh token at each use, and an older one dies", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    const use = async (refresh_token: string) => (await (await token({ grant_type: "refresh_token", refresh_token, client_id: t.client_id })).json()) as any;
    const second = await use(t.refresh_token);
    expect(second.refresh_token).not.toBe(t.refresh_token);
    const third = await use(second.refresh_token);
    expect(third.access_token).toBeTruthy();
    expect((await use(t.refresh_token)).error).toBe("invalid_grant");
  });

  it("says so when the app is closed, and keeps its tools listed", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    app.ws.close(1000, "bye");
    await new Promise((ok) => setTimeout(ok, 100));
    const r = await call(access_token, "get_preset");
    expect(r.isError).toBe(true);
    expect(r.text).toContain("isn't connected");
    expect(await names(access_token)).toContain("set_tempo");
  });

  it("says the call may or may not have been done when the socket drops in the middle", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    app.answer = () => { app.ws.close(1000, "gone"); return null; };
    expect(await call(access_token, "set_tempo", { bpm: 90 })).toEqual({ text: CUT_OFF, isError: true });
  });

  it("gives up on a call the app never answers", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    await runInDurableObject(await appObject(app), (o) => void ((o as any).limits.callMs = 200));
    app.answer = () => null;
    expect((await call(access_token, "get_preset")).text).toContain("took too long");
  });

  it("goes on after the object is put to sleep, with the socket kept", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    await evictDurableObject(await appObject(app));
    expect(JSON.parse((await call(access_token, "get_preset")).text).from).toBe("A");
    await evictDurableObject(await appObject(app));
    expect(await app.code()).toMatch(/^\w{5}-\w{5}$/);
    expect(app.closed).toBe(0);
  });

  it("gives the first socket's place to a second of the same app", async () => {
    const first = await FakeApp.open("first");
    const { access_token } = await pair(first);
    await FakeApp.open("second", first.secret);
    await first.until(() => first.closed === 4000);
    expect(JSON.parse((await call(access_token, "get_preset")).text).from).toBe("second");
  });
});

describe("limits", () => {
  it("refuses a request or a message that is too large", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    expect((await mcp(access_token, "tools/call", { name: "set_tempo", arguments: { bpm: 1, x: "a".repeat(40_000) } })).status).toBe(413);
    app.answer = () => ({ ok: true, result: "a".repeat(600 * 1024) });
    expect((await call(access_token, "get_preset")).text).toBe(CUT_OFF);
    await app.until(() => app.closed === 1009);
  });

  it("lets no web page in, and no socket without a good secret", async () => {
    expect((await mcp("x", "ping", {}, { Origin: "https://evil.example" })).status).toBe(403);
    const socket = (h: Record<string, string>, q = "") => SELF.fetch(`${URL_}/app/socket${q}`, { headers: { Upgrade: "websocket", ...h } });
    expect((await socket({})).status).toBe(401);
    expect((await socket({ Authorization: "Bearer short" })).status).toBe(401);
    expect((await socket({ Authorization: `Bearer ${random()}`, Origin: "https://claude.ai" })).status).toBe(403);
    expect((await socket({}, `?secret=${random()}`)).status).toBe(401);
  });

  it("keeps no token, no code and no secret as they are, and nothing of a call", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    await call(t.access_token, "set_tempo", { bpm: 137 });
    const code = (await app.code()).replace("-", "");
    const kept = await runInDurableObject(gateObject(), (_, state) =>
      JSON.stringify([state.storage.sql.exec("SELECT * FROM kv").toArray(), state.storage.sql.exec("SELECT * FROM codes").toArray()]));
    for (const secret of [t.access_token, t.refresh_token, code, app.secret]) expect(kept).not.toContain(secret.split(":").pop());
    const own = await runInDurableObject(await appObject(app), async (_, state) => Object.fromEntries(await state.storage.list()));
    expect(Object.keys(own).sort()).toEqual(["app", "epoch", "linked"]);
    expect(JSON.stringify(own)).not.toContain("137");
  });
});

describe("a client named in a Basic header", () => {
  it("passes the same check", async () => {
    const basic = (text: string) => SELF.fetch(`${URL_}/token`, {
      method: "POST",
      headers: { "Content-Type": "application/x-www-form-urlencoded", Authorization: `Basic ${btoa(text)}` },
      body: new URLSearchParams({ grant_type: "refresh_token", refresh_token: "a:b:c" }),
    });
    for (const id of [`${encodeURIComponent("https://evil.example/c.json")}:`, "https://evil.example/c.json:", "%zz:"]) {
      const r = await basic(id);
      expect(r.status, id).toBe(400);
      expect(await r.text()).toBe("Only Claude can be connected to this relay.");
    }
    // a registered client's own goes to the library, which says what is wrong with the grant
    const { client_id } = (await (await register()).json()) as { client_id: string };
    expect(await (await basic(`${client_id}:`)).text()).not.toContain("Only Claude");
  });
});

describe("guessing does not lock everybody out", () => {
  it("goes on for others after forty addresses used up their tries", async () => {
    const gate = gateObject();
    for (let a = 0; a < 40; a++) for (let i = 0; i < 6; i++) await gate.takeCode("nothing", `198.51.100.${a}`);
    expect(await gate.takeCode("nothing", "198.51.100.0")).toBe("too_many");
    const app = await FakeApp.open("A");
    await pair(app);
  });

  it("counts one IPv6 network as one address", () => {
    const of = (ip: string) => addressOf(new Request("https://x", { headers: { "CF-Connecting-IP": ip } }));
    expect(of("2001:db8:1:2:aaaa::1")).toBe(of("2001:0db8:0001:0002:bbbb:cccc:dddd:eeee"));
    expect(of("2001:db8::1")).toBe("2001:db8:0:0");
    expect(of("2001:db8:1:3::1")).not.toBe(of("2001:db8:1:2::1"));
    expect(of("203.0.113.7")).toBe("203.0.113.7");
  });
});

/** Sets the limits of [app]'s object. */
async function limit(app: FakeApp, limits: Record<string, number>): Promise<void> {
  const run = runInDurableObject as unknown as (stub: unknown, work: (object: any) => void) => Promise<void>;
  await run(await appObject(app), (o) => void Object.assign(o.limits, limits));
}
const sent = (app: FakeApp) => app.calls.map((c) => c.args.bpm);
const done = (app: FakeApp, i: number) => app.send({ t: "result", id: app.calls[i].id, ok: true, result: { n: i } });
const rest = () => new Promise((ok) => setTimeout(ok, 150));
const waiting = async (app: FakeApp) => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any) => T) => Promise<T>;
  return run(await appObject(app), (o) => o.queue.length as number);
};
/** A connected app that answers only when told to, paired, with one call at a time. */
async function held(limits: Record<string, number> = {}) {
  const app = await FakeApp.open("A");
  const t = await pair(app);
  app.answer = () => null;
  await limit(app, { pending: 1, ...limits });
  const ask = (bpm: number) => call(t.access_token, "set_tempo", { bpm });
  return { app, t, ask };
}

describe("too many at once wait their turn", () => {
  it("does them one after another, in the order they came: an edit behind another is applied second", async () => {
    const { app, ask } = await held();
    const answers = [ask(1)];
    await app.until(() => app.calls.length === 1);
    for (const [bpm, behind] of [[2, 1], [3, 2]] as const) {
      answers.push(ask(bpm));
      await vi.waitFor(async () => expect(await waiting(app)).toBe(behind));
    }
    await rest();
    expect(sent(app)).toEqual([1]);
    done(app, 0);
    await app.until(() => app.calls.length === 2);
    await rest();
    expect(sent(app)).toEqual([1, 2]);
    done(app, 1);
    await app.until(() => app.calls.length === 3);
    done(app, 2);
    expect((await Promise.all(answers)).map((r) => [r.isError, JSON.parse(r.text).n])).toEqual([[false, 0], [false, 1], [false, 2]]);
    expect(sent(app)).toEqual([1, 2, 3]);
  });

  it("holds what is past the rate, instead of refusing it, and says so once in a while", async () => {
    const { app, ask } = await held({ pending: 4, burst: 1, perSecond: 20, noticeMs: 1 });
    await (runInDurableObject as unknown as (stub: unknown, work: (object: any) => void) => Promise<void>)(await appObject(app), (o) => void (o.tokens = 1));
    app.answer = (c) => ({ ok: true, result: { bpm: c.args.bpm } });
    const all = await Promise.all([ask(1), ask(2), ask(3), ask(4)]);
    expect(all.every((r) => !r.isError)).toBe(true);
    // sent at the same moment: which arrived first is not the test's to say
    expect(sent(app).sort()).toEqual([1, 2, 3, 4]);
    expect(all.filter((r) => r.text.includes("HXpad on a computer has no queue"))).toHaveLength(1);
  });

  it("never sends a call whose asker gave up while it waited", async () => {
    const { app, t, ask } = await held();
    const first = ask(1);
    await app.until(() => app.calls.length === 1);
    const gone = new AbortController();
    const second = SELF.fetch(`${URL_}/mcp`, {
      method: "POST",
      signal: gone.signal,
      headers: { "Content-Type": "application/json", Accept: "application/json, text/event-stream", "MCP-Protocol-Version": "2025-11-25", Authorization: `Bearer ${t.access_token}` },
      body: JSON.stringify({ jsonrpc: "2.0", id: 999, method: "tools/call", params: { name: "set_tempo", arguments: { bpm: 2 } } }),
    }).catch(() => "gone");
    await vi.waitFor(async () => expect(await waiting(app)).toBe(1));
    gone.abort();
    await second;
    await vi.waitFor(async () => expect(await waiting(app)).toBe(0));
    done(app, 0);
    await first;
    await rest();
    expect(sent(app)).toEqual([1]);
  });

  it("says it is busy, with nothing done, when the queue is full or the wait too long", async () => {
    const { app, ask } = await held({ queueMax: 1, queueWaitMs: 300 });
    const first = ask(1);
    await app.until(() => app.calls.length === 1);
    const second = ask(2);
    await vi.waitFor(async () => expect(await waiting(app)).toBe(1));
    const third = await ask(3);
    expect(third).toMatchObject({ isError: true });
    expect(third.text).toContain("was not done");
    // and the one in the queue waited its longest
    expect((await second).text).toContain("was not done");
    done(app, 0);
    await first;
    await rest();
    expect(sent(app)).toEqual([1]);
  });

  it("tells those waiting when the socket drops that theirs was not done, unlike the one under way", async () => {
    const { app, ask } = await held();
    const first = ask(1);
    await app.until(() => app.calls.length === 1);
    const second = ask(2);
    await vi.waitFor(async () => expect(await waiting(app)).toBe(1));
    app.ws.close(1000, "gone");
    expect((await first).text).toBe(CUT_OFF);
    expect(await second).toEqual({ text: expect.stringContaining("it was not done"), isError: true });
    expect(sent(app)).toEqual([1]);
  });
});

const SPENT = "Exceeded allowed volume of requests in Durable Objects free tier.";
/** Makes an object fail as the runtime does once the day's quota is spent (or whole again). */
async function broken(object: unknown, why: string | undefined) {
  const run = runInDurableObject as unknown as (stub: unknown, work: (object: any) => void) => Promise<void>;
  await run(object, (o) => void (o.broken = why));
}

describe("Cloudflare's quota for the day", () => {
  it("is told to the app's connection by a header, with the seconds to 00:00 UTC", async () => {
    await broken(gateObject(), SPENT);
    const r = await SELF.fetch(`${URL_}/app/socket`, { headers: { Upgrade: "websocket", Authorization: `Bearer ${random()}`, "CF-Connecting-IP": address() } });
    await broken(gateObject(), undefined);
    expect(r.status).toBe(503);
    expect(r.headers.get("x-hxpad-quota")).toBe("spent");
    expect(Number(r.headers.get("Retry-After"))).toBeGreaterThan(0);
    expect(Number(r.headers.get("Retry-After"))).toBeLessThanOrEqual(86_400);
  });

  it("is told to Claude by the Worker when an object cannot answer, and another failure is not taken for it", async () => {
    const app = await FakeApp.open("A");
    const { access_token } = await pair(app);
    await broken(await appObject(app), SPENT);
    const refused = await call(access_token, "set_tempo");
    expect(refused.isError).toBe(true);
    expect(refused.text).toContain("free quota for today");
    expect(refused.text).toContain("00:00 UTC");
    expect(refused.text).toContain("HXpad on a computer does not go through the relay");
    await app.until(() => app.got.some((m) => m.t === "quota"));
    expect((await mcp(access_token, "tools/list")).headers.get("x-hxpad-quota")).toBe("spent");
    await broken(await appObject(app), "something else broke");
    const other = await mcp(access_token, "tools/list");
    expect(other.status).toBe(503);
    expect(other.headers.get("x-hxpad-quota")).toBeNull();
    expect(app.calls).toHaveLength(0);
  });

  it("running out in the middle of a call is said in its answer, with the hour on the device, and to the app", async () => {
    const app = await FakeApp.open("A");
    app.send({ t: "hello", version: "test", utcOffset: -180, tools: [{ name: "set_tempo", title: "t", description: "d", inputSchema: { type: "object", properties: {} }, annotations: {} }] });
    const { access_token } = await pair(app);
    app.answer = () => null;
    // held in the queue behind one under way: the quota runs out before its turn
    await limit(app, { pending: 1 });
    const first = call(access_token, "set_tempo");
    await app.until(() => app.calls.length === 1);
    const second = call(access_token, "set_tempo");
    await vi.waitFor(async () => expect(await waiting(app)).toBe(1));
    await broken(await appObject(app), SPENT);
    done(app, 0);
    expect((await second).text).toContain("00:00 UTC (21:00 on the device)");
    await first;
    await app.until(() => app.got.some((m) => m.t === "quota"));
    expect(app.calls).toHaveLength(1);
  });

  it("is told to an app already connected when what it asks cannot be done", async () => {
    const app = await FakeApp.open("A");
    await broken(gateObject(), SPENT);
    app.send({ t: "code" });
    await app.until(() => app.got.some((m) => m.t === "quota"));
    await broken(gateObject(), undefined);
    expect(app.got.find((m) => m.t === "quota").seconds).toBeGreaterThan(0);
    expect(app.closed).toBe(0);
  });

});

describe("the brake for an assistant in a loop", () => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any, state: DurableObjectState) => T) => Promise<T>;
  async function paired(limits: Record<string, number> = {}) {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    app.answer = (c) => ({ ok: true, result: { same: c.tool } });
    await limit(app, { burst: 10_000, perSecond: 10_000, ...limits });
    await run(await appObject(app), (o) => void (o.tokens = 10_000));
    return { app, t, ask: (tool = "set_tempo", bpm = 1) => call(t.access_token, tool, { bpm }) };
  }
  const raw = (access: string, bpm: number) => mcp(access, "tools/call", { name: "set_tempo", arguments: { bpm } });

  it("does not send the same call with the same answer an eleventh time, until another goes between", async () => {
    const { app, ask } = await paired();
    for (let i = 0; i < 10; i++) expect((await ask()).isError).toBe(false);
    const eleventh = await ask();
    expect(eleventh).toMatchObject({ isError: true });
    expect(eleventh.text).toContain("10 times in a row");
    expect(app.calls).toHaveLength(10);
    expect((await ask("set_tempo", 2)).isError).toBe(false);
    expect((await ask()).isError).toBe(false);
    // nine and another between, over and over: never touched
    for (let round = 0; round < 3; round++) {
      for (let i = 0; i < 9; i++) expect((await ask("set_tempo", 5)).isError).toBe(false);
      expect((await ask("set_tempo", 6)).isError).toBe(false);
    }
  });

  it("lets a call whose answer changes, and one that waits for the person, go on", async () => {
    const { app, t } = await paired();
    let n = 0;
    app.answer = () => ({ ok: true, result: { n: n++ } });
    for (let i = 0; i < 15; i++) expect((await call(t.access_token, "get_preset")).isError).toBe(false);
    app.answer = () => ({ ok: true, result: { state: "waiting" } });
    for (let i = 0; i < 40; i++) expect((await call(t.access_token, "job_status")).isError).toBe(false);
    expect((await call(t.access_token, "job_status")).isError).toBe(true);
  });

  it("lets as many steps be undone, and done again, as the app keeps, and still stops an endless series", async () => {
    const { app, t } = await paired();
    app.answer = () => ({ ok: true, result: { ok: true } });
    for (const tool of ["undo", "redo"]) {
      app.calls.length = 0;
      for (let i = 0; i < 15; i++) {
        const got = await call(t.access_token, tool, { preset: 5 });
        expect(got.isError, `${tool} ${i + 1}: ${got.text}`).toBe(false);
      }
      for (let i = 15; i < 50; i++) expect((await call(t.access_token, tool, { preset: 5 })).isError, `${tool} ${i + 1}`).toBe(false);
      expect((await call(t.access_token, tool, { preset: 5 })).text).toContain("50 times in a row");
      expect(app.calls).toHaveLength(50);
    }
  });

  it("counts undone steps in the hour like any other call", async () => {
    const { app, t } = await paired({ hourly: 12 });
    app.answer = () => ({ ok: true, result: { ok: true } });
    for (let i = 0; i < 12; i++) expect((await call(t.access_token, "undo", { preset: 5 })).text).not.toContain("times in a row");
    expect((await call(t.access_token, "undo", { preset: 5 })).text).toContain("Paused, nothing was done: 12 requests");
    expect(app.calls).toHaveLength(12);
  });

  it("answers one that insists with 429 from the Worker alone, and lets its other calls through", async () => {
    const { app, t, ask } = await paired({ repeats: 2 });
    await ask();
    await ask();
    for (let i = 0; i < TOLD; i++) expect((await ask()).isError).toBe(true);
    const fourth = await raw(t.access_token, 1);
    expect(fourth.status).toBe(429);
    expect(fourth.headers.get("Retry-After")).toBe("60");
    // the Worker answers by itself: the app's object, made to fail, is not asked
    await broken(await appObject(app), "not asked");
    expect((await raw(t.access_token, 1)).status).toBe(429);
    await broken(await appObject(app), undefined);
    expect((await ask("set_tempo", 9)).isError).toBe(false);
  });

  it("never touches a long ordinary session of 200 mixed calls", async () => {
    const { app, t } = await paired();
    app.answer = (c) => ({ ok: true, result: c.tool === "set_tempo" ? { ok: true } : { blocks: [1, 2] } });
    for (let i = 0; i < 200; i++) {
      const tool = ["get_preset", "set_tempo", "list_presets", "get_preset", "job_status"][i % 5]!;
      // the flood guard of the app's socket (200 messages in 10 s) is not what is looked at: no real session is this fast
      if (i === 150) await run(await appObject(app), (o) => void (o.heard = 0));
      const got = await call(t.access_token, tool, i % 3 ? { bpm: i % 7 } : {});
      expect(got.isError, `call ${i} ${got.text}`).toBe(false);
    }
    expect(app.calls).toHaveLength(200);
    expect(app.got.some((m) => m.t === "paused")).toBe(false);
  }, 60_000);

  it("pauses at the hour's number, keeps the pause through hibernation and a reconnection, and goes on when told", async () => {
    const { app, t, ask } = await paired({ hourly: 3 });
    for (let i = 0; i < 3; i++) expect((await ask("set_tempo", i)).isError).toBe(false);
    const held = await ask("set_tempo", 3);
    expect(held.text).toContain("Paused, nothing was done: 3 requests");
    await app.until(() => app.got.some((m) => m.t === "paused" && m.count === 3));
    expect(app.calls).toHaveLength(3);
    const object = await appObject(app);
    await evictDurableObject(object as any);
    expect((await ask("set_tempo", 4)).text).toContain("Paused");
    app.ws.close(1000);
    const back = await FakeApp.open("A", app.secret);
    await back.until(() => back.got.some((m) => m.t === "paused"));
    back.answer = (c) => ({ ok: true, result: c.args });
    back.send({ t: "continue" });
    await back.until(() => back.got.some((m) => m.t === "resumed"));
    for (let i = 10; i < 13; i++) expect((await call(t.access_token, "set_tempo", { bpm: i })).isError).toBe(false);
  });

  it("ends a paused Claude's access when the person disconnects", async () => {
    const { app, t, ask } = await paired({ hourly: 1 });
    await ask();
    expect((await ask("set_tempo", 2)).isError).toBe(true);
    app.send({ t: "revoke" });
    await app.until(() => app.got.some((m) => m.t === "linked" && m.linked === false));
    expect((await mcp(t.access_token, "tools/list")).status).toBe(401);
    expect(await run(await appObject(app), (_, state) => state.storage.get("paused"))).toBeUndefined();
  });

  it("counts what never reaches HXpad too: a tool that is not there, arguments refused, no HXpad connected", async () => {
    const { app, t } = await paired();
    const same = async (tool: string, args: Record<string, unknown>) => {
      for (let i = 0; i < 10; i++) expect((await call(t.access_token, tool, args)).text).not.toContain("times in a row");
      const eleventh = await call(t.access_token, tool, args);
      expect(eleventh.text, tool).toContain("10 times in a row");
    };
    await same("get_tempo", {});
    await same("set_block_bypass", { nothing: true });
    app.answer = () => ({ ok: false, status: 409, error: "No HX Stomp connected." });
    await same("list_presets", {});
    app.ws.close(1000);
    await same("get_preset", {});
  });

});

describe("what the brake forgets and what it keeps", () => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any) => T) => Promise<T>;
  async function paired(limits: Record<string, number>) {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    app.answer = () => ({ ok: true, result: {} });
    await limit(app, limits);
    return { app, t };
  }
  const resumed = async (app: FakeApp) => {
    app.got.length = 0;
    app.send({ t: "continue" });
    await app.until(() => app.got.some((m) => m.t === "resumed"));
  };

  it("a Continue clears the hour for good, the object put to sleep after it or not", async () => {
    const { app, t } = await paired({ hourly: 2 });
    for (const bpm of [1, 2]) expect((await call(t.access_token, "set_tempo", { bpm })).isError).toBe(false);
    expect((await call(t.access_token, "set_tempo", { bpm: 3 })).text).toContain("Paused");
    await resumed(app);
    await evictDurableObject((await appObject(app)) as any);
    await limit(app, { hourly: 2 });
    expect((await call(t.access_token, "set_tempo", { bpm: 4 })).text).not.toContain("Paused");
  });

  it("a repeated call goes again after a Continue, and after a new pairing", async () => {
    const { app, t } = await paired({ repeats: 2 });
    const same = (access: string) => call(access, "set_tempo", { bpm: 1 });
    await same(t.access_token);
    await same(t.access_token);
    expect((await same(t.access_token)).isError).toBe(true);
    await resumed(app);
    expect((await same(t.access_token)).isError).toBe(false);
    await same(t.access_token);
    expect((await same(t.access_token)).isError).toBe(true);
    const again = await pair(app);
    expect((await same(again.access_token)).isError).toBe(false);
  });

  it("a reconnection keeps the count, whether the first socket was still open or not", async () => {
    for (const closed of [false, true]) {
      const { app, t } = await paired({ repeats: 2 });
      const same = () => call(t.access_token, "set_tempo", { bpm: 1 });
      await same();
      await same();
      if (closed) {
        app.ws.close(1000);
        await vi.waitFor(async () => expect(await run(await appObject(app), (o) => o.socket())).toBeUndefined());
      }
      const back = await FakeApp.open("A", app.secret);
      back.answer = () => ({ ok: true, result: {} });
      expect((await same()).text, `closed ${closed}`).toContain("2 times in a row");
      await evictDurableObject((await appObject(back)) as any);
      await limit(back, { repeats: 2 });
      expect((await same()).text, `closed ${closed}, then asleep`).toContain("2 times in a row");
    }
  });
});

describe("a call that failed in the relay is not called undone when it may have been done", () => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any, state: DurableObjectState) => T) => Promise<T>;
  /** The object fails with [why] after the app has done the call. */
  async function failsAfter(why: string) {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    app.answer = () => ({ ok: true, result: {} });
    await run(await appObject(app), (o) => {
      o.ran = () => {
        throw new Error(why);
      };
    });
    const got = await call(t.access_token, "set_tempo", { bpm: 1 });
    expect(app.calls).toHaveLength(1);
    return got;
  }

  it("says it may have been done when the object is reset under it", async () => {
    expect(await failsAfter("Durable Object reset because its code was updated.")).toEqual({ isError: true, text: CUT_OFF });
  });

  it("says the same when the quota is what it ran into", async () => {
    const got = await failsAfter(SPENT);
    expect(got.text).toContain("may have been done");
    expect(got.text).toContain("00:00 UTC");
    expect(got.text).not.toContain("so this was not done");
  });

  it("says nothing was done when it failed before anything was sent", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    await broken(await appObject(app), "something else broke");
    const got = await call(t.access_token, "set_tempo", { bpm: 1 });
    expect(got.isError).toBe(true);
    expect(got.text).toContain("it was not done");
    expect(app.calls).toHaveLength(0);
  });
});

describe("a batch of requests", () => {
  it("is refused whole, so that none goes past the brake", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    const one = { jsonrpc: "2.0", id: 1, method: "tools/call", params: { name: "set_tempo", arguments: { bpm: 1 } } };
    const r = await SELF.fetch(`${URL_}/mcp`, {
      method: "POST",
      headers: { "Content-Type": "application/json", Accept: "application/json, text/event-stream", "MCP-Protocol-Version": "2025-03-26", Authorization: `Bearer ${t.access_token}` },
      body: JSON.stringify([one, { ...one, id: 2 }]),
    });
    expect(r.status).toBe(400);
    await rest();
    expect(app.calls).toHaveLength(0);
  });
});

describe("what a stranger's socket can spend", () => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any, state: DurableObjectState) => T) => Promise<T>;
  const kept = async (app: FakeApp) => Object.fromEntries(await run(await appObject(app), (_, state) => state.storage.list()));
  const hello = (app: FakeApp, version: string, tools: unknown[] = []) => app.send({ t: "hello", version, tools });

  it("takes no hello much larger than the app's", async () => {
    const app = await FakeApp.open("A");
    hello(app, "big", [{ name: "x", description: "x".repeat(70_000) }]);
    await app.until(() => app.closed === 1009);
    expect(JSON.stringify(await kept(app)).length).toBeLessThan(5000);
  });

  it("writes a few changed hellos an hour and no more", async () => {
    const app = await FakeApp.open("A");
    app.got.length = 0;
    for (let i = 0; i < 20; i++) hello(app, `v${i}`);
    // each is answered once it is dealt with: the last answer, not the first, says that all were
    await app.until(() => app.got.filter((m) => m.t === "linked").length === 20);
    // the one of [FakeApp.open] and five more
    expect(JSON.parse((await kept(app)).app as string).version).toBe("v4");
  });

  it("writes nothing for a Continue or an end of access where nothing was paired", async () => {
    const app = await FakeApp.open("A");
    const before = await kept(app);
    app.send({ t: "continue" });
    app.send({ t: "revoke" });
    await app.until(() => app.got.some((m) => m.t === "resumed"));
    await app.until(() => app.got.some((m) => m.t === "linked" && m.linked === false));
    expect(await kept(app)).toEqual(before);
  });

  it("gives a few codes an hour to one not paired, and to one address", async () => {
    const from = address();
    const asked = async (app: FakeApp, n: number) => {
      let given = 0;
      for (let i = 0; i < n; i++) {
        app.send({ t: "code" });
        if ((await app.next("code")).code) given++;
      }
      return given;
    };
    expect(await asked(await FakeApp.open("A", random(), from), 12)).toBe(10);
    expect(await asked(await FakeApp.open("B", random(), from), 10)).toBe(10);
    expect(await asked(await FakeApp.open("C", random(), from), 10)).toBe(10);
    expect(await asked(await FakeApp.open("D", random(), from), 2)).toBe(0);
  });

  it("forgets everything of one still not paired after a day", async () => {
    const app = await FakeApp.open("A");
    expect(await runDurableObjectAlarm((await appObject(app)) as any)).toBe(true);
    expect(await kept(app)).toEqual({});
    await app.until(() => app.closed === 1012);
  });

  it("never forgets one that was paired, its access ended or not", async () => {
    const app = await FakeApp.open("A");
    await pair(app);
    await runDurableObjectAlarm((await appObject(app)) as any);
    expect((await kept(app)).linked).toBe(true);
    app.send({ t: "revoke" });
    await app.until(() => app.got.some((m) => m.t === "linked" && m.linked === false));
    await run(await appObject(app), (_, state) => state.storage.setAlarm(Date.now() + 1000));
    await runDurableObjectAlarm((await appObject(app)) as any);
    expect((await kept(app)).epoch).toBe(2);
    expect(app.closed).toBe(0);
  });
});

describe("opening the sign-in page", () => {
  const rows = () =>
    (runInDurableObject as unknown as (stub: unknown, work: (o: any, state: DurableObjectState) => number) => Promise<number>)(
      gateObject(),
      (_, state) => state.storage.sql.exec<{ n: number }>("SELECT (SELECT COUNT(*) FROM kv) + (SELECT COUNT(*) FROM tries) + (SELECT COUNT(*) FROM codes) AS n").one().n,
    );

  it("writes nothing, however often it is opened", async () => {
    const first = await opened();
    const before = await rows();
    const q = new URLSearchParams({ response_type: "code", client_id: first.client_id, redirect_uri: CALLBACK, state: "s", code_challenge: "x".repeat(43), code_challenge_method: "S256", resource: `${URL_}/mcp` });
    for (let i = 0; i < 100; i++) expect((await SELF.fetch(`${URL_}/authorize?${q}`)).status).toBe(200);
    expect(await rows()).toBe(before);
  }, 30_000);

  it("takes no form whose signed part was changed, or whose cookie is another page's", async () => {
    const app = await FakeApp.open("A");
    const [one, other] = [await opened(), await opened()];
    const code = await app.code();
    const changed = { ...one, html: one.html.replace(/name="handle" value="([^.]*)\./, (_, body) => `name="handle" value="${body}A.`) };
    expect(changed.html).not.toBe(one.html);
    expect((await submit(changed, code)).status).toBe(400);
    expect((await submit({ ...one, cookie: other.cookie }, code)).status).toBe(400);
    expect((await submit(one, code)).status).toBe(302);
  });

  it("takes the form of a long request, which travels inside it", async () => {
    const app = await FakeApp.open("A");
    const first = await opened();
    const q = new URLSearchParams({ response_type: "code", client_id: first.client_id, redirect_uri: CALLBACK, state: "s".repeat(4000), code_challenge: "x".repeat(43), code_challenge_method: "S256", resource: `${URL_}/mcp` });
    const r = await SELF.fetch(`${URL_}/authorize?${q}`);
    const long = { ...first, html: await r.text(), cookie: r.headers.get("Set-Cookie")!.split(";")[0]! };
    expect((await submit(long, await app.code())).status).toBe(302);
  });

  it("sends a Cancel back to Claude with its state, and nothing else", async () => {
    const flow = await opened();
    const handle = /name="handle" value="([^"]*)"/.exec(flow.html)![1]!;
    const r = await SELF.fetch(`${URL_}/authorize`, {
      method: "POST",
      redirect: "manual",
      headers: { "Content-Type": "application/x-www-form-urlencoded", Cookie: flow.cookie, Origin: URL_ },
      body: new URLSearchParams({ handle, decision: "deny" }),
    });
    expect(r.status).toBe(302);
    const to = new URL(r.headers.get("Location")!);
    expect(to.origin + to.pathname).toBe(CALLBACK);
    expect([to.searchParams.get("error"), to.searchParams.get("state"), to.searchParams.get("code")]).toEqual(["access_denied", "s1", null]);
  });
});

describe("what HXpad itself refused", () => {
  it("is said in its words, and not taken for the relay's quota", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    const said = "TONE3000 says you have exceeded the daily limit of downloads.";
    app.answer = () => ({ ok: false, status: 409, error: said });
    expect(await call(t.access_token, "set_tempo", { bpm: 1 })).toEqual({ isError: true, text: said });
    expect(app.got.some((m) => m.t === "quota")).toBe(false);
  });
});
