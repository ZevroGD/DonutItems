# DonutItems

A free, unofficial DonutSMP market dashboard. Static frontend, hosted free with GitHub Pages.

## Features
- Auction house catalogue, search, sorting and latest-snapshot listing prices (lowest observed unit price per item)
- Buy orders with delivery progress
- Per-item price history charts
- DonutSMP server history, collector status and snapshot freshness
- Public chat feed and keyword search
- API key input, visibility toggle, quota display, optional local-device persistence
- Responsive dark UI

## Run locally
Open `index.html` in a browser, or serve this directory with any static file server. No build step, package manager, backend, database or paid service is required.

## Deploy
In GitHub, open **Settings → Pages**, set **Build and deployment → Source** to **GitHub Actions**, and save. Then rerun the `Deploy DonutItems to GitHub Pages` workflow in the Actions tab. The workflow publishes the root directory.

## API and credentials
Uses the read-only public GET endpoints from [Donut API](https://donutapi.app/docs). A key is optional. Keys are sent only as an `Authorization: Bearer` request header to `https://api.donutapi.app`. The app never sends keys to its own server, never embeds a key in source, and never commits credentials. "Remember on this device" stores the key in browser localStorage; otherwise it is session-only. Clear key removes both.

The dashboard uses:
- `GET /v1/status`
- `GET /v1/ah/items`
- `GET /v1/orders`
- `GET /v1/history`
- `GET /v1/status/history`
- `GET /v1/chat`

The API is independent and unofficial. Data collection may be partial or delayed. A swept auction-house price is not necessarily the true market low; a `priced_at` item has been searched directly in-game.

## Free-tier note
Keyless access has a lower quota and 24-hour history. The dashboard refreshes market data every 5 minutes when a key is configured and every 20 minutes in keyless mode. The status endpoint is checked every 2 minutes and is not counted against the quota. Other datasets load when their page is opened or when you request them. Manual refreshes still use the API quota.

## Disclaimer
Not affiliated with, endorsed by, or sponsored by DonutSMP, Mojang or Microsoft. Minecraft is a trademark of Mojang.

## Cloudflare backend (initial setup)

The optional backend lives in `backend/`. The GitHub Pages frontend remains static and is not changed by this backend setup.

### Deploy the Worker

1. Open Cloudflare Dashboard → **Workers & Pages** → `donutitems-api` → **Edit code**.
2. Replace the starter Worker code with the complete contents of [`backend/worker.js`](./backend/worker.js).
3. Save and deploy.

The Worker expects the existing D1 binding to be named `DB`.

### Initialize D1

1. Open **Storage & databases → D1 SQL Database → donutitems-db → Console**.
2. Paste the complete contents of [`backend/schema.sql`](./backend/schema.sql).
3. Run the SQL.

### Verify read/write access

After deploying the Worker and running the SQL:

- Open `https://donutitems-api.parejekabs.workers.dev/api/health`. It should report `"database":"connected"`.
- Send a **POST** request to `https://donutitems-api.parejekabs.workers.dev/api/test` (for example with an API client). It writes one fixed diagnostic row, not arbitrary user data.
- Open `https://donutitems-api.parejekabs.workers.dev/api/test`. It should return `"stored":true` and `"value":"D1 read/write verified"`.

The initial Worker exposes only health and fixed diagnostic endpoints. It does not yet collect Donut API market data or receive the website's API keys. Those will be added in a later backend milestone.


## Backend and mod

- `backend/` is the Cloudflare Worker (D1 database). A cron run pulls the Donut API every few minutes, stores the raw
  snapshot, and builds hourly candles that are kept for 30 days. The site reads `/v1/ah/items`, `/v1/orders`,
  `/v1/status` and `/v1/history` from it, so visitors never need an API key. Deploys run from GitHub Actions
  (`CLOUDFLARE_API_TOKEN` and `CLOUDFLARE_ACCOUNT_ID` repo secrets; the Donut API key is a Worker secret named `DONUT_API_KEY`).
- `mod/` is the Fabric client mod (1.21.11, 26.1.x, 26.2, 26.3). It reads the Auction House screen the player opens and
  shares the listings with `POST /v1/ingest`. It is off until the player turns it on, never clicks or pages anything,
  and only runs on `donutsmp.net`. Mod data is stored separately (`/v1/seen`) and never replaces the collector's prices.
- Tests: `node --test backend/test/worker.test.mjs` for the Worker, JUnit for the mod's parser (run by CI).
- Releases: push a tag like `mod-v0.2.0` and CI attaches the built jars to a GitHub release.

### Testing the mod without DonutSMP

1. Install Fabric Loader, Fabric API and the mod jar, start the game once, then quit.
2. In `config/donutitems/config.properties` set `devMode=true`. In this mode nothing is ever sent anywhere, and the checks that
   reject hand-made chests (opened by a block click, not 54 slots) are skipped so a test chest works.
3. Start a singleplayer creative world and run `/donutitems`, sharing is ON by default, so just check it says ON.
4. Rename a chest to `Auction (Page 1)` in an anvil and place it (the real title looks like that). Fill it with test items, for example
   `/give @s minecraft:emerald[lore=["$ 3.2K"]] 64` (the real screen shows just the price like this; the older `Price:` / `Seller:` / `Time Left:` format is understood too).
5. Open the chest, then close it. `/donutitems status` says what the mod saw and why; after a few seconds
   `config/donutitems/dryrun.log` holds the exact JSON that would have been sent. `/donutitems selftest` pushes one
   fake listing through, and `/donutitems dump` (run after closing the chest) saves a text dump of the last screen.
6. `/donutitems chart emerald` works in any world and shows real price history from the Worker.

### Testing that a renamed chest is rejected

Add `devGuards=true` next to `devMode=true` in `config/donutitems/config.properties`. The checks that reject hand-made chests
(opened by a block click, not 54 slots) are then switched on even in test mode. Open your renamed `Auction (Page 1)` chest and
run `/donutitems status`: it should say the screen was opened by right-clicking a block and was ignored. Set `devGuards=false`
and the same chest is read again. Nothing is written to disk just by opening a chest: the mod keeps its notes in memory, and
only writes `dryrun.log` in test mode or a dump file when you run `/donutitems dump`.

### The menu

`/donutitems` opens a tabbed menu: **Overview** (connection, sharing, what the mod last saw, upload status, quick buttons),
**Chart** (type an item, use the one in your hand, or a quick pick), **Settings** (sharing, leaderboard name, reset your anonymous
ID), **Privacy** (exactly what is sent) and **About**. `/donutitems settings` jumps to the Settings tab. All the older
sub-commands still work.
