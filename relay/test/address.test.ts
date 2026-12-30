import readme from "../../README.md?raw";
import leiame from "../../README.pt-BR.md?raw";
import { DAILY_CALLS } from "../src/app-relay.js";
// The address is one setting; the Custom Domain beside it must name the same host, and there is no second address.
import { expect, it } from "vitest";
import raw from "../wrangler.jsonc?raw";

it("serves one host, the one of RELAY_URL", () => {
  const config = JSON.parse(raw.replace(/^\s*\/\/.*$/gm, ""));
  expect(config.routes).toEqual([{ pattern: new URL(config.vars.RELAY_URL).host, custom_domain: true }]);
  expect(config.vars.RELAY_URL).toBe(`https://${config.routes[0].pattern}`);
  expect([config.workers_dev, config.preview_urls]).toEqual([false, false]);
});

it("says in both READMEs the day's number the relay has", () => {
  const n = DAILY_CALLS.toLocaleString("en-US");
  expect(readme).toContain(`Up to ${n} commands a day`);
  expect(leiame).toContain(`Até ${n.replace(",", ".")} comandos por dia`);
});
