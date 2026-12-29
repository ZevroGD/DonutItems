import test from "node:test";
import assert from "node:assert/strict";
import worker, { validateListing, hash53, buildPoints } from "../worker.js";
import { makeDb } from "./fake-d1.mjs";

const TOKEN_A = "a".repeat(64);
const TOKEN_B = "b".repeat(64);
const good = (over = {}) => ({ item: "minecraft:chainmail_boots", name: "Chainmail Boots", count: 1, price: 100, seller: ".Mythical6142", ttl: 86183, worth: 15, variant: "", ...over });

function ingestRequest(token, listings, extra = {}) {
  return new Request("https://x.test/v1/ingest", {
    method: "POST",
    headers: { authorization: "Bearer " + token, "content-type": "application/json" },
    body: JSON.stringify({ v: 1, mod: "0.2.0", mc: "26.3", listings, ...extra })
  });
}
const env = (db, over = {}) => ({ DB: db.DB, INGEST_MIN_GAP_SEC: "30", ...over });

test("validateListing accepts a real-looking listing and rejects junk", () => {
  const now = 1_000_000;
  const ok = validateListing(good(), now);
  assert.equal(ok.unit, 100);
  assert.equal(ok.endsAt, now + 86183 * 1000);
  for (const bad of [
    good({ item: "Minecraft Diamond" }), good({ price: 0 }), good({ price: 1.5 }), good({ price: 1e15 }),
    good({ count: 0 }), good({ count: 99999 }), good({ seller: "bad seller!" }), good({ ttl: -5 }), good({ worth: "x" }), null, "str"
  ]) assert.equal(validateListing(bad, now), null, JSON.stringify(bad));
});

test("hash53 is stable and distinguishes listings", () => {
  assert.equal(hash53("a|b|c"), hash53("a|b|c"));
  assert.notEqual(hash53("a|b|c"), hash53("a|b|d"));
  assert.equal(hash53("x").length, 14);
});

test("ingest stores listings, counts only new reports, and is idempotent per listing", async () => {
  const db = makeDb();
  const e = env(db);
  let res = await worker.fetch(ingestRequest(TOKEN_A, [good(), good({ seller: "Theromba", price: 250 })]), e);
  let body = await res.json();
  assert.equal(res.status, 200, JSON.stringify(body));
  assert.equal(body.accepted, 2);
  assert.equal(body.new, 2);
  assert.equal(db.raw.prepare("SELECT COUNT(*) c FROM listings_seen").get().c, 2);

  // same install again after the min gap: nothing new, so no leaderboard credit
  db.raw.prepare("UPDATE contributors SET last_batch = last_batch - 60000").run();
  res = await worker.fetch(ingestRequest(TOKEN_A, [good()]), e);
  body = await res.json();
  assert.equal(body.new, 0);
  assert.equal(db.raw.prepare("SELECT reports_total FROM contributors").get().reports_total, 2);
});

test("rate limit, bad tokens, bad payloads, kill switch", async () => {
  const db = makeDb();
  const e = env(db);
  assert.equal((await worker.fetch(ingestRequest(TOKEN_A, [good()]), e)).status, 200);
  const fast = await worker.fetch(ingestRequest(TOKEN_A, [good({ price: 7 })]), e);
  assert.equal(fast.status, 429);
  assert.ok(Number(fast.headers.get("retry-after")) >= 1);
  assert.equal((await worker.fetch(ingestRequest("short", [good()]), e)).status, 401);
  assert.equal((await worker.fetch(ingestRequest(TOKEN_B, []), e)).status, 400);
  assert.equal((await worker.fetch(ingestRequest(TOKEN_B, [good({ price: -1 })]), e)).status, 422);
  assert.equal((await worker.fetch(ingestRequest(TOKEN_B, [good()]), { ...e, INGEST_ENABLED: "0" })).status, 503);
  const huge = new Request("https://x.test/v1/ingest", { method: "POST", headers: { authorization: "Bearer " + TOKEN_B }, body: "x".repeat(50000) });
  assert.equal((await worker.fetch(huge, e)).status, 413);
});

