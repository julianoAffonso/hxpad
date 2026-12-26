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
    if (!env.TOPIC) return new Response("not set up", { status: 503 });      // never to a queue with a name anyone would guess
    // the address is only counted, by a hash that is another one the next day
    const counts = env.COUNTS.get(env.COUNTS.idFromName("all"));
    const sender = await hash(network(request.headers.get("cf-connecting-ip") ?? "?"));
    if (!(await counts.take(sender))) return new Response("enough for today", { status: 429 });
    if (await pass(env, report)) return new Response("ok");
    await counts.back(sender);
    return new Response("the queue did not take it", { status: 503 });
  },
};

/** One home has many IPv6 addresses to itself: the first half is what tells it from another. */
export function network(ip) {
  if (!ip.includes(":")) return ip;
  const [head, tail] = ip.split("::").map(h => h ? h.split(":") : []);
  const groups = tail ? [...head, ...Array(Math.max(0, 8 - head.length - tail.length)).fill("0"), ...tail] : head;
  return groups.slice(0, 4).map(g => parseInt(g, 16).toString(16)).join(":");
}

/** {text, image?: base64 of a JPEG}, in the form the app writes; null for anything else. A picture that is none is left out. */
export function read(body) {
  if (body.byteLength > MAX_BODY) return null;
  let r;
  try { r = JSON.parse(new TextDecoder("utf-8", { fatal: true }).decode(body)); } catch { return null; }
  if (typeof r?.text !== "string" || r.text.length > MAX_TEXT || !/^(O app fechou|Erro em segundo plano)\nTela: .*\nAparelho: .*\nVersão: /.test(r.text)) return null;
  const alone = { text: r.text, image: null };
  if (typeof r.image !== "string" || r.image.length > MAX_IMAGE * 4 / 3 + 4) return alone;
  let image;
  try { image = Uint8Array.from(atob(r.image), c => c.charCodeAt(0)); } catch { return alone; }
  return image[0] === 0xff && image[1] === 0xd8 && image[2] === 0xff ? { text: r.text, image } : alone;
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
  const r = await fetch(`${env.QUEUE}/${env.TOPIC}`, { method: image ? "PUT" : "POST", headers, body: image ?? text }).catch(e => ({ ok: false, status: String(e) }));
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

  /** One that the queue did not take is not counted. */
  async back(sender) {
    const all = (await this.ctx.storage.get("all")) ?? 0, mine = (await this.ctx.storage.get(sender)) ?? 0;
    if (all > 0 && mine > 0) await this.ctx.storage.put({ all: all - 1, [sender]: mine - 1 });
  }
}
