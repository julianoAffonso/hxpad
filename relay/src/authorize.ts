// The one page of the relay: the person types the code HXpad shows, then confirms on HXpad's screen. Only Claude is sent
// back to: its callback address exactly, registered by itself or named by its own metadata document.

import { AuthorizationError, type AuthRequest, type OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { appOf, gate, sha256, type Env } from "./env.js";

export const CALLBACK = "https://claude.ai/api/mcp/auth_callback";

/** A client known by a metadata document is taken only when the document is on claude.ai; others registered here. */
export const claudeClient = (clientId: string) => !/^https?:/i.test(clientId) || clientId.startsWith("https://claude.ai/");

const escape = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

function page(body: string, status = 200, headers = new Headers()): Response {
  headers.set("Content-Type", "text/html; charset=utf-8");
  headers.set("Cache-Control", "no-store");
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "same-origin");
  if (!headers.has("Content-Security-Policy")) headers.set("Content-Security-Policy", "frame-ancestors 'none'");
  return new Response(
    `<!doctype html><html lang="en"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<title>Connect Claude to HXpad</title><style>body{font:16px/1.5 system-ui;max-width:28rem;margin:2rem auto;padding:0 1rem}` +
      `input,button{font:inherit;padding:.5rem}input[name=code]{width:14rem;text-transform:uppercase}b.n{font-size:2rem;letter-spacing:.2rem}</style>` +
      body,
    { status, headers },
  );
}

const say = (text: string, status = 200, headers?: Headers) => page(`<h1>Connect Claude to HXpad</h1><p>${escape(text)}</p>`, status, headers);

function form(handle: string, redirectHost: string, headers: Headers, problem = "", status = 200): Response {
  const number = String(crypto.getRandomValues(new Uint32Array(1))[0]! % 10_000).padStart(4, "0");
  return page(
    `<h1>Connect Claude to HXpad</h1>${problem ? `<p role="alert"><strong>${escape(problem)}</strong></p>` : ""}` +
      `<p>Claude (${escape(redirectHost)}) will be able to read and change the presets and settings of the HX Stomp through your HXpad. ` +
      `This relay passes the requests and keeps none of them; whoever runs it could read them on the way.</p>` +
      `<p>On the tablet or phone, open HXpad, turn on Claude and ask for a code.</p>` +
      `<form method="post"><input type="hidden" name="handle" value="${escape(handle)}"><input type="hidden" name="number" value="${number}">` +
      `<p><label>Code from HXpad<br><input name="code" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="20" autofocus></label></p>` +
      `<p>Then HXpad asks you to allow it, showing this number:<br><b class="n">${number}</b><br>Allow only if it is the same.</p>` +
      `<p><button name="decision" value="approve">Continue</button> <button name="decision" value="deny">Cancel</button></p></form>`,
    status, headers,
  );
}

function ours(request: AuthRequest) {
  return request.redirectUri === CALLBACK && claudeClient(request.clientId);
}

function back(to: string, headers: Headers) {
  headers.set("Location", to);
  return new Response(null, { status: 302, headers });
}

export async function authorize(req: Request, env: Env, oauth: OAuthHelpers): Promise<Response> {
  try {
    if (req.method === "GET") {
      const request = await oauth.parseAuthRequest(req);
      if (!ours(request)) return say("Only Claude can be connected to this relay.", 400);
      const details = await oauth.describeConsent(request);
      const consent = await oauth.beginConsent(request);
      return form(consent.handle, details.redirectHost, consent.headers);
    }
    if (req.method !== "POST") return new Response(null, { status: 405 });
    const origin = req.headers.get("Origin");
    if (origin && origin !== new URL(env.RELAY_URL).origin) return say("This page only takes its own form.", 403);
    if (Number(req.headers.get("Content-Length") ?? 0) > 4096) return say("Too large.", 413);
    const sent = await req.formData();
    const handle = String(sent.get("handle") ?? "");
    if (sent.get("decision") !== "approve") {
      const denied = await oauth.denyConsent(req, handle);
      return back(denied.redirectTo, denied.headers);
    }
    // the handle first: it ties this form to the browser that opened the page, before anything of the code is looked at
    const approved = await oauth.approveConsent(req, handle);
    const request = approved.request;
    if (!ours(request)) return say("Only Claude can be connected to this relay.", 400);
    const code = String(sent.get("code") ?? "").toUpperCase().replace(/[\s-]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
    const address = req.headers.get("CF-Connecting-IP") ?? "local";
    const found = code.length === 10 ? await gate(env).takeCode(await sha256(code), address) : "wrong";
    if (found === "too_many") return say("Too many wrong codes. Wait ten minutes and start again.", 429, approved.headers);
    const again = async (problem: string) => {
      const consent = await oauth.beginConsent(request);
      for (const cookie of approved.headers.getSetCookie()) consent.headers.append("Set-Cookie", cookie);
      return form(consent.handle, new URL(request.redirectUri).host, consent.headers, problem, 400);
    };
    if (found === "wrong") return again("That code is not right, has expired or was used. Ask HXpad for a new one.");
    const number = String(sent.get("number") ?? "").replace(/\D/g, "").slice(0, 4);
    const confirmed = await appOf(env, found.app).confirmPairing(number);
    if (confirmed === "offline") return again("HXpad is not connected. Open it, turn on Claude and ask for a new code.");
    if (confirmed === "no") return again("It was not allowed on HXpad. To try again, ask it for a new code.");
    const { redirectTo } = await oauth.completeAuthorization({
      request,
      userId: found.app,
      metadata: {},
      scope: request.scope,
      props: { app: found.app, epoch: confirmed.epoch },
      // the count in the app's object ends the earlier ones at once
      revokeExistingGrants: false,
    });
    return back(redirectTo, approved.headers);
  } catch (e) {
    if (e instanceof AuthorizationError) return e.redirectTo ? Response.redirect(e.redirectTo, 302) : say(e.description, 400);
    if ((e as Error).name === "CimdFetchError") return say("This app could not be verified.", 400);
    throw e;
  }
}
