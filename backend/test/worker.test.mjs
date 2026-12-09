import test from "node:test";
import assert from "node:assert/strict";
import worker, { validateListing, hash53, buildPoints, snapshotAt } from "../worker.js";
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
  assert.equal(snapshotAt('{"items":[],"snapshot":{"at":1781000000000}}'), 1781000000000);
  const pts = buildPoints(4, [{ hour: 10, o: 5, h: 9, l: 5, c: 8, n: 3 }], 9, 11, null);
  assert.deepEqual(pts.map((p) => p.price), [4, 8, 8]);
});
