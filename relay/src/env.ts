import type { AppRelay } from "./app-relay.js";
import type { Gate } from "./gate.js";

export interface Env {
  /** the relay's public address, no path and no final slash: what tokens are issued for, so it must be exact */
  RELAY_URL: string;
  APPS: DurableObjectNamespace<AppRelay>;
  GATE: DurableObjectNamespace<Gate>;
}

/** The one place for what is shared by all: OAuth records, pairing codes and attempt counts. */
export const gate = (env: Env) => env.GATE.get(env.GATE.idFromName("gate"));

export const appOf = (env: Env, id: string) => env.APPS.get(env.APPS.idFromName(id));

/**
 * What attempts are counted by. One person with IPv6 has a whole /64 of addresses, often more: they count as one.
 */
export function addressOf(request: Request): string {
  const ip = request.headers.get("CF-Connecting-IP") ?? "local";
  if (!ip.includes(":") || ip.includes(".")) return ip;
  const [head = "", tail] = ip.toLowerCase().split("::");
  const left = head ? head.split(":") : [];
  const right = tail ? tail.split(":") : [];
  const groups = tail === undefined ? left : [...left, ...Array<string>(Math.max(0, 8 - left.length - right.length)).fill("0"), ...right];
  return groups.slice(0, 4).map((g) => parseInt(g, 16).toString(16)).join(":");
}

/** What a token carries. The app is found by this and by nothing the client sends. */
export interface Props {
  app: string;
  /** every revocation and new pairing counts one up: a token of an earlier count is refused */
  epoch: number;
}

export const hex = (bytes: ArrayBuffer | Uint8Array) => [...new Uint8Array(bytes as ArrayBuffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
export const sha256 = async (text: string) => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
