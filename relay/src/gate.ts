// What all apps share, in one SQLite-backed Durable Object: the OAuth library's records (it asks for a KV namespace; this
// answers as one, so the free plan's 1,000 KV writes a day are not in the way, and a revocation is seen at once), the
// pairing codes (by their digest) and how many attempts an address made. Nothing of any tool call comes here.

import { DurableObject } from "cloudflare:workers";
import type { Env } from "./env.js";

// Guessing, in numbers. A code is 10 of 32 letters: 2^50, about 1.1e15. It lives 5 minutes, is taken once, and an app has one
// at a time, so a right guess must fall on one of the codes alive just then. An address gets 5 wrong ones in 10 minutes; all
// addresses together get 10,000, so 2,000 addresses, not 40, are needed to hold pairing up. At that ceiling there are 1.44
// million guesses a day: with 100 codes alive at every moment, the chance of one being hit in a day is 1.44e6 x 100 / 1.1e15,
// about 1 in 8 million. And a code guessed is still only a question on its owner's screen.
export const WRONG_PER_ADDRESS = 5;
export const WRONG_IN_ALL = 10_000;

type Row = { v: string; meta: string | null; exp: number | null };

export class Gate extends DurableObject<Env> {
  private readonly sql: SqlStorage;

  constructor(ctx: DurableObjectState, env: Env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.sql.exec(`CREATE TABLE IF NOT EXISTS kv (k TEXT PRIMARY KEY, v TEXT NOT NULL, meta TEXT, exp INTEGER) WITHOUT ROWID;
      CREATE TABLE IF NOT EXISTS codes (hash TEXT PRIMARY KEY, app TEXT NOT NULL UNIQUE, exp INTEGER NOT NULL);
      CREATE TABLE IF NOT EXISTS tries (bucket TEXT PRIMARY KEY, n INTEGER NOT NULL, exp INTEGER NOT NULL) WITHOUT ROWID;`);
  }

  private now() {
    return Math.floor(Date.now() / 1000);
  }

  private async sweepLater() {
    if ((await this.ctx.storage.getAlarm()) === null) await this.ctx.storage.setAlarm(Date.now() + 24 * 3600_000);
  }

  override async alarm() {
    const now = this.now();
    this.sql.exec("DELETE FROM kv WHERE exp <= ?", now);
    this.sql.exec("DELETE FROM codes WHERE exp <= ?", now);
    this.sql.exec("DELETE FROM tries WHERE exp <= ?", now);
    const left = this.sql.exec<{ n: number }>("SELECT (SELECT COUNT(*) FROM kv WHERE exp IS NOT NULL) + (SELECT COUNT(*) FROM tries) + (SELECT COUNT(*) FROM codes) AS n").one().n;
    if (left > 0) await this.sweepLater();
  }

  // ---- what the OAuth library asks of a KV namespace

  /** a test makes the storage fail as it does when the day's quota is spent */
  broken?: string;

  kvGet(key: string): { v: string; meta: string | null } | null {
    if (this.broken) throw new Error(this.broken);
    const r = this.sql.exec<Row>("SELECT v, meta, exp FROM kv WHERE k = ?", key).toArray()[0];
    return r && (r.exp === null || r.exp > this.now()) ? { v: r.v, meta: r.meta } : null;
  }

  async kvPut(key: string, value: string, exp: number | null, meta: string | null) {
    this.sql.exec("INSERT OR REPLACE INTO kv (k, v, meta, exp) VALUES (?, ?, ?, ?)", key, value, meta, exp);
    if (exp !== null) await this.sweepLater();
  }

  /** Notes [key] until [exp] and says whether it was not noted already: what may be used once. */
  async once(key: string, exp: number): Promise<boolean> {
    if (this.kvGet(key)) return false;
    await this.kvPut(key, "1", exp, null);
    return true;
  }

  /** What signs the sign-in page's form: made once, and kept. */
  pageKey(): string {
    const kept = this.kvGet("page-key");
    if (kept) return kept.v;
    const made = [...crypto.getRandomValues(new Uint8Array(32))].map((b) => b.toString(16).padStart(2, "0")).join("");
    this.sql.exec("INSERT INTO kv (k, v) VALUES ('page-key', ?)", made);
    return made;
  }

  kvDelete(key: string) {
    this.sql.exec("DELETE FROM kv WHERE k = ?", key);
  }

