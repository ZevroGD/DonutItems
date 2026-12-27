# DonutItems

DonutItems is a community market tracker for DonutSMP. Its market data comes from Auction House listings shared by players using the DonutItems Fabric mod.

## What the site shows

- **Overview:** popular reported items, active listing totals, and the top contributors.
- **Market:** search and sort the current player-reported listings.
- **Price history:** reported price trends by item and stack size, plus recent reports for the selected item.
- **Leaders:** weekly and all-time totals for players who opted to show their names.

Reports are not a complete server-wide Auction House feed. Coverage depends on players sharing what they see, and reported listings can be delayed or incomplete.

## Data endpoints

The static site reads from the DonutItems Worker:

- `GET /v1/ah/items` — current market summary from active player reports
- `GET /v1/history?item=...` — hourly reported price history
- `GET /v1/contributors` — public contributor leaderboard and totals
- `GET /v1/seen?item=...` — recent reports for an item
- `POST /v1/ingest` — reports submitted by the mod

The site does not use Donut API market, server-status, orders, or chat endpoints.

## Run and deploy

Open `index.html` or serve the repository root with a static file server. GitHub Pages deployment is handled by the `pages.yml` workflow. The Cloudflare Worker and D1 schema are in `backend/`; Worker deployment is handled by `backend-deploy.yml`.

Run the Worker tests with:

```sh
node --test backend/test/worker.test.mjs
```

The Fabric mod is in `mod/`. Sharing is controlled in game; use `/donutitems privacy` to review what it sends.

## Disclaimer

DonutItems is an unofficial community project and is not affiliated with DonutSMP, Mojang, or Microsoft. Minecraft is a trademark of Mojang Studios.
