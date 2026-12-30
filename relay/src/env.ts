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

/** What a token carries. The app is found by this and by nothing the client sends. */
export interface Props {
  app: string;
  /** every revocation and new pairing counts one up: a token of an earlier count is refused */
  epoch: number;
}

export const hex = (bytes: ArrayBuffer | Uint8Array) => [...new Uint8Array(bytes as ArrayBuffer)].map((b) => b.toString(16).padStart(2, "0")).join("");
export const sha256 = async (text: string) => hex(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text)));