test("daily cap and write budget stop a noisy install", async () => {
  const db = makeDb();
  let res = await worker.fetch(ingestRequest(TOKEN_A, [good(), good({ price: 101 }), good({ price: 102 })]), env(db, { INGEST_DAILY_CAP: "3" }));
  assert.equal((await res.json()).new, 3);
  db.raw.prepare("UPDATE contributors SET last_batch = 0").run();
  res = await worker.fetch(ingestRequest(TOKEN_A, [good({ price: 103 })]), env(db, { INGEST_DAILY_CAP: "3" }));
  assert.equal(res.status, 429);

  const db2 = makeDb();
  res = await worker.fetch(ingestRequest(TOKEN_A, [good()]), env(db2, { INGEST_DAILY_WRITE_BUDGET: "1" }));
  assert.equal(res.status, 200);
  db2.raw.prepare("UPDATE contributors SET last_batch = 0").run();
  res = await worker.fetch(ingestRequest(TOKEN_A, [good({ price: 5 })]), env(db2, { INGEST_DAILY_WRITE_BUDGET: "1" }));
  assert.equal(res.status, 503);
});

test("leaderboard: opt-in names only, first claim wins, weekly and all-time", async () => {
  const db = makeDb();
  const e = env(db);
  const a = await (await worker.fetch(ingestRequest(TOKEN_A, [good(), good({ price: 11 }), good({ price: 12 })], { public: true, name: "Steve_1" }), e)).json();
  assert.equal(a.name_status, "ok");
  // B tries to claim the same name (different case): stays anonymous
  const b = await (await worker.fetch(ingestRequest(TOKEN_B, [good({ seller: "other", price: 99 })], { public: true, name: "steve_1" }), e)).json();
  assert.equal(b.name_status, "taken");
  // an install that never opted in must not show up at all
  const c = await (await worker.fetch(ingestRequest("c".repeat(64), [good({ price: 5000 })]), e)).json();
  assert.equal(c.name_status, "private");

  for (const period of ["week", "all"]) {
    const res = await worker.fetch(new Request(`https://x.test/v1/contributors?period=${period}`), e);
    const data = await res.json();
    assert.deepEqual(data.leaders, [{ rank: 1, name: "Steve_1", reports: 3 }], period);
    assert.equal(data.totals.contributors, 3);
    assert.equal(data.totals.reports, 5);
  }
  // opting out clears the public name on the next batch
  db.raw.prepare("UPDATE contributors SET last_batch = 0").run();
  await worker.fetch(ingestRequest(TOKEN_A, [good({ price: 77 })], { public: false }), e);
  const after = await (await worker.fetch(new Request("https://x.test/v1/contributors?period=all"), e)).json();
  assert.deepEqual(after.leaders, []);
});

test("seen: cheapest first with reporter counts, expired listings hidden", async () => {
  const db = makeDb();
  const e = env(db);
  await worker.fetch(ingestRequest(TOKEN_A, [good({ price: 500 }), good({ price: 100, seller: "cheap" }), good({ price: 50, seller: "gone", ttl: 0 })]), e);
  db.raw.prepare("UPDATE contributors SET last_batch = 0").run();
  await worker.fetch(ingestRequest(TOKEN_B, [good({ price: 100, seller: "cheap" })]), e);
  const res = await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:chainmail_boots"), e);
  const data = await res.json();
  assert.deepEqual(data.listings.map((l) => [l.seller, l.reporters]), [["cheap", 2], [".Mythical6142", 1]]);
});

test("helpers still behave", () => {
  const pts = buildPoints(4, [{ hour: 10, o: 5, h: 9, l: 5, c: 8, n: 3 }], 9, 11, null);
  assert.deepEqual(pts.map((p) => p.price), [4, 8, 8]);
});

