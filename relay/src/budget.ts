// What one day of Cloudflare's free plan gives this relay, and how it is shared. Days are Cloudflare's: they turn at 00:00 UTC.

/** The plan's Durable Object requests in a day, for the whole account: they run out before anything else does. */
export const DO_REQUESTS_A_DAY = 100_000;
/** Calls an app's object counts before it tells the Gate, in one request: no request for each call. */
export const BATCH = 25;
/** What one call costs: the token looked up, the app's object, its answer (20 messages are billed as one request), its share of a report. */
export const DO_PER_CALL = 1 + 1 + 1 / 20 + 1 / BATCH;
/** Left for pairing, token renewal, connections, the rest of MCP and the error relay (errors.hxpad.app.br), in the same account. */
export const RESERVE = 0.4;
/** 100,000 x 0.6 / 2.09 = 28,708 calls a day for everybody. */
export const BUDGET = Math.floor((DO_REQUESTS_A_DAY * (1 - RESERVE)) / DO_PER_CALL);
/** However low the budget runs, a device that has not used any gets these. */
export const LEAST_CALLS = 100;

/**
 * The calls of one device today: [most] while half of everybody's budget is left, and from there in proportion to what is
 * left, so that who comes late still gets some.
 */
export function capFor(most: number, budget: number, spent: number): number {
  const half = budget / 2;
  const left = budget - spent;
  if (left >= half) return most;
  return Math.min(most, Math.max(LEAST_CALLS, Math.round((most * left) / half)));
}
