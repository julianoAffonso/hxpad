// The one page of the relay: the person types the code HXpad shows, then confirms on HXpad's screen. Only Claude is sent
// back to: its callback address exactly, registered by itself or named by its own metadata document.
//
// What the page cannot know is who opened it: somebody can start connecting in their own Claude and send the address to
// another person. So it says so, before anything is typed; it lives a few minutes; and it takes one try.

import { AuthorizationError, type AuthRequest, type OAuthHelpers } from "@cloudflare/workers-oauth-provider";
import { addressOf, appOf, gate, sha256, type Env } from "./env.js";

export const CALLBACK = "https://claude.ai/api/mcp/auth_callback";
/** how long the page can be sent */
export const PAGE_SECONDS = 3 * 60;

/** A client known by a metadata document is taken only when the document is on claude.ai; others registered here. */
export const claudeClient = (clientId: string) => !/^https?:/i.test(clientId) || clientId.startsWith("https://claude.ai/");

const escape = (s: string) => s.replace(/[&<>"']/g, (c) => `&#${c.charCodeAt(0)};`);

const EN = {
  lang: "en",
  title: "Connect Claude to HXpad",
  onlyClaude: "Only Claude can be connected to this relay.",
  warning: "Whoever opened this page gets control of your HX Stomp.",
  only: "Go on only if you started this yourself, just now, in your own Claude. If somebody sent you this page or a link to it, cancel.",
  what: (host: string) => `Claude (${host}) will be able to read and change the presets and settings of the HX Stomp through your HXpad. This relay passes the requests on and keeps none of them; whoever runs it could read them on the way.`,
  open: "On the tablet or phone, open HXpad, turn on Claude and ask for a code.",
  code: "Code from HXpad",
  number: "Then HXpad asks you to allow it, showing this number:",
  same: "Allow only if it is the same.",
  once: "This page takes one try, for three minutes.",
  go: "Continue",
  cancel: "Cancel",
  again: "Go back to Claude and start connecting again.",
  ownForm: "This page only takes its own form.",
  large: "Too large.",
  late: "This page was open for too long.",
  tooMany: "Too many wrong codes. Wait ten minutes.",
  wrong: "That code is not right, has expired or was used.",
  offline: "HXpad is not connected. Open it and turn on Claude.",
  no: "It was not allowed on HXpad.",
  unverified: "This app could not be verified.",
  failed: "This sign-in is no longer good.",
};
const PT: typeof EN = {
  lang: "pt-BR",
  title: "Conectar o Claude ao HXpad",
  onlyClaude: "Só o Claude pode ser conectado a esta ponte.",
  warning: "Quem abriu esta página passa a controlar o seu HX Stomp.",
  only: "Só continue se foi você quem começou isto, agora há pouco, no seu próprio Claude. Se alguém lhe mandou esta página ou um link para ela, cancele.",
  what: (host: string) => `O Claude (${host}) poderá ler e mudar os presets e os ajustes do HX Stomp pelo seu HXpad. Esta ponte só repassa os pedidos e não guarda nenhum; quem a opera poderia lê-los no caminho.`,
  open: "No tablet ou celular, abra o HXpad, ligue o Claude e peça um código.",
  code: "Código do HXpad",
  number: "Depois o HXpad pergunta se você permite, mostrando este número:",
  same: "Permita só se for o mesmo.",
  once: "Esta página aceita uma tentativa, por três minutos.",
  go: "Continuar",
  cancel: "Cancelar",
  again: "Volte ao Claude e comece a conectar de novo.",
  ownForm: "Esta página só aceita o próprio formulário.",
  large: "Grande demais.",
  late: "Esta página ficou aberta por tempo demais.",
  tooMany: "Códigos errados demais. Espere dez minutos.",
  wrong: "Esse código não está certo, venceu ou já foi usado.",
  offline: "O HXpad não está conectado. Abra-o e ligue o Claude.",
  no: "Não foi permitido no HXpad.",
  unverified: "Não foi possível verificar este aplicativo.",
  failed: "Este pedido de entrada não vale mais.",
};

/** Portuguese for who prefers it to English, English for everybody else. */
export function words(accept: string | null) {
  let best = { q: 0, words: EN };
  for (const part of (accept ?? "").split(",")) {
    const [tag = "", ...rest] = part.trim().toLowerCase().split(";");
    const q = Number(/q=([0-9.]+)/.exec(rest.join(";"))?.[1] ?? 1);
    const found = /^pt\b/.test(tag) ? PT : /^en\b/.test(tag) ? EN : undefined;
    if (found && q > best.q) best = { q, words: found };
  }
  return best.words;
}

type Words = typeof EN;

function page(w: Words, body: string, status: number, headers: Headers): Response {
  headers.set("Content-Type", "text/html; charset=utf-8");
  headers.set("Content-Language", w.lang);
  headers.set("Vary", "Accept-Language");
  headers.set("Cache-Control", "no-store");
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "same-origin");
  if (!headers.has("Content-Security-Policy")) headers.set("Content-Security-Policy", "frame-ancestors 'none'");
  return new Response(
    `<!doctype html><html lang="${w.lang}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">` +
      `<title>${w.title}</title><style>body{font:16px/1.5 system-ui;max-width:28rem;margin:2rem auto;padding:0 1rem}` +
      `input,button{font:inherit;padding:.5rem}input[name=code]{width:14rem;text-transform:uppercase}b.n{font-size:2rem;letter-spacing:.2rem}` +
      `.w{border:2px solid #b00;border-radius:.5rem;padding:0 1rem}</style><h1>${w.title}</h1>` +
      body,
    { status, headers },
  );
}

/** A dead end: nothing on it can be tried again, only started again from Claude. */
const say = (w: Words, text: string, status: number, headers = new Headers()) => page(w, `<p role="alert">${escape(text)}</p><p>${escape(w.again)}</p>`, status, headers);

function form(w: Words, handle: string, redirectHost: string, headers: Headers): Response {
  const number = String(crypto.getRandomValues(new Uint32Array(1))[0]! % 10_000).padStart(4, "0");
  return page(
    w,
    `<div class="w"><p><strong>${escape(w.warning)}</strong></p><p>${escape(w.only)}</p></div>` +
      `<p>${escape(w.what(redirectHost))}</p><p>${escape(w.open)}</p>` +
      `<form method="post"><input type="hidden" name="handle" value="${escape(handle)}"><input type="hidden" name="number" value="${number}">` +
      `<p><label>${escape(w.code)}<br><input name="code" autocomplete="off" autocapitalize="characters" spellcheck="false" maxlength="20" ` +
      // ten letters and numbers, a dash or spaces between: what is short of that is not sent, and costs no try
      `required pattern="\\s*([0-9A-Za-z][\\s\\-]*){10}" autofocus></label></p>` +
      `<p>${escape(w.number)}<br><b class="n">${number}</b><br>${escape(w.same)}</p><p>${escape(w.once)}</p>` +
      `<p><button name="decision" value="approve">${escape(w.go)}</button> <button name="decision" value="deny" formnovalidate>${escape(w.cancel)}</button></p></form>`,
    200, headers,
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
  const w = words(req.headers.get("Accept-Language"));
  try {
    if (req.method === "GET") {
      const request = await oauth.parseAuthRequest(req);
      if (!ours(request)) return say(w, w.onlyClaude, 400);
      const details = await oauth.describeConsent(request);
      const consent = await oauth.beginConsent(request);
      await gate(env).kvPut(`page:${await sha256(consent.handle)}`, "1", Math.floor(Date.now() / 1000) + PAGE_SECONDS, null);
      return form(w, consent.handle, details.redirectHost, consent.headers);
    }
    if (req.method !== "POST") return new Response(null, { status: 405 });
    const origin = req.headers.get("Origin");
    if (origin && origin !== new URL(env.RELAY_URL).origin) return say(w, w.ownForm, 403);
    if (Number(req.headers.get("Content-Length") ?? 0) > 4096) return say(w, w.large, 413);
    const sent = await req.formData();
    const handle = String(sent.get("handle") ?? "");
    if (sent.get("decision") !== "approve") {
      const denied = await oauth.denyConsent(req, handle);
      return back(denied.redirectTo, denied.headers);
    }
    // the handle first: it ties this form to the browser that opened the page, and works once, whatever comes of it
    const approved = await oauth.approveConsent(req, handle);
    const request = approved.request;
    if (!ours(request)) return say(w, w.onlyClaude, 400, approved.headers);
    if (!(await gate(env).take(`page:${await sha256(handle)}`))) return say(w, w.late, 400, approved.headers);
    const code = String(sent.get("code") ?? "").toUpperCase().replace(/[\s-]/g, "").replace(/O/g, "0").replace(/[IL]/g, "1");
    const found = code.length === 10 ? await gate(env).takeCode(await sha256(code), addressOf(req)) : "wrong";
    if (found === "too_many") return say(w, w.tooMany, 429, approved.headers);
    if (found === "wrong") return say(w, w.wrong, 400, approved.headers);
    const number = String(sent.get("number") ?? "").replace(/\D/g, "").slice(0, 4);
    const confirmed = await appOf(env, found.app).confirmPairing(number);
    if (confirmed === "offline") return say(w, w.offline, 400, approved.headers);
    if (confirmed === "no") return say(w, w.no, 400, approved.headers);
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
    if (e instanceof AuthorizationError) return e.redirectTo ? Response.redirect(e.redirectTo, 302) : say(w, w.failed, 400);
    if ((e as Error).name === "CimdFetchError") return say(w, w.unverified, 400);
    throw e;
  }
}