test("emerald case: a cheap single item no longer drags the full-stack price down", async () => {
  const db = makeDb();
  const e = env(db);
  const H = 3600000;
  const hourStart = (Math.floor(Date.now() / H) - 1) * H;      // last full hour
  const t = hourStart + 600000;
  const row = (k, count, price, seller) => db.raw.prepare(
    "INSERT INTO listings_seen (k,item,variant,name,count,price,unit,seller,worth,first_seen,last_seen,ends_at,stack_max) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)"
  ).run(k, "minecraft:emerald", "", "Emerald", count, price, price / count, seller, null, t, t + 1200000, null, 64);
  row("k1", 1, 40, "cheapo");          // 1 emerald at 40 each: the dip
  row("k2", 64, 3200, "stacker");      // full stack at 50 each
  row("k3", 10, 450, "midsize");       // bulk at 45 each
  for (const k of ["k1", "k2", "k3"]) db.raw.prepare("INSERT INTO listing_reports (k,id,at) VALUES (?,?,?)").run(k, "someone", t);

  globalThis.fetch = async () => { throw new Error("offline in tests"); };
  let pending;
  await worker.scheduled({ scheduledTime: hourStart + H + 120000 }, e, { waitUntil: (p) => { pending = p; } });
  await pending;

  const points = Object.fromEntries(db.raw.prepare("SELECT cls, low, n FROM stack_points WHERE item = 'minecraft:emerald'").all().map((r) => [r.cls, r]));
  assert.equal(points.single.low, 40);
  assert.equal(points.full.low, 50);
  assert.equal(points.bulk.low, 45);

  const res = await worker.fetch(new Request("https://x.test/v1/history?item=minecraft:emerald&series=full&hours=6"), e);
  const data = await res.json();
  assert.equal(data.series, "full");
  assert.equal(data.points[0].price, 50);
  assert.ok(!data.points.some((p) => p.price === 40), "single-item price must not leak into the full-stack series");

  const bad = await worker.fetch(new Request("https://x.test/v1/history?item=minecraft:emerald&series=nope"), e);
  assert.equal(bad.status, 400);

  db.raw.prepare("UPDATE listings_seen SET last_seen = ?").run(Date.now());   // seen again just now, so they count as active
  const seenRes = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:emerald"), e)).json();
  assert.deepEqual(Object.keys(seenRes.classes).sort(), ["bulk", "full", "single"]);
});

test("ingest accepts and stores the max stack size", async () => {
  const db = makeDb();
  const body = (max) => ingestRequest(TOKEN_A, [good({ item: "minecraft:emerald", count: 64, price: 3200, max })]);
  assert.equal((await worker.fetch(body(64), env(db))).status, 200);
  assert.equal(db.raw.prepare("SELECT stack_max FROM listings_seen").get().stack_max, 64);
  assert.equal((await worker.fetch(body(500), env(makeDb()))).status, 422);
});

test("price-only listings (no seller, no time left) are accepted and expire after 30 minutes unseen", async () => {
  const db = makeDb();
  const e = env(db);
  const priceOnly = { item: "minecraft:pale_oak_sign", name: "Pale Oak Sign", count: 1, max: 16, price: 7700 };
  const res = await worker.fetch(ingestRequest(TOKEN_A, [priceOnly, { ...priceOnly, price: 8100, count: 16 }]), e);
  const body = await res.json();
  assert.equal(res.status, 200, JSON.stringify(body));
  assert.equal(body.accepted, 2);
  assert.equal(db.raw.prepare("SELECT seller, ends_at FROM listings_seen LIMIT 1").get().seller, "");

  let seen = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:pale_oak_sign"), e)).json();
  assert.equal(seen.listings.length, 2, "fresh listings without an expiry are active");
  assert.equal(seen.classes.single.low, 7700);

  db.raw.prepare("UPDATE listings_seen SET last_seen = last_seen - 31 * 60000").run();   // not re-seen for 31 minutes
  seen = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:pale_oak_sign"), e)).json();
  assert.equal(seen.listings.length, 0, "stale listings without an expiry drop out");
  assert.deepEqual(seen.classes, {});

  assert.equal((await worker.fetch(ingestRequest(TOKEN_B, [{ ...priceOnly, seller: "bad seller!" }]), e)).status, 422, "a malformed seller is still rejected");
});

