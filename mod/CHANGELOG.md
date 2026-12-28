# Changelog

## 0.2.0 - 2026-12-13

DonutItems is a client-side Fabric mod for DonutSMP. It reads the Auction House page you open and, while sharing is on,
sends the listings to the DonutItems website so prices stay current. It also shows price charts in game.
Works on Minecraft 1.21.11, 26.1.x, 26.2 and 26.3. Needs Fabric Loader and Fabric API.

### Added
- Reads the Auction House screen you open (title starts with "Auction", 54 slots) and sends the item, name and enchantments, count and price, plus seller and time left when the screen shows them.
- Understands the current price-only tooltip (`$ 7.7K`) and the older `Price:` / `Seller:` / `Time Left:` format.
- In-game menu: a home screen with the live status (connection, sharing, queued and sent listings, market size), Search items, Chart held item, Settings and About. Open it with `/donutitems` or the J key (rebindable under Controls > DonutItems).
- Item search: type a name (typos and wrong spaces are fine) and see live results with a preview: icon, lowest price, 24 hour change and a small chart. One click opens the full chart.
- Price chart: `/donutitems chart [item]`, from the search preview, or the item in your hand. Series: any stack, full stack, single item. Ranges: 24H, 7D, 30D.
- The chart has a header with the item and latest price, a price axis, a dashed latest-price line, a crosshair that shows the exact time and price where you point (or tap), an optional 20-point moving average (MA) and a strip with the lowest, highest and average price of the range.
- Live line at the bottom of the Auction House screen, for example "45 listings queued | 120 sent". Can be turned off in Settings ("Live line").
- Watchlist: press Watch in the search preview and optionally set an alert price (like 7.7K). Watched items show on the home screen, and you get a chat message when one drops to your price. Saved in `config/donutitems/watchlist.txt`.
- Commands: `/donutitems status`, `privacy`, `settings`, `dump`, `selftest`.
- Test mode (`devMode=true` in `config/donutitems/config.properties`): listings are written to `dryrun.log` and nothing is ever sent.

### Privacy
- Sharing and the leaderboard name are on by default. Both can be turned off in `/donutitems` > Settings. A one-time chat notice explains this on the first join.
- With sharing off nothing is sent. With the leaderboard name off, no name is sent.
- Your install is identified by a random id; the server stores only a hash of it. You can reset it in Settings.
- `/donutitems privacy` lists exactly what is sent.
- The mod only reads what the server already shows you. It never clicks, pages or types for you.

### Known limits
- Tested so far in single-player test mode. If the Auction House screen is not recognised on the live server, run `/donutitems dump` after closing it and report the result.
- Unofficial and not affiliated with DonutSMP, Mojang or Microsoft. Check the server's rules about client mods; use at your own risk.
