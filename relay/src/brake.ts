// The brake for an assistant stuck in a loop. No daily limit: these two look only at what goes on in a row.

/** The same call with the same answer this many times in a row, and the next is not sent. */
export const REPEATS = 10;
/** Calls that are rightly asked again and again while something is waited for (each waits some seconds by itself). */
export const WAITING_REPEATS = 40;
export const WAITS = new Set(["job_status", "hxpad_status"]);
/** Steps taken back or done again: the same call and answer each time, and rightly so for as many as the app keeps (History.kt). */
export const STEP_REPEATS = 50;
export const STEPS = new Set(["undo", "redo"]);
/** Calls of one device within an hour, after which it pauses until the person says to go on. */
export const HOURLY_CALLS = 500;
/** Refusals said as a tool's answer; an assistant that goes on is then answered 429, by the Worker alone. */
export const TOLD = 3;
export const RETRY_SECONDS = 60;

export const repeating = (times: number) =>
  `You have made this same call with the same arguments ${times} times in a row and got the same answer, so it was not sent to HXpad. ` +
  "Stop repeating it and tell the person what you were trying to do.";
export const paused = (calls: number) =>
  `Paused, nothing was done: ${calls} requests in the last hour. Ask the person to look at HXpad, which asks whether to go on. ` +
  "Do not try again until they say so.";