test("a far-too-cheap listing needs a second player before it counts; normal prices flow through", async () => {
  const db = makeDb();
  const e = env(db);
  const H = 3600000;
  // The item's recent normal price is 100 each.
  db.raw.prepare("INSERT INTO candles (item,hour,o,h,l,c,n) VALUES (?,?,?,?,?,?,?)")
    .run("minecraft:emerald", Math.floor(Date.now() / H) - 5, 100, 100, 100, 100, 3);

  const listing = (price, seller) => ({ item: "minecraft:emerald", name: "Emerald", count: 1, max: 64, price, seller });
  const send = (token, listings) => worker.fetch(ingestRequest(token, listings), e);
  const ungate = () => db.raw.prepare("UPDATE contributors SET last_batch = 0").run();

  assert.equal((await send(TOKEN_A, [listing(5, "faker"), listing(98, "honest")])).status, 200);
  const rows = Object.fromEntries(db.raw.prepare("SELECT seller, suspect FROM listings_seen").all().map((r) => [r.seller, r.suspect]));
  assert.deepEqual(rows, { faker: 1, honest: 0 }, "5 is far below 100, 98 is normal");

  let seen = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:emerald"), e)).json();
  assert.equal(seen.classes.single.low, 98, "the lone suspicious listing is hidden from the summary");
  assert.equal(seen.listings.find((l) => l.seller === "faker").suspect, true, "but the list still shows it, flagged");

  let hist = await (await worker.fetch(new Request("https://x.test/v1/history?item=minecraft:emerald&series=single&hours=6"), e)).json();
  assert.equal(hist.points.at(-1).price, 98, "the live point ignores the lone suspicious listing");

  // A second, different player reports the same cheap listing: now it is believed.
  ungate();
  await send(TOKEN_B, [listing(5, "faker")]);
  seen = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:emerald"), e)).json();
  assert.equal(seen.classes.single.low, 5);
  hist = await (await worker.fetch(new Request("https://x.test/v1/history?item=minecraft:emerald&series=single&hours=6"), e)).json();
  assert.equal(hist.points.at(-1).price, 5);
});

test("hourly stack history also skips uncorroborated suspicious listings", async () => {
  const db = makeDb();
  const e = env(db);
  const H = 3600000;
  db.raw.prepare("INSERT INTO candles (item,hour,o,h,l,c,n) VALUES (?,?,?,?,?,?,?)")
    .run("minecraft:emerald", Math.floor(Date.now() / H) - 5, 100, 100, 100, 100, 3);
  await worker.fetch(ingestRequest(TOKEN_A, [
    { item: "minecraft:emerald", name: "Emerald", count: 1, max: 64, price: 5 },
    { item: "minecraft:emerald", name: "Emerald", count: 1, max: 64, price: 99, seller: "ok" }
  ]), e);
  // move the sightings into the previous hour so the hourly rollup picks them up
  db.raw.prepare("UPDATE listings_seen SET first_seen = first_seen - 3600000, last_seen = last_seen - 3600000").run();
  db.raw.prepare("UPDATE listing_reports SET at = at - 3600000").run();
  globalThis.fetch = async () => { throw new Error("offline in tests"); };
  let pending;
  await worker.scheduled({ scheduledTime: Date.now() }, e, { waitUntil: (p) => { pending = p; } });
  await pending;
  const point = db.raw.prepare("SELECT low FROM stack_points WHERE item = 'minecraft:emerald' AND cls = 'single'").get();
  assert.equal(point.low, 99, "the lone 5 must not become the hour's low");
});

