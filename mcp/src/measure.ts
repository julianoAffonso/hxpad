// The tools that have HXpad measure the open preset's sound (AssistantMeasure.kt in the app, which holds the limits). The
// assistant gets numbers in words, never audio; the recording is one the person named for read_reference.

import { z } from "zod";

type Tool = (name: string, title: string, description: string, inputSchema: Record<string, z.ZodTypeAny>, annotations: Record<string, boolean>) => unknown;

export function registerMeasure(tool: Tool, preset: z.ZodTypeAny): void {
  tool(
    "measure_start",
    "Measure the sound",
    "SOUND COMES OUT OF THE UNIT AT ONCE: tell the person so, in the conversation, BEFORE every call, and that they may turn it down. Has HXpad play a test signal, or the person's own dry playing (own_take), " +
      "through the HX Stomp over USB, record its output and compare it with the person's recording. Call " +
      "read_reference with it before: that is what it compares with (in the range of the instrument you told it). HXpad shows a Stop button; once the person presses it the next call is refused, to be talked about. mode check: measure once, turn nothing. mode refine: only with own_take, also search better values " +
      "for 1 to 6 numeric knobs you name, within min and max. Choose blocks and sensible starting values first: knobs cannot " +
      "make up for the wrong amp, cab or effect. Returns at once and takes " +
      "some minutes; follow with measure_status. Nothing is saved, and the new values are one undo step. Knobs that " +
      "only set a level (Level, Ch Vol, Output, a Gain block) are refused: loudness is matched. Only on a Mac or Linux with the unit connected, not in the demonstration. " +
      "The result can say the tone came closer, never that it matches: ask the person to listen.",
    {
      mode: z.enum(["check", "refine"]),
      preset,
      knobs: z
        .array(
          z.object({
            block: z.string().max(10).describe("A position (A1…B8), or input, output, split or mixer."),
            part: z.enum(["block", "cab"]).optional(),
            name: z.string().max(40).describe('The knob\'s name from get_preset, or "#2".'),
            min: z.number().optional().describe("Lowest value to try, in the units get_preset shows. Default: 30 % of the knob's travel under the present one (a frequency: divided by 2.8)."),
            max: z.number().optional().describe("Highest value to try. Default: as far above it. A knob in dB goes at most 6 dB up."),
          }),
        )
        .max(6)
        .optional()
        .describe("For refine: the knobs, fewest that matter. Leave out for check."),
      own_take: z.string().min(1).max(4096).optional().describe("The person's own dry playing, played in place of the test signal; refine needs it. A recording HXpad keeps (list_own_playing), written \"#3\", or the whole path of a dry recording they offered."),
      max_tries: z.number().int().min(8).max(60).optional().describe("How many times at most the signal is played (default 30, about 8 s each; up to 17 s with the person's own dry take)."),
    },
    { readOnlyHint: false, destructiveHint: false, openWorldHint: false },
  );

  tool(
    "measure_status",
    "How the measurement goes",
    "Whether the measurement runs (tries done of how many) or ended, and the result: a difference " +
      "score before and after, what still differs in words, the knobs' old and new values, and how far to trust it. While it " +
      "runs, wait some 20 seconds between calls.",
    {},
    { readOnlyHint: true, openWorldHint: false },
  );

  tool("measure_stop", "Stop measuring", "Stops the measurement; everything is put back as it was.", {}, { readOnlyHint: false, destructiveHint: false, openWorldHint: false });
}
