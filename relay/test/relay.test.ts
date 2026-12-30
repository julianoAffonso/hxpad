// The relay in workerd, with the app played by a WebSocket here and Claude by plain requests.
import { SELF, env, evictDurableObject, runInDurableObject } from "cloudflare:test";
import { vi, describe, expect, it } from "vitest";
import { BUDGET, capFor } from "../src/budget.js";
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

  static async open(name: string, secret = random()) {
    const r = await SELF.fetch(`${URL_}/app/socket`, { headers: { Upgrade: "websocket", Authorization: `Bearer ${secret}`, "CF-Connecting-IP": address() } });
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
    await runInDurableObject(gateObject(), (_, state) => void state.storage.sql.exec("UPDATE kv SET exp = 1 WHERE k LIKE 'page:%'"));
    const r = await submit(late, await app.code());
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

describe("the day's share of one app", () => {
  const most = async (app: FakeApp, dailyCalls: number): Promise<void> => {
    const run = runInDurableObject as unknown as (stub: unknown, work: (object: any) => void) => Promise<void>;
    await run(await appObject(app), (o) => void (o.limits.dailyCalls = dailyCalls));
  };

  it("refuses past it, tells the app once, and then answers from the Worker alone", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    await most(app, 3);
    for (let i = 0; i < 3; i++) expect((await call(t.access_token, "set_tempo")).isError).toBe(false);
    for (let i = 0; i < 2; i++) {
      const refused = await call(t.access_token, "set_tempo");
      expect(refused).toMatchObject({ isError: true });
      expect(refused.text).toContain("Today's limit of 3 calls");
      expect(refused.text).toContain("HXpad on a computer has no such limit");
      expect(refused.text).toContain("Claude plan still has its own limits");
      // were the app's object still asked, it would let this through
      await most(app, 2000);
    }
    expect(app.calls).toHaveLength(3);
    const usage = app.got.filter((m) => m.t === "usage");
    // from 80 % on: the third of three
    expect(usage.at(-1)).toMatchObject({ used: 3, most: 3 });
    expect(usage.at(-1).seconds).toBeGreaterThan(0);
    expect(await names(t.access_token)).toContain("set_tempo");
  });

  it("keeps the count through hibernation without a write for each call, and writes it when the app leaves", async () => {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    for (let i = 0; i < 3; i++) await call(t.access_token, "set_tempo");
    const object = (await appObject(app)) as any;
    const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any, state: DurableObjectState) => Promise<T>) => Promise<T>;
    const stored = () => run(object, async (_, state) => (await state.storage.get<{ n: number }>("calls"))?.n);
    expect(await stored()).toBeUndefined();
    await evictDurableObject(object);
    await call(t.access_token, "set_tempo");
    expect(await run(object, async (o) => o.counted.n)).toBe(4);
    app.ws.close(1000);
    await vi.waitFor(async () => expect(await stored()).toBe(4));
    const back = await FakeApp.open("A", app.secret);
    await most(back, 4);
    expect((await call(t.access_token, "set_tempo")).isError).toBe(true);
    await vi.waitFor(() => expect(back.got.some((m) => m.t === "usage")).toBe(true));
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

describe("the day after", () => {
  it("has its calls again, and the message gives the hour on the device", async () => {
    const app = await FakeApp.open("A");
    app.send({ t: "hello", version: "test", utcOffset: -180, tools: [{ name: "set_tempo", title: "t", description: "d", inputSchema: { type: "object", properties: {} }, annotations: {} }] });
    const t = await pair(app);
    await limit(app, { dailyCalls: 1 });
    expect((await call(t.access_token, "set_tempo")).isError).toBe(false);
    expect((await call(t.access_token, "set_tempo")).text).toContain("renews at 21:00 on the device");
    const run = runInDurableObject as unknown as (stub: unknown, work: (object: any) => void) => Promise<void>;
    await run(await appObject(app), (o) => void (o.now = () => Date.now() + 86_400_000));
    // a token the Worker has not refused: it keeps its refusal for ten minutes, and never past midnight
    const next = await token({ grant_type: "refresh_token", refresh_token: t.refresh_token, client_id: t.client_id });
    const { access_token } = (await next.json()) as { access_token: string };
    expect((await call(access_token, "set_tempo")).isError).toBe(false);
  });
});

describe("everybody's budget of the day", () => {
  const run = runInDurableObject as unknown as <T>(stub: unknown, work: (object: any) => T) => Promise<T>;
  /** An app on a day of its own, [ahead] of today, so that no test spends another's budget. */
  async function on(ahead: number, limits: Record<string, number>) {
    const app = await FakeApp.open("A");
    const t = await pair(app);
    await limit(app, limits);
    await run(await appObject(app), (o) => void (o.now = () => Date.now() + ahead * 86_400_000));
    return { app, t, day: Math.floor((Date.now() + ahead * 86_400_000) / 86_400_000) };
  }
  const spent = async (day: number) => run(gateObject(), (g) => g.spend(day, 0) as number);

  it("lowers a device's share as it runs out, and never below a floor", () => {
    expect([capFor(2000, 28_000, 0), capFor(2000, 28_000, 14_000), capFor(2000, 28_000, 21_000), capFor(2000, 28_000, 27_999)]).toEqual([2000, 2000, 1000, 100]);
    expect(capFor(50, 28_000, 27_999)).toBe(50);
    expect(BUDGET).toBe(28_708);
  });

  it("is told of in batches, not call by call, and when the app leaves", async () => {
    const { app, t, day } = await on(10, { batch: 3 });
    for (let i = 0; i < 4; i++) await call(t.access_token, "set_tempo");
    expect(await spent(day)).toBe(3);
    app.ws.close(1000);
    await vi.waitFor(async () => expect(await spent(day)).toBe(4));
  });

  it("refuses everybody once it is spent, with a message of its own", async () => {
    const first = await on(11, { budget: 4, batch: 1 });
    for (let i = 0; i < 4; i++) expect((await call(first.t.access_token, "set_tempo")).isError).toBe(false);
    const late = await on(11, { budget: 4, batch: 1 });
    const refused = await call(late.t.access_token, "set_tempo");
    expect(refused.text).toContain("limit for everybody together");
    expect(refused.text).toContain("HXpad on a computer has no such limit");
    expect(late.app.calls).toHaveLength(0);
    await vi.waitFor(() => expect(late.app.got.filter((m) => m.t === "usage").at(-1)).toMatchObject({ all: true }));
    // the next day has it whole again
    const next = await on(12, { budget: 4, batch: 1 });
    expect((await call(next.t.access_token, "set_tempo")).isError).toBe(false);
  });

  it("gives who comes late a smaller share, and says it was lowered", async () => {
    const { app, t, day } = await on(13, { budget: 1000, batch: 1, dailyCalls: 200 });
    await run(gateObject(), (g) => g.spend(day, 990));
    // 10 left of 1000: the floor, 100
    await run(await appObject(app), (o) => void (o.counted = { day, n: 100, spent: -1, owed: 0 }));
    expect((await call(t.access_token, "set_tempo")).text).toContain("limit of 100 calls for Claude on this Android device was reached, so this was not done. It is lower than usual");
  });
});