test("an outage longer than the retention window cannot wipe the newest snapshots", async () => {
  const db = makeDb();
  const e = env(db);
  const now = Date.UTC(2026, 11, 12, 12, 0, 0);               // 12:00 UTC, after the daily cleanup hour
  const H = 3600000;
  const body = (n) => JSON.stringify({ items: [], snapshot: { at: n } });
  for (const hoursAgo of [30, 25, 20, 19]) {
    const at = now - hoursAgo * H;
    db.raw.prepare("INSERT INTO raw_ah (at, polled_at, body) VALUES (?,?,?)").run(at, at, body(at));
  }
  let p; await worker.scheduled({ scheduledTime: now }, e, { waitUntil: (x) => { p = x; } }); await p;
  const kept = db.raw.prepare("SELECT at FROM raw_ah ORDER BY at").all().map((r) => (now - r.at) / H);
  assert.deepEqual(kept, [20, 19], "everything is older than 12 hours, but the newest two stay");
  assert.equal((await worker.fetch(new Request("https://x.test/v1/ah/items"), e)).status, 200);
});

test("with no snapshot at all, the market list is rebuilt from the price history and marked as such", async () => {
  const db = makeDb();
  const e = env(db);
  const hour = Math.floor(Date.now() / 3600000) - 30;
  const candle = db.raw.prepare("INSERT INTO candles (item,hour,o,h,l,c,n) VALUES (?,?,?,?,?,?,?)");
  candle.run("bone_meal", hour - 5, 100, 140, 90, 130, 140);      // an older candle for the same item
  candle.run("bone_meal", hour, 130, 135, 128, 134.38, 142);      // the newest one is the last known price
  candle.run("armor_stand", hour - 2, 430, 440, 420, 437.5, 99);

  let res = await worker.fetch(new Request("https://x.test/v1/ah/items"), e);
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("x-source"), "history");
  const data = await res.json();
  const byItem = Object.fromEntries(data.items.map((i) => [i.item, i]));
  assert.equal(byItem.bone_meal.lowest_unit_price, 134.38, "the newest candle wins");
  assert.equal(byItem.bone_meal.name, "Bone Meal");
  assert.equal(byItem.bone_meal.listings, 142);
  assert.equal(byItem.armor_stand.lowest_unit_price, 437.5);
  assert.equal(data.snapshot.source, "history");
  assert.equal(data.snapshot.at, hour * 3600000, "the timestamp is old, so the site shows its 'behind' banner");

  db.raw.prepare("DELETE FROM candles").run();                    // served from the cache the second time
  assert.equal((await worker.fetch(new Request("https://x.test/v1/ah/items"), e)).status, 200);

  const at = Date.now();                                          // a real snapshot always wins over the fallback
  db.raw.prepare("INSERT INTO raw_ah (at, polled_at, body) VALUES (?,?,?)").run(at, at, JSON.stringify({ items: [{ item: "x" }], snapshot: { at } }));
  res = await worker.fetch(new Request("https://x.test/v1/ah/items"), e);
  assert.equal(res.headers.get("x-source"), null);
  assert.equal((await res.json()).items[0].item, "x");

});

test("the market list is built from player reports: lowest unit price per item, same shape as before", async () => {
  const db = makeDb();
  const e = env(db);
  await worker.fetch(ingestRequest(TOKEN_A, [
    good({ price: 100 }),
    good({ seller: "Theromba", price: 250 }),
    good({ item: "minecraft:emerald", name: "Emerald", price: 40, seller: "Abc" })
  ]), e);
  let p; await worker.scheduled({ scheduledTime: Date.now() }, e, { waitUntil: (x) => { p = x; } }); await p;

  const res = await worker.fetch(new Request("https://x.test/v1/ah/items"), e);
  assert.equal(res.status, 200);
  const data = await res.json();
  const by = Object.fromEntries(data.items.map((i) => [i.item, i]));
  assert.equal(by["minecraft:chainmail_boots"].lowest_unit_price, 100);
  assert.equal(by["minecraft:chainmail_boots"].listings, 2);
  assert.equal(by["minecraft:chainmail_boots"].lowest_count, 1, "items on sale at the lowest price");
  assert.equal(by["minecraft:chainmail_boots"].lowest_listings, 1);
  const seen = await (await worker.fetch(new Request("https://x.test/v1/seen?item=minecraft:chainmail_boots"), e)).json();
  assert.deepEqual(seen.depth.map((d) => [d.unit_price, d.items, d.listings]), [[100, 1, 1], [250, 1, 1]], "price depth, cheapest first");
  assert.equal(by["minecraft:emerald"].lowest_unit_price, 40);
  assert.equal(data.snapshot.source, "players");
  const health = await (await worker.fetch(new Request("https://x.test/api/health"), e)).json();
  assert.match(health.polls.players.outcome, /^stored 2 items/);

  // no data source left to ask: the old routes are gone
  for (const path of ["/v1/orders", "/v1/status", "/v1/ah", "/v1/chat", "/v1/status/history"]) {
    assert.equal((await worker.fetch(new Request("https://x.test" + path), e)).status, 404, path);
  }
});

