// The package's own version, in a file of its own: the client says it to the app, and the server to the assistant.
import { readFileSync } from "node:fs";

// the one in package.json (it ships beside dist/), so the two never disagree
// Where there is no file to read (the relay runs this server inside a Cloudflare Worker), it is not told.
export const VERSION: string = (() => {
  try {
    return JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")).version as string;
  } catch {
    return "0.0.0";
  }
})();