  kvList(prefix: string, limit: number, after: string) {
    const rows = this.sql
      .exec<{ k: string; meta: string | null; exp: number | null }>(
        "SELECT k, meta, exp FROM kv WHERE k > ? AND substr(k, 1, ?) = ? AND (exp IS NULL OR exp > ?) ORDER BY k LIMIT ?",
        after, prefix.length, prefix, this.now(), limit + 1,
      )
      .toArray();
    return { rows: rows.slice(0, limit), more: rows.length > limit };
  }

  // ---- attempts

  /** One more attempt in [bucket]; false when it is over [most] in [seconds]. */
  async allow(bucket: string, most: number, seconds: number): Promise<boolean> {
    if (this.broken) throw new Error(this.broken);
    if (!this.room(bucket, most)) return false;
    this.count(bucket, seconds);
    await this.sweepLater();
    return true;
  }

  private room(bucket: string, most: number) {
    const r = this.sql.exec<{ n: number }>("SELECT n FROM tries WHERE bucket = ? AND exp > ?", bucket, this.now()).toArray()[0];
    return !r || r.n < most;
  }

  private count(bucket: string, seconds: number) {
    const now = this.now();
    this.sql.exec(
      "INSERT INTO tries (bucket, n, exp) VALUES (?, 1, ?) ON CONFLICT(bucket) DO UPDATE SET n = CASE WHEN exp > ? THEN n + 1 ELSE 1 END, exp = CASE WHEN exp > ? THEN exp ELSE ? END",
      bucket, now + seconds, now, now, now + seconds,
    );
  }

  // ---- pairing codes: one for each app, used once

  async putCode(hash: string, app: string, seconds: number) {
    this.sql.exec("DELETE FROM codes WHERE app = ?", app);
    this.sql.exec("INSERT OR REPLACE INTO codes (hash, app, exp) VALUES (?, ?, ?)", hash, app, this.now() + seconds);
    await this.sweepLater();
  }

  dropCode(app: string) {
    this.sql.exec("DELETE FROM codes WHERE app = ?", app);
  }

  /** The app a code was made for, and the code is spent. Wrong guesses are counted, by address and in all. */
  async takeCode(hash: string, address: string): Promise<{ app: string } | "wrong" | "too_many"> {
    // only wrong guesses count, so a person who types it right is never kept out by their own earlier mistakes past the limit
    if (!this.room(`code:${address}`, WRONG_PER_ADDRESS) || !this.room("code:all", WRONG_IN_ALL)) return "too_many";
    const r = this.sql.exec<{ app: string }>("DELETE FROM codes WHERE hash = ? AND exp > ? RETURNING app", hash, this.now()).toArray()[0];
    if (r) return { app: r.app };
    this.count(`code:${address}`, 600);
    this.count("code:all", 600);
    await this.sweepLater();
    return "wrong";
  }
}

/** The Gate as the KV namespace the OAuth library wants: only the calls it makes. */
export function kvOf(stub: DurableObjectStub<Gate>): KVNamespace {
  const kv = {
    async get(key: string, options?: string | { type?: string }) {
      const r = await stub.kvGet(key);
      if (!r) return null;
      const type = typeof options === "string" ? options : options?.type;
      return type === "json" ? JSON.parse(r.v) : r.v;
    },
    async put(key: string, value: string, options?: { expiration?: number; expirationTtl?: number; metadata?: unknown }) {
      const exp = options?.expiration ?? (options?.expirationTtl ? Math.floor(Date.now() / 1000) + options.expirationTtl : null);
      await stub.kvPut(key, value, exp, options?.metadata === undefined ? null : JSON.stringify(options.metadata));
    },
    async delete(key: string) {
      await stub.kvDelete(key);
    },
    async list(options?: { prefix?: string; limit?: number; cursor?: string }) {
      const { rows, more } = await stub.kvList(options?.prefix ?? "", Math.min(options?.limit ?? 1000, 1000), options?.cursor ?? "");
      const keys = rows.map((r) => ({ name: r.k, expiration: r.exp ?? undefined, metadata: r.meta === null ? undefined : JSON.parse(r.meta) }));
      return more ? { keys, list_complete: false, cursor: rows[rows.length - 1]!.k } : { keys, list_complete: true };
    },
  };
  return kv as unknown as KVNamespace;
}
