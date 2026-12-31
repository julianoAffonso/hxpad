# The relay: Claude and an HXpad with no computer beside it

`Claude → (MCP over HTTPS, OAuth) → this Worker → (a WebSocket the app opened) → HXpad on Android → the HX Stomp`

The app's side is `app/src/main/kotlin/br/app/hxpad/Relay.kt`; the tools, their descriptions, the confirmations in the
conversation and the refusals are those of the computer's version (`mcp/src/server.ts` is served from here as it is, and the
app answers each call). Only Claude is let in. What needs a computer (files, measuring and recording sound) is not offered.

The address is one setting, `RELAY_URL` in `wrangler.jsonc` (https://ai.hxpad.app.br), with the Custom Domain beside it on the
same host. `Relay.ADDRESS` in the app says the same.

## What it keeps

- For each paired app: the count of revocations, whether Claude is paired, and the app's own list of tools.
- For the brake, on the app's socket while it is connected: the digest of the last call and of its answer, and how many calls
  there were in each minute of the last hour; while paused, the number it paused at.
- For all of them: the key that signs the sign-in page, a note of each form sent (three minutes), the OAuth records (tokens and codes only as digests), the pairing codes (digests, five minutes) and how
  many attempts an address made.
- Nothing of any call or answer, and no logs. Whoever runs the relay could still read the calls on their way through it.

## Limits

- **No daily limit of HXpad's.** The relay runs on Cloudflare's free plan, whose quota for the day everybody shares; it renews at
  00:00 UTC. `src/quota.ts` says what is answered when the Durable Objects' part is spent; when the Worker's requests are, Cloudflare
  answers by itself (error 1027) and nothing here runs.
- **At once:** 4 calls with the app, 40 at once and 5 a second after. Past that a call waits its turn (up to 40 waiting, 90 s at
  most), and those that waited are done one after another, in order. One whose asker gave up is not sent. Past the bounds: busy,
  nothing done. A socket that drops answers the waiting ones "not done", and the one under way "may have been done".
- Waiting keeps the object awake: 128 MB billed for the time, so 90 s of waiting is at most 11.5 GB-s of the day's 13,000, and
  calls of the same app that wait together share it.
- **A loop** (`src/brake.ts`): the same call with the same answer 10 times in a row (40 for `job_status` and `hxpad_status`, 50
  for `undo` and `redo`, the steps the app keeps) and the next is not sent; 500 calls of a device within an hour and it pauses
  until the person says to go on in HXpad. After 3 refusals the Worker alone answers 429 for 60 s. Measured locally, the whole
  process: 1.6 ms for such a refusal, 5.1 ms for a call that is
  sent. It still costs a Worker request: a loop that ignores Retry-After at one call a second would take 86,400 of the day's 100,000.
- **A socket nobody paired** can be opened by anyone: its hello is at most 64 KB and changes at most 6 times an hour; codes are
  10 an hour for it (20 once paired) and 30 for one address; what a never-paired app left is deleted after a day.
- Pairing codes, client registrations and socket openings are limited against abuse (`src/gate.ts`, `src/index.ts`).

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
7. In the Claude app or at claude.ai: Settings, Connectors, Add custom connector, `https://ai.hxpad.app.br/mcp`.

To take it off: `npx wrangler delete`, then remove the certificate of `ai.hxpad.app.br` under SSL/TLS, Edge Certificates.
