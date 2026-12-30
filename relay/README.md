# The relay: Claude and an HXpad with no computer beside it

`Claude → (MCP over HTTPS, OAuth) → this Worker → (a WebSocket the app opened) → HXpad on Android → the HX Stomp`

The app's side is `app/src/main/kotlin/br/app/hxpad/Relay.kt`; the tools, their descriptions, the confirmations in the
conversation and the refusals are those of the computer's version (`mcp/src/server.ts` is served from here as it is, and the
app answers each call). Only Claude is let in. What needs a computer (files, measuring and recording sound) is not offered.

The address is one setting, `RELAY_URL` in `wrangler.jsonc` (https://ai.hxpad.app.br), with the Custom Domain beside it on the
same host. `Relay.ADDRESS` in the app says the same.

## What it keeps

- For each paired app: the count of revocations, whether Claude is paired, and the app's own list of tools.
- For all of them: the OAuth records (tokens and codes only as digests), the pairing codes (digests, five minutes) and how
  many attempts an address made.
- Nothing of any call or answer, and no logs. Whoever runs the relay could still read the calls on their way through it.

## Limits

- **Everybody's day:** `BUDGET` (`src/budget.ts`) = 100,000 Durable Object requests x 0.6 / 2.09 = 28,708 calls; the 40 % kept is for
  pairing, renewals, connections and errors.hxpad.app.br. An app's object reports to the Gate every 25 calls (`BATCH`), on its
  first call of the day and when its socket closes, so the budget can be passed by at most 24 calls for each app active at that
  moment (500 apps: 12,000 calls, about 25,000 requests, inside the reserve). Past half of it a device's share shrinks with what
  is left, down to 100.
- **A day:** `DAILY_CALLS` (`src/app-relay.ts`), 2,000 tool calls in a UTC day; from 80 % the app shows what is left. Refused before
  it reaches the app. The count lives in memory and on the app's socket, which both outlive hibernation, and is written to storage
  every 50 calls and when the socket closes: a deploy or an eviction that closes nothing loses at most 49. A call costs one Worker
  request and two Durable Object requests (the token, the app's object). Once over, the Worker that heard it answers that token's
  calls itself for ten minutes, at one Worker request each (one isolate's memory: best effort).
- **At once:** 4 calls with the app, 40 at once and 5 a second after. Past that a call waits its turn (up to 40 waiting, 90 s at
  most), and those that waited are done one after another, in order. One whose asker gave up is not sent. Past the bounds: busy,
  nothing done. A socket that drops answers the waiting ones "not done", and the one under way "may have been done".
- Waiting keeps the object awake: 128 MB billed for the time, so 90 s of waiting is at most 11.5 GB-s of the day's 13,000, and
  calls of the same app that wait together share it.

## Tests

    (cd ../mcp && npm ci) && npm ci
    npm test && npm run check
    cd .. && HXPAD_RELAY_E2E=1 ./gradlew :app:testDebugUnitTest --tests br.app.hxpad.RelayEndToEndTest

The last one starts this Worker with wrangler on 127.0.0.1 and drives it with a Claude played by the test, the app's own client
and the simulated unit.

## Putting it on line

Only with the maker's yes, in the account that serves hxpad.app.br. It adds one Worker and one name, `ai.hxpad.app.br`;
the apex, `www` and the error relay are not touched.

1. In the Cloudflare dashboard, check that there is no DNS record named `ai` in the zone.
2. Make an API token (My Profile, API Tokens, Custom token), with an expiry of a day:
   - Account, Workers Scripts, Edit
   - Account, Account Settings, Read
   - Zone `hxpad.app.br` only, Workers Routes, Edit
   - Zone `hxpad.app.br` only, Zone, Read
3. In a terminal, without writing the token to any file:

       cd relay
       read -s CLOUDFLARE_API_TOKEN && export CLOUDFLARE_API_TOKEN
       export CLOUDFLARE_ACCOUNT_ID=...        # shown on the dashboard's Workers page
       (cd ../mcp && npm ci) && npm ci && npm test
       npx wrangler deploy --dry-run && npx wrangler deploy
       unset CLOUDFLARE_API_TOKEN

4. Delete the token.
5. Check: `curl https://ai.hxpad.app.br/.well-known/oauth-authorization-server` answers with that issuer;
   `curl -i -X POST https://ai.hxpad.app.br/mcp` answers 401.
6. In the dashboard, Worker `hxpad-relay`, Settings: Observability off, and no `workers.dev` or preview address.
7. In claude.ai, on the web: Settings, Connectors, Add custom connector, `https://ai.hxpad.app.br/mcp`.

To take it off: `npx wrangler delete`, then remove the certificate of `ai.hxpad.app.br` under SSL/TLS, Edge Certificates.
