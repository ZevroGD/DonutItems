# DonutItems

A free, unofficial DonutSMP market dashboard. Static frontend, hosted free with GitHub Pages.

## Features
- Auction house catalogue, search, sorting, lowest known unit prices
- Buy orders with delivery progress
- Per-item price history charts
- DonutSMP server history, collector status and snapshot freshness
- Public chat feed and keyword search
- API key input, visibility toggle, quota display, optional local-device persistence
- Responsive dark UI

## Run locally
Open `index.html` in a browser, or serve this directory with any static file server. No build step, package manager, backend, database or paid service is required.

## Deploy
In GitHub, open **Settings → Pages**, choose **Deploy from a branch**, select `main` and `/ (root)`, then save. The included workflow can also publish the static site through GitHub Pages after Pages is configured for GitHub Actions.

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
Keyless access has a lower quota and 24-hour history. The app refreshes the overview every five minutes and loads other datasets only when their page is opened. Avoid repeatedly hammering refresh; API quotas are not decorative.

## Disclaimer
Not affiliated with, endorsed by, or sponsored by DonutSMP, Mojang or Microsoft. Minecraft is a trademark of Mojang.
