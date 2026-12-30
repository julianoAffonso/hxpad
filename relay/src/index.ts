// HXpad's relay: Claude on one side (a remote MCP server with OAuth), the person's HXpad on the other (a WebSocket the app
// opens). No logging anywhere in it, on purpose. When the free plan's limits are reached, or anything here fails, the
// answer is an error: nothing is let through unchecked.

import { OAuthError, OAuthProvider, type OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { authorize, CALLBACK, claudeClient } from "./authorize.js";
import { quotaSpent, refusal, spentText, untilRenewed } from "./quota.js";
import { RETRY_SECONDS } from "./brake.js";
import { CUT_OFF } from "../../mcp/src/client.js";
import { addressOf, appOf, gate, sha256, type Env, type Props } from "./env.js";
import { kvOf } from "./gate.js";

export { AppRelay } from "./app-relay.js";
export { Gate } from "./gate.js";

const BODY_MAX = 32 * 1024;
const plain = (status: number, text: string, headers: Record<string, string> = {}) =>
  new Response(text, { status, headers: { "Content-Type": "text/plain; charset=utf-8", "Cache-Control": "no-store", ...headers } });

function provider(env: Env) {
  const relay = env.RELAY_URL;
  const resource = `${relay}/mcp`;
  return new OAuthProvider<Env>({
    apiRoute: "/mcp",
    apiHandler: {
      async fetch(request: Request, env: Env, ctx: ExecutionContext) {
        // the app is the token's, never anything the request says
        const { app, epoch } = (ctx as ExecutionContext & { props: Props }).props;
        const stub = appOf(env, app);
        const headers = new Headers(request.headers);
        headers.delete("Authorization"); // the app's object has no use for the token
        headers.set("x-epoch", String(epoch)); // over anything the client sent by that name
        const call = request.method === "POST" ? request.clone() : null;
        let answer: Response;
        try {
          answer = await stub.fetch(new Request(request, { headers }));
        } catch (e) {
          // the object answers itself for what it never sent; one reset or lost under a call may have sent it
          const asked = (await call?.json().catch(() => null)) as { method?: string; id?: unknown } | null;
          if (asked?.method !== "tools/call") throw e;
          return refusal(asked.id, quotaSpent(e) ? spentText(undefined, true) : CUT_OFF);
        }
        const brake = answer.headers.get("x-brake");
        const token = request.headers.get("Authorization");
        if (!brake || !token || !call) return answer;
        if (stopped.size >= 1000) stopped.clear();
        // a pause stops every call of the token; a repeated call only itself, for another one ends the repetition
        const key = brake === "all" ? await sha256(token) : await callKey(token, await call.json().catch(() => null));
        if (key) stopped.set(key, Date.now() + RETRY_SECONDS * 1000);
        return tooMany();
      },
    },
    defaultHandler: {
      async fetch(request: Request, env: Env) {
        return new URL(request.url).pathname === "/authorize" ? authorize(request, env, (env as Env & { OAUTH_PROVIDER: OAuthHelpers }).OAUTH_PROVIDER) : plain(404, "Not found.");
      },
    },
    authorizeEndpoint: `${relay}/authorize`,
    tokenEndpoint: `${relay}/token`,
    clientRegistrationEndpoint: `${relay}/register`,
    resourceMetadata: { resource, authorization_servers: [relay], resource_name: "HXpad" },
    scopesSupported: ["offline_access"],
    clientIdMetadataDocumentEnabled: true,
    accessTokenTTL: 8 * 3600,
    refreshTokenTTL: 90 * 24 * 3600,
    refreshTokenIdleTTL: 90 * 24 * 3600,
    clientRegistrationCallback: ({ clientMetadata }) => {
      const uris = clientMetadata.redirect_uris;
      if (!Array.isArray(uris) || uris.length !== 1 || uris[0] !== CALLBACK) {
        return { code: "invalid_redirect_uri", description: "Only Claude can be connected to this relay." };
      }
    },
    tokenExchangeCallback: async ({ props }) => {
      const { app, epoch } = props as Props;
      if ((await appOf(env, app).currentEpoch()) !== epoch) throw new OAuthError("invalid_grant", { description: "Revoked in HXpad." });
    },
    // the library would write warnings to the log
    onError: () => {},
  });
}

async function handle(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
  const url = new URL(request.url);
  const address = addressOf(request);

  if (url.pathname === "/app/socket") {
    if (request.headers.get("Upgrade")?.toLowerCase() !== "websocket") return plain(426, "A WebSocket is expected.");
    // a browser always sends Origin, the app never does
    if (request.headers.has("Origin")) return plain(403, "A web page may not use this.");
    const secret = /^Bearer ([A-Za-z0-9_-]{43,128})$/.exec(request.headers.get("Authorization") ?? "")?.[1];
    if (!secret) return plain(401, "Not allowed in.");
    if (!(await gate(env).allow(`socket:${address}`, 120, 3600))) return plain(429, "Too many connections: wait.", { "Retry-After": "600" });
    // the app's object is named by the digest of its secret, so one secret reaches one object and no other
    const app = await sha256(secret);
    const headers = new Headers(request.headers);
    headers.delete("Authorization");
    headers.set("x-app", app);
    return appOf(env, app).fetch(new Request(request, { headers }));
  }

  const origin = request.headers.get("Origin");
  if (url.pathname === "/mcp" && origin && origin !== "https://claude.ai" && origin !== env.RELAY_URL) return plain(403, "Wrong origin.");

  if (url.pathname === "/register" && request.method === "POST") {
    if (!(await gate(env).allow(`register:${address}`, 10, 3600)) || !(await gate(env).allow("register:all", 1000, 86400))) {
      return plain(429, "Too many registrations: try later.", { "Retry-After": "3600" });
    }
  }
  let body = request;
  let form: URLSearchParams | undefined;
  if (request.method === "POST") {
    const bytes = await readUpTo(request, BODY_MAX);
    if (!bytes) return plain(413, "Too large.");
    body = new Request(request, { body: bytes });
    if (url.pathname === "/token") form = new URLSearchParams(new TextDecoder().decode(bytes));
  }
  // before the library fetches a metadata document: only Claude's own
  // a client may name itself in a Basic header as well (RFC 6749, section 2.3.1), and the library takes it from there
  for (const named of [url.searchParams.get("client_id"), form?.get("client_id"), basicClient(request)]) {
    if (named && !claudeClient(named)) return plain(400, "Only Claude can be connected to this relay.");
  }
  if (url.pathname === "/mcp" && request.method === "POST") {
    const again = await insisting(request.headers.get("Authorization"), body);
    if (again) return again;
  }
  return provider(env).fetch(body, { ...env, OAUTH_KV: kvOf(gate(env)) } as Env, ctx);
}

/**
 * What an assistant that goes on asking past the brake is answered from here, at no cost in Durable Object requests: by the
 * digest of its token, or of its token and the call. In this isolate's memory and for [RETRY_SECONDS]: best effort, and a
 * "Continue" on HXpad takes that long at most to reach here.
 */
const stopped = new Map<string, number>();
const tooMany = () => plain(429, "Too many requests in a row: stop, and ask the person to look at HXpad.", { "Retry-After": String(RETRY_SECONDS) });

async function callKey(token: string, asked: any): Promise<string | null> {
  return asked?.method === "tools/call" ? sha256(`${token} ${JSON.stringify([asked.params?.name, asked.params?.arguments])}`) : null;
}

async function insisting(token: string | null, body: Request): Promise<Response | null> {
  if (!token || !stopped.size) return null;
  const asked = (await body.clone().json().catch(() => null)) as { method?: string } | null;
  if (asked?.method !== "tools/call") return null;
  for (const key of [await sha256(token), await callKey(token, asked)]) {
    if (key && (stopped.get(key) ?? 0) > Date.now()) return tooMany();
  }
  return null;
}

/** The client a Basic header names: undefined with no such header; one that cannot be read is named as nothing of Claude's. */
function basicClient(request: Request): string | undefined {
  const basic = /^\s*basic\s+(.*)$/i.exec(request.headers.get("Authorization") ?? "")?.[1];
  if (basic === undefined) return undefined;
  try {
    const pair = atob(basic.trim());
    const colon = pair.indexOf(":");
    // one not encoded as the RFC has it may be a URL cut at its own colon: what stands before it is then "https"
    const id = decodeURIComponent((colon < 0 ? pair : pair.slice(0, colon)).replace(/\+/g, " "));
    return /^https?$/i.test(id) ? "http://unreadable" : id;
  } catch {
    return "http://unreadable";
  }
}

/** The body, or null once it is over [most]: what says its own length is not taken at its word. */
async function readUpTo(request: Request, most: number): Promise<Uint8Array | null> {
  const chunks: Uint8Array[] = [];
  let size = 0;
  const reader = request.body?.getReader();
  while (reader) {
    const { done, value } = await reader.read();
    if (done) break;
    size += value.length;
    if (size > most) {
      await reader.cancel();
      return null;
    }
    chunks.push(value);
  }
  const all = new Uint8Array(size);
  let at = 0;
  for (const c of chunks) {
    all.set(c, at);
    at += c.length;
  }
  return all;
}

/**
 * The day's quota of the Durable Objects is spent: a call of Claude's is answered as a tool that says so, and everything else,
 * the app's connection among it, as a 503 the app knows by its header.
 */
async function spent(mcp: Request | null): Promise<Response> {
  const text = spentText();
  const length = Number(mcp?.headers.get("Content-Length") ?? BODY_MAX + 1);
  const asked = mcp && length <= BODY_MAX ? ((await mcp.json().catch(() => null)) as { method?: string; id?: unknown } | null) : null;
  if (asked?.method === "tools/call") return refusal(asked.id, text);
  return plain(503, text, { "x-hxpad-quota": "spent", "Retry-After": String(untilRenewed()) });
}

export default {
  async fetch(request: Request, env: Env, ctx: ExecutionContext): Promise<Response> {
    // read by [spent] when the call fails
    const copy = new URL(request.url).pathname === "/mcp" && request.method === "POST" ? request.clone() : null;
    try {
      // one address and no other, whatever else might be pointed at this Worker
      if (new URL(request.url).host !== new URL(env.RELAY_URL).host) return plain(421, "Not this address.");
      return await handle(request, env, ctx);
    } catch (e) {
      if (quotaSpent(e)) return spent(copy);
      return plain(503, "The relay failed. Nothing was done.", { "Retry-After": "60" });
    }
  },
} satisfies ExportedHandler<Env>;
