// The package's own version, in a file of its own: the client says it to the app, and the server to the assistant.
import { readFileSync } from "node:fs";

// the one in package.json (it ships beside dist/), so the two never disagree
export const VERSION: string = JSON.parse(readFileSync(new URL("../package.json", import.meta.url), "utf8")).version;
