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
  waiting: "Now look at HXpad and allow it there, if the number is the same.",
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
  waiting: "Agora olhe o HXpad e permita lá, se o número for o mesmo.",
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

// docs/logo.svg
const LOGO =
  `<svg viewBox="18 18 72 72" width="56" height="56" aria-hidden="true"><rect x="18" y="18" width="72" height="72" rx="16" fill="#1B1530"/>` +
  `<path d="M27,54 L78,54" stroke="#CDBDFF" stroke-width="2.2" stroke-linecap="round"/>` +
  `<path d="M24.5,48.8C27.8,48.8 33,52.2 33,54C33,55.8 27.8,59.2 24.5,59.2C22.6,59.2 22,57 22,54C22,51 22.6,48.8 24.5,48.8ZM77,49.2L86,54L77,58.8Z" fill="#CDBDFF"/>` +
  [["34.5", "#FFB829"], ["45", "#F23B4E"], ["55.5", "#2F7BF5"], ["66", "#1FC16B"]].map(([x, c]) => `<rect x="${x}" y="48.5" width="11" height="11" rx="2" fill="${c}"/>`).join("") +
  `</svg>`;

const STYLE =
  `:root{color-scheme:dark}*{box-sizing:border-box}` +
  `body{margin:0;background:#100E14;color:#EFEAF4;font:16px/1.5 system-ui,sans-serif}` +
  `main{max-width:27rem;margin:0 auto;padding:1.5rem 1.25rem 2rem}header{display:flex;align-items:center;gap:.9rem;margin-bottom:1.25rem}svg{flex:none}` +
  `h1{font-size:1.35rem;line-height:1.25;margin:0}p{margin:0}p+p{margin-top:.35rem}` +
  `.w,.s{border-radius:1rem;padding:1rem;margin-bottom:.9rem}.w{background:#33270C;border:1px solid #FFB829}.w strong{color:#FFCF70}` +
  `.s{background:#1B1822;border:1px solid #2F2A38}label{display:block;font-weight:600;margin:.8rem 0 .4rem}` +
  `input[name=code]{width:100%;padding:.75rem .5rem;border:2px solid #4A4358;border-radius:.75rem;background:#100E14;color:#fff;text-align:center;text-transform:uppercase;font:600 1.4rem/1.3 ui-monospace,monospace;letter-spacing:.08em}` +
  `input[name=code]::placeholder{color:#6A6179;opacity:1}input[name=code]:focus{outline:0;border-color:#D0BCFF}` +
  `.n{display:block;margin:.4rem 0;text-align:center;color:#FFB829;font:700 2.4rem/1.2 ui-monospace,monospace;letter-spacing:.25em;text-indent:.25em}` +
  `.b{display:flex;flex-direction:column;gap:.6rem;margin-bottom:1rem}button{font:inherit;font-weight:600;padding:.9rem 1rem;border-radius:999px;border:1px solid #4A4358;background:none;color:#EFEAF4}` +
  `button.go{border-color:#D0BCFF;background:#D0BCFF;color:#1B1530}button:focus-visible{outline:3px solid #FFB829;outline-offset:2px}small{display:block;color:#ACA5B8;font-size:.85rem}small+small{margin-top:.5rem}` +
  `.wait{display:none;color:#FFCF70;font-weight:600;margin-bottom:1rem}form.sent .wait{display:block}form.sent .b{display:none}`;

/** The code's mask: letters and numbers only, the dash by itself after the fifth. Without it the page works the same. */
const SCRIPT =
  `const c=document.querySelector("input[name=code]"),f=c.form;` +
  `c.addEventListener("input",()=>{const k=s=>s.replace(/[^0-9a-z]/gi,""),v=k(c.value).slice(0,10),n=v.length>5?v.slice(0,5)+"-"+v.slice(5):v;` +
  `if(n===c.value)return;const b=k(c.value.slice(0,c.selectionStart)).length,at=Math.min(n.length,b>5?b+1:b);c.value=n;c.setSelectionRange(at,at)});` +
  // after the form is on its way: a button taken away sooner would not be sent
  `f.addEventListener("submit",e=>{if(e.submitter&&e.submitter.value==="approve")setTimeout(()=>f.classList.add("sent"))});` +
  `addEventListener("pageshow",()=>f.classList.remove("sent"));`;

function page(w: Words, body: string, status: number, headers: Headers, script = ""): Response {
  const nonce = crypto.randomUUID();
  headers.set("Content-Type", "text/html; charset=utf-8");
  headers.set("Content-Language", w.lang);
  headers.set("Vary", "Accept-Language");
  headers.set("Cache-Control", "no-store");
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("Referrer-Policy", "same-origin");
  // nothing from outside, and no script but the page's own (no form-action: it would stop the way back to Claude)
  headers.set("Content-Security-Policy", `default-src 'none'; style-src 'nonce-${nonce}'; script-src 'nonce-${nonce}'; base-uri 'none'; frame-ancestors 'none'`);
  return new Response(
    `<!doctype html><html lang="${w.lang}"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><meta name="theme-color" content="#100E14">` +
      `<title>${w.title}</title><style nonce="${nonce}">${STYLE}</style><main><header>${LOGO}<h1>${w.title}</h1></header>` +
      body + `</main>` + (script && `<script nonce="${nonce}">${script}</script>`),
    { status, headers },
  );
}

/** A dead end: nothing on it can be tried again, only started again from Claude. */
const say = (w: Words, text: string, status: number, headers = new Headers()) => page(w, `<div class="w"><p role="alert"><strong>${escape(text)}</strong></p><p>${escape(w.again)}</p></div>`, status, headers);

function form(w: Words, handle: string, redirectHost: string, headers: Headers): Response {
  const number = String(crypto.getRandomValues(new Uint32Array(1))[0]! % 10_000).padStart(4, "0");
  return page(
    w,
    `<div class="w"><p><strong>${escape(w.warning)}</strong></p><p>${escape(w.only)}</p></div>` +
      `<form method="post"><input type="hidden" name="handle" value="${escape(handle)}"><input type="hidden" name="number" value="${number}">` +
      `<div class="s"><p>${escape(w.open)}</p>` +
      `<label for="code">${escape(w.code)}</label><input id="code" name="code" placeholder="XXXXX-XXXXX" autocomplete="off" autocorrect="off" autocapitalize="characters" spellcheck="false" maxlength="20" ` +
      // ten letters and numbers, a dash or spaces between: what is short of that is not sent, and costs no try
      `required pattern="\\s*([0-9A-Za-z][\\s\\-]*){10}" autofocus></div>` +
      `<div class="s"><p>${escape(w.number)}</p><b class="n">${number}</b><p>${escape(w.same)}</p></div>` +
      `<p class="wait" role="status">${escape(w.waiting)}</p>` +
      `<div class="b"><button class="go" name="decision" value="approve">${escape(w.go)}</button><button name="decision" value="deny" formnovalidate>${escape(w.cancel)}</button></div></form>` +
      `<small>${escape(w.once)}</small><small>${escape(w.what(redirectHost))}</small>`,
    200, headers, SCRIPT,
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