test("official sweep: off without a key; with one it walks the pages across runs, builds unit prices, and outranks player reports while fresh", async () => {
  const db = makeDb();
  const noKey = env(db);
  const run = async (e, when) => { let p; await worker.scheduled({ scheduledTime: when }, e, { waitUntil: (x) => { p = x; } }); await p; };
  const polls = async (e) => (await (await worker.fetch(new Request("https://x.test/api/health"), e)).json()).polls;
  const t0 = Date.now() - (Date.now() % 300000);

  globalThis.fetch = async () => { throw new Error("must not be called without a key"); };
  await run(noKey, t0);
  assert.match((await polls(noKey)).official.outcome, /no official API key/);

  const e = env(db, { OFFICIAL_API_KEY: "test-key", SWEEP_PAGES_PER_RUN: "2" });
  const page = (n) => JSON.stringify({ status: 200, result: n === 1
    ? [{ item: { id: "minecraft:diamond", count: 2 }, price: 500, seller: { name: "a" }, time_left: 100 }, { item: { id: "minecraft:diamond", count: 1 }, price: 300 }]
    : n === 2 ? [{ item: { id: "minecraft:emerald", count: 64 }, price: 6400 }]
    : n === 3 ? [{ item: { id: "minecraft:diamond", count: 64 }, price: 12800 }] : [] });
  const seen = [];
  globalThis.fetch = async (url, init) => {
    seen.push(String(url));
    assert.equal(init.headers.authorization, "Bearer test-key");
    return new Response(page(Number(String(url).split("/").pop())), { status: 200 });
  };
  await run(e, t0 + 300000);
  assert.match((await polls(e)).official.outcome, /^swept 2 pages, next is page 3/);
  await run(e, t0 + 600000);
  assert.match((await polls(e)).official.outcome, /^stored 2 items/);
  assert.deepEqual(seen.map((u) => u.split("/").pop()), ["1", "2", "3", "4"]);

  const data = await (await worker.fetch(new Request("https://x.test/v1/ah/items"), e)).json();
  const by = Object.fromEntries(data.items.map((i) => [i.item, i]));
  assert.equal(by["minecraft:diamond"].lowest_unit_price, 200, "the cheapest of 250 per 2, 300 per 1 and 200 per 64 stack");
  assert.equal(by["minecraft:diamond"].listings, 3);
  assert.equal(by["minecraft:diamond"].lowest_count, 64, "the 64-stack at 200 each is the lowest price");
  assert.equal(by["minecraft:diamond"].lowest_listings, 1);
  assert.equal(by["minecraft:emerald"].lowest_unit_price, 100);
  assert.equal(data.snapshot.source, "official");
  assert.equal(db.raw.prepare("SELECT COUNT(*) c FROM official_pages").get().c, 0, "pages are cleaned up after a sweep");

  await worker.fetch(ingestRequest(TOKEN_A, [good()]), e);
  await run(e, t0 + 900000);
  assert.match((await polls(e)).players.outcome, /official snapshot is fresher/);

  globalThis.fetch = async () => new Response("{}", { status: 401 });
  const e2 = env(db, { OFFICIAL_API_KEY: "bad" });
  await run(e2, t0 + 1200000);
  assert.match((await polls(e2)).official.outcome, /rejected the key/);
});
