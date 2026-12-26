// The app's error reports pass here, so that the queue the maker reads is not in the app: an APK is public, and whoever knew the
// queue's name could read the reports and fill it. The app knows this address alone, which only takes a report, and few.
import { DurableObject } from "cloudflare:workers";

const MAX_BODY = 260_000, MAX_TEXT = 3_000, MAX_IMAGE = 180_000;      // bytes; the app's picture is about 40 KB
const PER_SENDER = 10, IN_ALL = 200;                                  // reports a day

export default {
  async fetch(request, env) {
    if (new URL(request.url).pathname !== "/report") return new Response("not found", { status: 404 });
    if (request.method !== "POST") return new Response("POST only", { status: 405 });
    if (Number(request.headers.get("content-length") ?? Infinity) > MAX_BODY) return new Response("too large", { status: 413 });
    const report = read(await request.arrayBuffer());
    if (!report) return new Response("not a report", { status: 400 });
    // the address is only counted by its hash, and forgotten the next day
    const counts = env.COUNTS.get(env.COUNTS.idFromName("all"));
    const seen = await counts.take(await hash(request.headers.get("cf-connecting-ip") ?? "?"));
    if (!seen) return new Response("enough for today", { status: 429 });
    return (await pass(env, report)) ? new Response("ok") : new Response("the queue did not take it", { status: 503 });
  },
};

/** {text, image?: base64 of a JPEG}, in the form the apps write; null for anything else. */
export function read(body) {
  if (body.byteLength > MAX_BODY) return null;
  let r;
  try { r = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(body)); } catch { return null; }
  if (typeof r?.text !== "string" || r.text.length > MAX_TEXT || !/^(O app fechou|Erro em segundo plano)\nTela: .*\nAparelho: .*\nVersão: /.test(r.text)) return null;
  if (r.image == null) return { text: r.text, image: null };
  if (typeof r.image !== "string" || r.image.length > MAX_IMAGE * 4 / 3 + 4) return null;
  let image;
  try { image = Uint8Array.from(atob(r.image), c => c.charCodeAt(0)); } catch { return null; }
  return image[0] === 0xff && image[1] === 0xd8 && image[2] === 0xff ? { text: r.text, image } : null;
}

async function hash(text) {
  const day = new Date().toISOString().slice(0, 10);
  const h = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(day + text));
  return [...new Uint8Array(h).slice(0, 12)].map(b => b.toString(16).padStart(2, "0")).join("");
}

const encoded = s => "=?UTF-8?B?" + btoa(String.fromCharCode(...new TextEncoder().encode(s))) + "?=";

async function pass(env, { text, image }) {
  const headers = { Title: encoded(`${env.APP}: ${text.split("\n")[0]}`), Tags: "warning" };
  if (image) { headers.Filename = "tela.jpg"; headers.Message = encoded(text.slice(0, 1500).replaceAll("\\", "/").replaceAll("\n", "\\n")); }
  const r = await fetch(`${env.QUEUE}/${env.TOPIC}`, { method: image ? "PUT" : "POST", headers, body: image ?? text });
  if (!r.ok) console.log("ntfy", r.status);
  return r.ok;
}

/** How many reports came today, in all and from each sender. */
export class Counts extends DurableObject {
  async take(sender) {
    const day = new Date().toISOString().slice(0, 10);
    if ((await this.ctx.storage.get("day")) !== day) { await this.ctx.storage.deleteAll(); await this.ctx.storage.put("day", day); }
    const all = (await this.ctx.storage.get("all")) ?? 0, mine = (await this.ctx.storage.get(sender)) ?? 0;
    if (all >= IN_ALL || mine >= PER_SENDER) return false;
    await this.ctx.storage.put({ all: all + 1, [sender]: mine + 1 });
    return true;
  }
}
