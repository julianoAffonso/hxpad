import { cloudflareTest } from "@cloudflare/vitest-pool-workers";
import { defineConfig } from "vitest/config";

export default defineConfig({
  plugins: [cloudflareTest({ wrangler: { configPath: "./wrangler.jsonc" }, miniflare: { bindings: { RELAY_URL: "https://relay.test" } } })],
  // dozens of calls, one after the other, took 5.04 s on GitHub's machine, over the 5 s a test has by itself (31/12/2026)
  test: { testTimeout: 30_000 },
});
