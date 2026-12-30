// Cloudflare's free quota for the day. There is no daily limit of HXpad's: when Cloudflare's is spent, the relay does nothing
// until it renews at 00:00 UTC. Two cases:
// - the Worker's requests: our code does not run, and Cloudflare answers by itself (its error 1027);
// - the Durable Objects' requests, rows or time: the Worker runs, the object's call throws, and what is below answers.
// Cloudflare documents no text for those errors, so they are told apart from other failures by the words below.

const SPENT = /free tier|exceeded (the )?(allowed|daily|account)|daily (request |row )?limit/i;
export const quotaSpent = (e: unknown) => SPENT.test(String((e as Error)?.message ?? e));

/** Seconds until the quota renews. */
export const untilRenewed = (now = Date.now()) => Math.ceil((86_400_000 - (now % 86_400_000)) / 1000);

/** What Claude is told; [offsetMinutes] of the device's clock from UTC, when it is known. */
export function spentText(offsetMinutes?: number, maybe = false) {
  let local = "";
  if (offsetMinutes !== undefined) {
    const at = ((offsetMinutes % 1440) + 1440) % 1440;
    local = ` (${String(Math.floor(at / 60)).padStart(2, "0")}:${String(at % 60).padStart(2, "0")} on the device)`;
  }
  return (
    `HXpad's relay used up Cloudflare's free quota for today, ${maybe ? "while this was under way: it may have been done or not" : "so this was not done"}. ` +
    `Try again after 00:00 UTC${local}. ` +
    "HXpad on a computer does not go through the relay. Tell the person, and do not try again before then."
  );
}

/** A tools/call that was not done, as the answer to the request [id]. */
export const refusal = (id: unknown, text: string) =>
  Response.json({ jsonrpc: "2.0", id, result: { content: [{ type: "text", text }], isError: true } });
