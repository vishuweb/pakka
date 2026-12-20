# Pakka relay

The dock posts fault alerts here. The relay pushes a fixed Hindi message to the child on Telegram, or on ntfy as a fallback, and serves a status page of open faults. The same code runs on Cloudflare Workers with D1, or on a laptop with Node and SQLite ("hall mode", for a venue without a SIM).

The relay never sends anything to the dock. Pakka is not an emergency service: call 112.

## What it keeps and sends

- **A home:** a label (`MAA`, `PAPA`, `NANI`, `NANA`, `DADI`, `DADA` or `GHAR`), never a name. It also holds SHA-256 hashes of the dock's token and the child's page token, the Telegram chat once linked, a random ntfy topic, and the fault types the parent allowed.
- **An alert:** its type, the dock's idempotency key, a night flag and when it arrived. It is deleted when resolved, together with its Telegram message.
- **Nothing else.** No names, phone numbers, voice, video, photos or free text. A body with a missing or extra field gets a 400. Requests are not logged.
- **Messages are fixed text.** Telegram gets a headline layout: **Maa ka AC jawab nahi de raha**, then *Pakka ko AC se jawab nahi mila.*, a night line when it happened at night, **Maa ko call karein.**, and the footer *Not an emergency service: call 112. Elderline 14567 (8 am–8 pm)*. The ntfy fallback gets the same facts on one line: *Pakka: AC jawab nahi de raha (raat mein). Maa ko call karein. Not an emergency service: call 112. Elderline 14567 (8 am–8 pm).* A closed alert is deleted, or after 48 h edited to *Yeh khabar band ho gayi.*
- **Times shown to the child are coarse:** abhi, aaj, raat mein, kal or pehle. A fault the dock held overnight is sent at 06:00 or later (later if the phone had no data), marked as having happened at night.
- **At most 10 alerts per home per hour.** More get a 429 and nothing is sent.
- **At most 30 new homes per hour, from everyone together.** More get a 429. No caller address is stored to count them.

## API

| Route | Auth | Result |
|---|---|---|
| `POST /v1/homes {label}` | none | `201 {homeId, deviceToken, linkCode, childUrl}`. The link code is single-use and lasts 24 h. `429` past 30 new homes in the last hour |
| `PUT /v1/homes/:id/consent {allowed: [types]}` | dock token | `204`. Open alerts of a type no longer allowed are removed |
| `DELETE /v1/homes/:id` | dock token | `204`. The home, its alerts and their messages are deleted |
| `POST /v1/alerts {type, key, night}` | dock token | `202 {id}`. A retry with the same key returns the same id. `403` for a type the parent didn't allow, `429` over the cap, `502` if the push failed (nothing is kept, so the dock retries) |
| `POST /v1/alerts/:id/resolve` | dock token | `204`, also when it is already gone |
| `GET /v1/alerts` | child token | `{open: [{type, label, when}]}` |
| `GET /c/:childToken` | the token in the link | The status page: no JavaScript, `no-store`, `no-referrer`, `noindex` |
| `POST /c/:childToken/handled/:id` | the token in the link | The child's "Ho gaya": deletes the fault |
| `POST /tg/:secret` | path secret and Telegram's secret header | Webhook: `/start <linkCode>` links the chat once |

Fault types: `AC_NOT_RESPONDING`, `TV_NOT_RESPONDING`, `POWER_RESTORE_FAILED` and `DOCK_UNPLUGGED`. They match the app's enum.

## Test

```
npm ci
npm test
npm run typecheck
```

The store tests run the same cases on the in-memory store, on SQLite, and through the D1 adapter. Nothing in the tests touches the network.

## Deploy on Cloudflare Workers

You need a Cloudflare account and a Telegram bot made with @BotFather.

1. `npx wrangler@4 login`
2. `npx wrangler@4 d1 create pakka-relay`, then paste the id it prints into `wrangler.toml`.
3. `npx wrangler@4 d1 execute pakka-relay --remote --file=schema.sql`
4. `npx wrangler@4 secret put TG_TOKEN` (the bot token) and `npx wrangler@4 secret put TG_SECRET` (a long random string of letters, digits, `_` and `-`).
5. `npx wrangler@4 deploy`
6. Point the bot at the Worker. Replace the three placeholders:
   ```
   curl -s "https://api.telegram.org/bot<TG_TOKEN>/setWebhook" -d "url=https://<worker-host>/tg/<TG_SECRET>" -d "secret_token=<TG_SECRET>"
   ```
   Then check it: `curl -s "https://api.telegram.org/bot<TG_TOKEN>/getWebhookInfo"` must show your Worker's `/tg/` address and no `last_error_message`. The smoke test below doesn't touch Telegram, so it passes even when the bot can't reach the relay.
7. `node scripts/smoke.mjs https://<worker-host>`. It registers a home, posts an alert, resolves it, deletes the home, and prints PASS or FAIL for each step.
8. Build the app with the address and the bot's name in `~/.gradle/gradle.properties`, never in the repo:
   ```
   pakka.relay.url=https://relay.example
   pakka.relay.bot=YourAlertsBot
   ```
   A build without them can take both under Settings › Developer › Alert server (in a release build, tap Version 7 times first). Then open Alerts and press Register. The child scans the QR and presses Start in Telegram.

`NTFY` is empty in `wrangler.toml`, so ntfy is off on Workers: on 19 Dec, calls from the Worker to ntfy.sh timed out, which failed every alert for a home with no Telegram chat. With ntfy off, such an alert still shows on the status page. Hall mode still uses ntfy when the laptop has internet.

## Hall mode (laptop)

```
npm ci
npm run hall
```

Or run `scripts/hall.ps1` (Windows) or `scripts/hall.sh`. It prints lines like `Relay URL for the dock: http://192.168.1.5:8787`.

1. In the app, turn alerts off if they are on, enter that URL under Settings › Developer › Alert server and press Save, then open Alerts and press Register. The app accepts plain `http://` only to a private LAN address.
2. On the same Wi-Fi, the child's phone opens the status page link the dock shows after Register. The page says "LAN mode" and refreshes every 10 s.
3. If the laptop has internet, ntfy is on too, and the page shows the topic to subscribe to. Telegram isn't used in hall mode, because the bot's webhook points at the hosted relay.

Windows may ask whether Node can use the network: allow it on private networks.

Settings: `PORT` (default 8787), `PAKKA_DB` (default `hall.db`), and `PAKKA_OFFLINE=1` to skip the internet check.
