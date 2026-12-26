# The relay of the error reports

When the app itself fails it sends a short report to its maker. An APK is public: a queue's name inside it could be read by
anyone, who could then read the reports and fill the queue. So the app knows only `https://errors.hxpad.app.br/report`, a
Cloudflare Worker that takes nothing but a report, few a day from each address, and passes it to the queue. No report is kept there;
an address is counted by a hash that changes every day.

`worker.js` is the whole of it. To put a change on line, with Cloudflare's own tool and signed in to the maker's account:

    npx wrangler deploy
    npx wrangler secret put TOPIC      # only when the queue's name changes; never in this repository

A build made from this source has no address and sends nothing (`HXPAD_ERROR_RELAY`, set by `release.yml`).
