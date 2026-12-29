// A fake HXpad local API with the routes and rules the client relies on. The app's own are tested in Kotlin, and the two
// together in e2e.mjs.
import { createServer } from "node:http";
import { createHash, createHmac } from "node:crypto";

export function fakeApp({ approve = true, busy = false, impostor = false, api = 5, version = "0.1.1", told = [] } = {}) {
  const programs = new Map(); // client -> digest
  const seen = [];
  const state = { version, told, cut: null }; // what the app says of itself, which an update of it changes
  let polls = 0;
  const server = createServer(async (req, res) => {
    const url = new URL(req.url, "http://x");
    const chunks = [];
    for await (const c of req) chunks.push(c);
    const body = Buffer.concat(chunks).toString();
    const port = server.address().port;
    seen.push({ path: url.pathname, method: req.method, headers: req.headers });
    const send = (status, obj) => { res.writeHead(status, { "Content-Type": "application/json" }); res.end(JSON.stringify(obj)); };
    if (req.headers.origin || req.headers["x-hxpad"] !== "1" || req.headers.host !== `127.0.0.1:${port}`) return send(403, {});
    if (url.pathname === "/api/hello") {
      const digest = programs.get(url.searchParams.get("client"));
      const proof = impostor ? "0".repeat(64) : digest && createHmac("sha256", digest).update(`${url.searchParams.get("nonce")}:${port}`).digest("hex");
      return send(200, { app: "HXpad", api, version: state.version, ...(proof ? { proof } : {}) });
    }
    if (url.pathname === "/api/pair" && req.method === "POST") return busy ? send(429, { error: "HXpad is already asking the person something" }) : send(200, { id: "r1", code: "4821" });
    if (url.pathname === "/api/pair") {
      if (!approve) return send(403, {});
      if (++polls < 2) return send(202, {});
      programs.set("c1", createHash("sha256").update("k123").digest("hex"));
      return send(200, { client: "c1", key: "k123" });
    }
    if (req.headers.authorization !== "Bearer c1.k123" || !programs.has("c1")) return send(401, {});
    const name = url.pathname.replace("/api/tool/", "");
    if (name === "tools") return send(200, { result: { tools: state.told } });
    if (state.cut === "before") return req.socket.destroy();
    if (state.cut === "within") { res.writeHead(200, { "Content-Type": "application/json", "Content-Length": "99" }); res.write("{"); return setTimeout(() => req.socket.destroy(), 20); }
    if (name === "remove_block") return send(409, { error: "There is no block at A3. Call get_preset." });
    return send(200, { result: { tool: name, args: JSON.parse(body) } });
  });
  return new Promise((ok) => server.listen(0, "127.0.0.1", () => ok({ server, url: `http://127.0.0.1:${server.address().port}`, programs, seen, state })));
}
