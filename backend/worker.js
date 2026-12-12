// DonutItems API
//
// Cron: pulls the Donut API (AH + orders + status), stores the raw responses, and rolls them up into
// hourly candles. Reads: serves the stored data in the same shape as the Donut API, so the site only
// has to change its base URL.
//
// Free-plan rule that shapes everything: a Worker run gets 10 ms of CPU. So big JSON bodies are never
// parsed here. They are stored as text, and SQLite (json_each) does the heavy lifting inside D1.

const ALLOWED_ORIGINS = new Set(["https://zevrogd.github.io"]);
const DONUT = "https://api.donutapi.app/v1";
const HOUR_MS = 3600000;
const DAY_MS = 86400000;
const MAX_BODY_CHARS = 1900000; // D1 rows max out at 2 MB

// ---- hourly rollup (runs inside D1) -------------------------------------------------------------
// ?1 = start of the hour to build, in ms. Looks at snapshots from one hour before it (for the open
// price) up to the end of the hour. A candle is skipped when nothing moved, except one anchor per day.
const ROLLUP_SQL = `
INSERT OR REPLACE INTO candles (item, hour, o, h, l, c, n)
WITH pts AS (
  SELECT r.at AS at,
         json_extract(j.value, '$.item') AS item,
         json_extract(j.value, '$.lowest_unit_price') AS p,
         json_extract(j.value, '$.listings') AS n
  FROM raw_ah r, json_each(r.body, '$.items') AS j
  WHERE r.at >= ?1 - 3600000 AND r.at < ?1 + 3600000
),
valid AS (SELECT at, item, p, n FROM pts WHERE item IS NOT NULL AND p IS NOT NULL AND p > 0),
prev AS (
  SELECT item, p FROM (
    SELECT item, p, ROW_NUMBER() OVER (PARTITION BY item ORDER BY at DESC) AS rn
    FROM valid WHERE at < ?1
  ) WHERE rn = 1
),
ranked AS (
  SELECT item, p, n,
         ROW_NUMBER() OVER (PARTITION BY item ORDER BY at ASC) AS rf,
         ROW_NUMBER() OVER (PARTITION BY item ORDER BY at DESC) AS rl
  FROM valid WHERE at >= ?1
),
agg AS (
  SELECT item,
         MAX(p) AS hi,
         MIN(p) AS lo,
         MAX(CASE WHEN rf = 1 THEN p END) AS first_p,
         MAX(CASE WHEN rl = 1 THEN p END) AS close_p,
         MAX(CASE WHEN rl = 1 THEN n END) AS n
  FROM ranked GROUP BY item
),
built AS (
  SELECT agg.item AS item,
         ?1 / 3600000 AS hour,
         COALESCE(prev.p, agg.first_p) AS o,
         MAX(agg.hi, COALESCE(prev.p, agg.first_p)) AS h,
         MIN(agg.lo, COALESCE(prev.p, agg.first_p)) AS l,
         agg.close_p AS c,
         agg.n AS n
  FROM agg LEFT JOIN prev ON prev.item = agg.item
)
SELECT item, hour, o, h, l, c, n FROM built
WHERE NOT (o = h AND l = o AND c = o AND (hour % 24) <> 0)
`;

// ---- mod ingest ---------------------------------------------------------------------------------
const INGEST_MAX_BYTES = 40000;
const INGEST_MAX_LISTINGS = 60;
const ITEM_RE = /^[a-z0-9_.-]+(:[a-z0-9_.\/-]+)?$/;
const SELLER_RE = /^[.A-Za-z0-9_]{1,24}$/;
const NAME_RE = /^[A-Za-z0-9_]{3,16}$/;
const TOKEN_RE = /^[0-9a-f]{64}$/;

const SQL_UPSERT_LISTING = `
INSERT INTO listings_seen (k, item, variant, name, count, price, unit, seller, worth, first_seen, last_seen, ends_at, stack_max, suspect)
VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?10, ?11, ?12, ?13)
ON CONFLICT(k) DO UPDATE SET last_seen = excluded.last_seen, ends_at = excluded.ends_at
WHERE listings_seen.last_seen < excluded.last_seen - 600000`;
// Stack class of a listing: one item, a full stack of its kind, or something in between.
const CLASS_SQL = "(CASE WHEN count = 1 THEN 'single' WHEN stack_max > 1 AND count >= stack_max THEN 'full' ELSE 'bulk' END)";
const STACK_CLASSES = new Set(["single", "full", "bulk"]);
// Listings without a known expiry (the current screen shows no time left) count as active for 30 minutes after last seen.
const ACTIVE_SQL = "((ends_at IS NOT NULL AND ends_at > ?NOW) OR (ends_at IS NULL AND last_seen > ?NOW - 1800000))";
// ?1 = hour start in ms, ?2 = how many different players must have reported a listing for it to count.
const STACK_ROLLUP_SQL = `
INSERT OR REPLACE INTO stack_points (item, hour, cls, low, n)
SELECT item, ?1 / 3600000, ${CLASS_SQL} AS cls, MIN(unit), COUNT(*)
FROM listings_seen
WHERE first_seen < ?1 + 3600000 AND last_seen >= ?1
  AND (SELECT COUNT(*) FROM listing_reports r WHERE r.k = listings_seen.k) >= CASE WHEN suspect = 1 THEN MAX(?2, 2) ELSE ?2 END
GROUP BY item, cls`;
const SQL_INSERT_REPORT = "INSERT OR IGNORE INTO listing_reports (k, id, at) VALUES (?1, ?2, ?3)";
const SQL_UPSERT_CONTRIBUTOR = `
INSERT INTO contributors (id, name, name_lc, public, first_seen, last_seen, last_batch, mc, mod_ver, reports_total)
VALUES (?1, ?2, ?3, ?4, ?5, ?5, ?5, ?6, ?7, ?8)
ON CONFLICT(id) DO UPDATE SET
  name = excluded.name, name_lc = excluded.name_lc, public = excluded.public,
  last_seen = excluded.last_seen, last_batch = excluded.last_batch,
  mc = excluded.mc, mod_ver = excluded.mod_ver,
  reports_total = contributors.reports_total + excluded.reports_total`;
const SQL_UPSERT_DAILY = `
INSERT INTO contrib_daily (id, day, reports) VALUES (?1, ?2, ?3)
ON CONFLICT(id, day) DO UPDATE SET reports = contrib_daily.reports + excluded.reports`;
const SQL_BUMP_BUDGET = `
INSERT INTO app_meta (key, value, updated_at) VALUES (?1, ?2, ?3)
ON CONFLICT(key) DO UPDATE SET
  value = CAST(CAST(app_meta.value AS INTEGER) + CAST(excluded.value AS INTEGER) AS TEXT),
  updated_at = excluded.updated_at`;

export default {
  async fetch(request, env) {
    const url = new URL(request.url);
    const origin = request.headers.get("Origin") || "";

    if (request.method === "OPTIONS") {
      if (!ALLOWED_ORIGINS.has(origin)) return new Response(null, { status: 403 });
      return new Response(null, {
        status: 204,
        headers: {
          "access-control-allow-origin": origin,
          "access-control-allow-methods": "GET, OPTIONS",
          "access-control-allow-headers": "content-type",
          "access-control-max-age": "86400",
          vary: "Origin"
        }
      });
    }
    if (request.method === "POST" && url.pathname === "/v1/ingest") {
      try {
        return await ingest(request, env);
      } catch (error) {
        console.error("ingest failed", error && error.message);
        return json({ error: "Internal error" }, 500);
      }
    }
    if (request.method !== "GET" && request.method !== "HEAD") {
      return json({ error: "Method not allowed" }, 405, origin);
    }

    try {
      switch (url.pathname) {
        case "/":
          return json({
            name: "DonutItems API",
            status: "online",
            endpoints: ["/api/health", "/v1/ah/items", "/v1/ah", "/v1/chat", "/v1/status/history", "/v1/orders", "/v1/status", "/v1/history", "/v1/contributors", "/v1/seen", "POST /v1/ingest"]
          }, 200, origin);
        case "/api/health":
          return await health(env, origin);
        case "/v1/ah/items":
          return await latestBody(env, "raw_ah", origin);
        case "/v1/orders":
          return await latestBody(env, "raw_orders", origin);
        case "/v1/status":
          return await storedStatus(env, origin);
        case "/v1/history":
          return await history(env, url, origin);
        case "/v1/ah":
        case "/v1/status/history":
        case "/v1/chat":
          return await proxy(env, url, origin);
        case "/v1/contributors":
          return await contributors(env, url, origin);
        case "/v1/seen":
          return await seen(env, url, origin);
        default:
          return json({ error: "Not found" }, 404, origin);
      }
    } catch (error) {
      console.error("request failed", url.pathname, error && error.message);
      return json({ error: "Internal error" }, 500, origin);
    }
  },

  async scheduled(event, env, ctx) {
    ctx.waitUntil(runCron(env, event.scheduledTime));
  }
};

// ---- responses ----------------------------------------------------------------------------------

function baseHeaders(origin, extra) {
  const headers = { "content-type": "application/json; charset=utf-8", ...extra };
  if (origin && ALLOWED_ORIGINS.has(origin)) {
    headers["access-control-allow-origin"] = origin;
    headers.vary = "Origin";
  }
  return headers;
}

function json(data, status = 200, origin = "", cache = "no-store") {
  return new Response(JSON.stringify(data), { status, headers: baseHeaders(origin, { "cache-control": cache }) });
}

function rawJson(text, origin, extra = {}) {
  return new Response(text, {
    status: 200,
    headers: baseHeaders(origin, { "cache-control": "public, max-age=30", ...extra })
  });
}

async function health(env, origin) {
  const row = await env.DB.prepare(
    "SELECT (SELECT MAX(at) FROM raw_ah) AS ah_at, (SELECT MAX(at) FROM raw_orders) AS orders_at, " +
    "(SELECT COUNT(*) FROM raw_ah) AS ah_snapshots, (SELECT value FROM app_meta WHERE key = 'quota') AS quota"
  ).first();
  let quota = null;
  try { quota = row && row.quota ? JSON.parse(row.quota) : null; } catch { /* ignore */ }
  const pollRows = await env.DB.prepare("SELECT key, value FROM app_meta WHERE key LIKE 'poll_%'").all();
  const polls = {};
  for (const r of pollRows.results) {
    try { polls[r.key.slice(5)] = JSON.parse(r.value); } catch { polls[r.key.slice(5)] = r.value; }
  }
  return json({
    status: "ok",
    database: "connected",
    timestamp: new Date().toISOString(),
    keyed: Boolean(env.DONUT_API_KEY),
    ah_snapshot_at: row ? row.ah_at : null,
    orders_snapshot_at: row ? row.orders_at : null,
    ah_snapshots_kept: row ? row.ah_snapshots : 0,
    polls,
    quota
  }, 200, origin);
}

async function latestBody(env, table, origin) {
  const row = await env.DB.prepare(`SELECT at, body FROM ${table} ORDER BY at DESC LIMIT 1`).first();
  if (!row) return table === "raw_ah" ? await historyFallback(env, origin) : json({ error: "No data collected yet" }, 503, origin);
  return rawJson(row.body, origin, { "x-snapshot-at": String(row.at) });
}

function prettyName(id) {
  return id.replace(/^minecraft:/, "").split("_").map((w) => (w ? w[0].toUpperCase() + w.slice(1) : w)).join(" ");
}

// Safety net: with no raw snapshot (for example after a long outage of the source), show the last known price of every
// item from the hourly history. It is marked as coming from history, and its timestamp is old, so the site says it is behind.
// The result is cached for an hour because building it reads the whole candle table.
async function historyFallback(env, origin) {
  const now = Date.now();
  const cached = await env.DB.prepare("SELECT at, body FROM proxy_cache WHERE k = 'fallback:ah'").first();
  if (cached && now - cached.at < HOUR_MS) return rawJson(cached.body, origin, { "x-source": "history" });
  const rows = await env.DB.prepare(
    "SELECT c.item AS item, c.c AS price, c.n AS n, c.hour AS hour FROM candles c JOIN " +
    "(SELECT item, MAX(hour) AS h FROM candles GROUP BY item) m ON m.item = c.item AND m.h = c.hour"
  ).all();
  if (rows.results.length === 0) return json({ error: "No data collected yet" }, 503, origin);
  let newest = 0;
  const items = rows.results.map((r) => {
    if (r.hour > newest) newest = r.hour;
    return { item: r.item, name: prettyName(r.item), lowest_unit_price: r.price, listings: r.n, total_count: null, priced_at: null };
  });
  const body = JSON.stringify({ items, snapshot: { at: newest * HOUR_MS, source: "history", complete: false } });
  await env.DB.prepare("INSERT OR REPLACE INTO proxy_cache (k, at, body) VALUES ('fallback:ah', ?1, ?2)").bind(now, body).run();
  return rawJson(body, origin, { "x-source": "history" });
}

async function storedStatus(env, origin) {
  const row = await env.DB.prepare("SELECT value FROM app_meta WHERE key = 'status'").first();
  if (!row) return json({ error: "No status collected yet" }, 503, origin);
  return rawJson(row.value, origin);
}

async function history(env, url, origin) {
  const item = url.searchParams.get("item") || "";
  if (!item || item.length > 100) return json({ error: "item is required" }, 400, origin);
  const type = url.searchParams.get("type") || "ah";
  const hours = Math.min(720, Math.max(1, parseInt(url.searchParams.get("hours") || "24", 10) || 24));
  if (type !== "ah") return json({ item, type, hours, points: [], note: "Only auction house history is stored." }, 200, origin, "public, max-age=60");
  const series = url.searchParams.get("series") || "api";
  if (series !== "api") {
    if (!STACK_CLASSES.has(series)) return json({ error: "series must be api, single, full or bulk" }, 400, origin);
    return await stackHistory(env, item, series, hours, origin);
  }

  const nowHour = Math.floor(Date.now() / HOUR_MS);
  const startHour = nowHour - hours + 1;
  const [seed, rows, live] = await env.DB.batch([
    env.DB.prepare("SELECT c FROM candles WHERE item = ?1 AND hour < ?2 ORDER BY hour DESC LIMIT 1").bind(item, startHour),
    env.DB.prepare("SELECT hour, o, h, l, c, n FROM candles WHERE item = ?1 AND hour >= ?2 ORDER BY hour").bind(item, startHour),
    env.DB.prepare(
      "SELECT r.at AS at, json_extract(j.value, '$.lowest_unit_price') AS p, json_extract(j.value, '$.listings') AS n " +
      "FROM raw_ah r, json_each(r.body, '$.items') AS j " +
      "WHERE r.at = (SELECT MAX(at) FROM raw_ah) AND json_extract(j.value, '$.item') = ?1 LIMIT 1"
    ).bind(item)
  ]);

  const points = buildPoints(
    seed.results[0] ? seed.results[0].c : null,
    rows.results,
    startHour,
    nowHour,
    live.results[0] || null
  );
  return json({ item, type, hours, points, source: "worker" }, 200, origin, "public, max-age=60");
}

// Price history built from mod reports for one stack class. Only real data points, nothing carried forward,
// because mod coverage is patchy and a flat line would pretend we know more than we do.
async function stackHistory(env, item, cls, hours, origin) {
  const now = Date.now();
  const nowHour = Math.floor(now / HOUR_MS);
  const minReporters = intVar(env.STACK_MIN_REPORTERS, 1);
  const [rows, live] = await env.DB.batch([
    env.DB.prepare("SELECT hour, low, n FROM stack_points WHERE item = ?1 AND cls = ?2 AND hour >= ?3 ORDER BY hour")
      .bind(item, cls, nowHour - hours + 1),
    env.DB.prepare(
      `SELECT MIN(unit) AS low, COUNT(*) AS n FROM listings_seen WHERE item = ?1 AND ${CLASS_SQL} = ?2 ` +
      `AND last_seen > ?3 AND ${ACTIVE_SQL.replaceAll("?NOW", "?4")} ` +
      "AND (SELECT COUNT(*) FROM listing_reports r WHERE r.k = listings_seen.k) >= CASE WHEN suspect = 1 THEN MAX(?5, 2) ELSE ?5 END"
    ).bind(item, cls, now - 3 * HOUR_MS, now, minReporters)
  ]);
  const points = rows.results.map((r) => ({ at: r.hour * HOUR_MS, price: r.low, n: r.n }));
  const current = live.results[0];
  if (current && current.low != null) points.push({ at: now, price: current.low, n: current.n });
  return json({ item, type: "ah", hours, series: cls, points, source: "contributors" }, 200, origin, "public, max-age=60");
}

// Pure, so it can be tested on its own. `rows` are stored candles; gaps carry the previous close.
export function buildPoints(seedClose, rows, startHour, nowHour, live) {
  const byHour = new Map(rows.map((r) => [r.hour, r]));
  const points = [];
  let prev = seedClose;
  for (let hr = startHour; hr <= nowHour; hr++) {
    const r = byHour.get(hr);
    if (r) {
      prev = r.c;
      points.push({ at: hr * HOUR_MS, price: r.c, o: r.o, h: r.h, l: r.l, c: r.c, n: r.n });
    } else if (prev != null) {
      points.push({ at: hr * HOUR_MS, price: prev, o: prev, h: prev, l: prev, c: prev, n: null });
    }
  }
  if (live && live.p != null && live.p > 0) {
    const point = { at: live.at, price: live.p, o: live.p, h: live.p, l: live.p, c: live.p, n: live.n };
    const last = points[points.length - 1];
    if (last && last.at === nowHour * HOUR_MS && !byHour.has(nowHour)) points[points.length - 1] = point;
    else points.push(point);
  }
  return points;
}

// ---- ingest endpoint ----------------------------------------------------------------------------

// 53-bit string hash. Fast and sync, which matters under the 10 ms CPU limit; collisions are ~1 in 9e15.
export function hash53(str, seed = 0) {
  let h1 = 0xdeadbeef ^ seed, h2 = 0x41c6ce57 ^ seed;
  for (let i = 0; i < str.length; i++) {
    const ch = str.charCodeAt(i);
    h1 = Math.imul(h1 ^ ch, 2654435761);
    h2 = Math.imul(h2 ^ ch, 1597334677);
  }
  h1 = Math.imul(h1 ^ (h1 >>> 16), 2246822507) ^ Math.imul(h2 ^ (h2 >>> 13), 3266489909);
  h2 = Math.imul(h2 ^ (h2 >>> 16), 2246822507) ^ Math.imul(h1 ^ (h1 >>> 13), 3266489909);
  return (4294967296 * (2097151 & h2) + (h1 >>> 0)).toString(16).padStart(14, "0");
}

function clean(value, max) {
  if (typeof value !== "string") return "";
  return value.replace(/[\u0000-\u001f\u007f]/g, "").trim().slice(0, max);
}

function intIn(value, min, max) {
  return Number.isSafeInteger(value) && value >= min && value <= max ? value : null;
}

// Returns a normalised listing, or null when anything is off. Nothing from the client is trusted.
export function validateListing(x, now) {
  if (!x || typeof x !== "object") return null;
  const item = clean(x.item, 80);
  if (!item || !ITEM_RE.test(item)) return null;
  // The current Auction screen does not show the seller, so an empty seller is fine.
  const seller = x.seller == null ? "" : clean(x.seller, 24);
  if (seller && !SELLER_RE.test(seller)) return null;
  const count = intIn(x.count, 1, 2304);
  const price = intIn(x.price, 1, 1e13);
  if (count == null || price == null) return null;
  const ttl = x.ttl == null ? null : intIn(x.ttl, 0, 7 * 86400);
  if (x.ttl != null && ttl == null) return null;
  const worth = x.worth == null ? null : intIn(x.worth, 0, 1e13);
  if (x.worth != null && worth == null) return null;
  const stackMax = x.max == null ? 1 : intIn(x.max, 1, 99);
  if (stackMax == null) return null;
  const variant = clean(x.variant, 200);
  return {
    item, seller, count, price, worth, variant, stackMax,
    name: clean(x.name, 80),
    unit: price / count,
    endsAt: ttl == null ? null : now + ttl * 1000,
    k: hash53(`${item}|${variant}|${seller.toLowerCase()}|${price}|${count}`)
  };
}

async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

function ingestJson(data, status, retryAfter) {
  const headers = { "content-type": "application/json; charset=utf-8", "cache-control": "no-store" };
  if (retryAfter) headers["retry-after"] = String(Math.ceil(retryAfter));
  return new Response(JSON.stringify(data), { status, headers });
}

async function ingest(request, env) {
  if (env.INGEST_ENABLED === "0") return ingestJson({ error: "Ingest is paused", retry_after: 3600 }, 503, 3600);

  const auth = request.headers.get("authorization") || "";
  const token = auth.startsWith("Bearer ") ? auth.slice(7).trim() : "";
  if (!TOKEN_RE.test(token)) return ingestJson({ error: "Missing or malformed token" }, 401);

  const declared = Number(request.headers.get("content-length") || 0);
  if (declared > INGEST_MAX_BYTES) return ingestJson({ error: "Payload too large" }, 413);
  const text = await request.text();
  if (text.length > INGEST_MAX_BYTES) return ingestJson({ error: "Payload too large" }, 413);

  let payload;
  try { payload = JSON.parse(text); } catch { return ingestJson({ error: "Invalid JSON" }, 400); }
  if (!payload || payload.v !== 1 || !Array.isArray(payload.listings)) return ingestJson({ error: "Unsupported payload" }, 400);
  if (payload.listings.length === 0 || payload.listings.length > INGEST_MAX_LISTINGS) {
    return ingestJson({ error: `Send 1 to ${INGEST_MAX_LISTINGS} listings per batch` }, 400);
  }

  const now = Date.now();
  const day = Math.floor(now / DAY_MS);
  const listings = [];
  let rejected = 0;
  const seenKeys = new Set();
  for (const raw of payload.listings) {
    const listing = validateListing(raw, now);
    if (!listing) { rejected++; continue; }
    if (seenKeys.has(listing.k)) continue;
    seenKeys.add(listing.k);
    listings.push(listing);
  }
  if (listings.length === 0) return ingestJson({ error: "No valid listings", rejected }, 422);

  const id = await sha256Hex(token);
  const mc = clean(payload.mc, 20);
  const modVer = clean(payload.mod, 20);
  const wantsName = payload.public === true && NAME_RE.test(clean(payload.name, 16));
  const wantedName = wantsName ? clean(payload.name, 16) : null;

  const minGap = intVar(env.INGEST_MIN_GAP_SEC, 30) * 1000;
  const dailyCap = intVar(env.INGEST_DAILY_CAP, 3000);
  const budget = intVar(env.INGEST_DAILY_WRITE_BUDGET, 30000);
  const nextSend = intVar(env.INGEST_NEXT_SEND_SEC, 60);
  const budgetKey = "ingest_writes_" + day;

  const [contribRes, dailyRes, budgetRes, nameRes] = await env.DB.batch([
    env.DB.prepare("SELECT banned, last_batch FROM contributors WHERE id = ?1").bind(id),
    env.DB.prepare("SELECT reports FROM contrib_daily WHERE id = ?1 AND day = ?2").bind(id, day),
    env.DB.prepare("SELECT value FROM app_meta WHERE key = ?1").bind(budgetKey),
    env.DB.prepare("SELECT id FROM contributors WHERE name_lc = ?1").bind(wantedName ? wantedName.toLowerCase() : "")
  ]);
  const known = contribRes.results[0];
  if (known && known.banned) return ingestJson({ error: "Not accepted" }, 403);
  if (known && now - known.last_batch < minGap) {
    const wait = (minGap - (now - known.last_batch)) / 1000;
    return ingestJson({ error: "Too fast", retry_after: Math.ceil(wait), next_send_after: nextSend }, 429, wait);
  }
  const todayReports = dailyRes.results[0] ? dailyRes.results[0].reports : 0;
  if (todayReports >= dailyCap) {
    const wait = (day + 1) * DAY_MS - now;
    return ingestJson({ error: "Daily limit reached", retry_after: Math.ceil(wait / 1000), next_send_after: 3600 }, 429, wait / 1000);
  }
  const used = budgetRes.results[0] ? Number(budgetRes.results[0].value) || 0 : 0;
  if (used >= budget) {
    const wait = (day + 1) * DAY_MS - now;
    return ingestJson({ error: "Server is at capacity for today", retry_after: Math.ceil(wait / 1000), next_send_after: 3600 }, 503, wait / 1000);
  }

  // A name already claimed by somebody else stays theirs; this install just appears anonymously.
  const nameTaken = wantedName && nameRes.results[0] && nameRes.results[0].id !== id;
  const finalName = wantedName && !nameTaken ? wantedName : null;

  // Flag listings far below the item's last known normal price (from the hourly history).
  const baselines = await baselineLookup(env, [...new Set(listings.map((l) => l.item))]);
  const ratio = Number(env.SUSPECT_RATIO) > 0 ? Number(env.SUSPECT_RATIO) : 0.5;
  for (const l of listings) {
    const base = baselines.get(l.item);
    l.suspect = base > 0 && l.unit < base * ratio ? 1 : 0;
  }

  // Phase 1: listings and "who saw it". New (listing, contributor) pairs are what the leaderboard counts.
  const statements = [];
  for (const l of listings) {
    statements.push(env.DB.prepare(SQL_UPSERT_LISTING).bind(l.k, l.item, l.variant, l.name, l.count, l.price, l.unit, l.seller, l.worth, now, l.endsAt, l.stackMax, l.suspect));
    statements.push(env.DB.prepare(SQL_INSERT_REPORT).bind(l.k, id, now));
  }
  let fresh = 0;
  for (let i = 0; i < statements.length; i += 50) {
    const results = await env.DB.batch(statements.slice(i, i + 50));
    results.forEach((res, index) => {
      if ((i + index) % 2 === 1) fresh += (res.meta && res.meta.changes) || 0;
    });
  }
  fresh = Math.min(fresh, Math.max(0, dailyCap - todayReports));

  // Phase 2: bookkeeping.
  await env.DB.batch([
    env.DB.prepare(SQL_UPSERT_CONTRIBUTOR).bind(id, finalName, finalName ? finalName.toLowerCase() : null, finalName ? 1 : 0, now, mc, modVer, fresh),
    env.DB.prepare(SQL_UPSERT_DAILY).bind(id, day, fresh),
    env.DB.prepare(SQL_BUMP_BUDGET).bind(budgetKey, String(listings.length * 3 + fresh + 3), new Date(now).toISOString())
  ]);

  return ingestJson({
    ok: true,
    accepted: listings.length,
    rejected,
    new: fresh,
    next_send_after: nextSend,
    name_status: wantsName ? (nameTaken ? "taken" : "ok") : "private"
  }, 200);
}

// Last known hourly close per item. Flat hours are not stored, so the newest row is still the current price.
async function baselineLookup(env, items) {
  const out = new Map();
  if (items.length === 0) return out;
  const marks = items.map((_, i) => "?" + (i + 1)).join(",");
  const rows = await env.DB.prepare(
    "SELECT c.item AS item, c.c AS base FROM candles c JOIN " +
    `(SELECT item, MAX(hour) AS h FROM candles WHERE item IN (${marks}) GROUP BY item) m ON m.item = c.item AND m.h = c.hour`
  ).bind(...items).all();
  for (const row of rows.results) out.set(row.item, row.base);
  return out;
}

async function contributors(env, url, origin) {
  const period = url.searchParams.get("period") === "all" ? "all" : "week";
  const limit = Math.min(100, Math.max(1, parseInt(url.searchParams.get("limit") || "25", 10) || 25));
  const now = Date.now();
  const day = Math.floor(now / DAY_MS);
  const leadersQuery = period === "all"
    ? env.DB.prepare(
        "SELECT name, reports_total AS reports FROM contributors WHERE public = 1 AND name IS NOT NULL AND banned = 0 " +
        "AND reports_total > 0 ORDER BY reports_total DESC, first_seen ASC LIMIT ?1"
      ).bind(limit)
    : env.DB.prepare(
        "SELECT c.name AS name, SUM(d.reports) AS reports FROM contrib_daily d JOIN contributors c ON c.id = d.id " +
        "WHERE d.day >= ?1 AND c.public = 1 AND c.name IS NOT NULL AND c.banned = 0 " +
        "GROUP BY c.id ORDER BY reports DESC, c.first_seen ASC LIMIT ?2"
      ).bind(day - 6, limit);
  const [leaders, totals] = await env.DB.batch([
    leadersQuery,
    env.DB.prepare(
      "SELECT COUNT(*) AS contributors, COALESCE(SUM(reports_total), 0) AS reports, " +
      "COALESCE(SUM(CASE WHEN last_seen > ?1 THEN 1 ELSE 0 END), 0) AS active_24h FROM contributors WHERE banned = 0"
    ).bind(now - DAY_MS)
  ]);
  return json({
    period,
    leaders: leaders.results.map((row, i) => ({ rank: i + 1, name: row.name, reports: row.reports })),
    totals: totals.results[0] || { contributors: 0, reports: 0, active_24h: 0 }
  }, 200, origin, "public, max-age=120");
}

// Listings reported by mod users in the last 3 hours, cheapest first. `reporters` >= 2 means corroborated.
async function seen(env, url, origin) {
  const item = url.searchParams.get("item") || "";
  if (!item || item.length > 80) return json({ error: "item is required" }, 400, origin);
  const limit = Math.min(100, Math.max(1, parseInt(url.searchParams.get("limit") || "45", 10) || 45));
  const now = Date.now();
  const rows = await env.DB.prepare(
    "SELECT l.variant, l.name, l.count, l.price, l.unit, l.seller, l.last_seen, l.suspect, " +
    "(SELECT COUNT(*) FROM listing_reports r WHERE r.k = l.k) AS reporters " +
    `FROM listings_seen l WHERE l.item = ?1 AND l.last_seen > ?2 AND ${ACTIVE_SQL.replaceAll("ends_at", "l.ends_at").replaceAll("last_seen", "l.last_seen").replaceAll("?NOW", "?3")} ` +
    "ORDER BY l.unit ASC LIMIT ?4"
  ).bind(item, now - 3 * HOUR_MS, now, limit).all();
  const summary = await env.DB.prepare(
    `SELECT ${CLASS_SQL} AS cls, MIN(unit) AS low, COUNT(*) AS n FROM listings_seen ` +
    `WHERE item = ?1 AND last_seen > ?2 AND ${ACTIVE_SQL.replaceAll("?NOW", "?3")} ` +
    "AND (suspect = 0 OR (SELECT COUNT(*) FROM listing_reports r WHERE r.k = listings_seen.k) >= 2) GROUP BY cls"
  ).bind(item, now - 3 * HOUR_MS, now).all();
  const classes = {};
  for (const row of summary.results) classes[row.cls] = { low: row.low, n: row.n };
  return json({
    item,
    classes,
    listings: rows.results.map((r) => ({
      name: r.name, variant: r.variant, count: r.count, price: r.price, unit_price: r.unit,
      seller: r.seller, reporters: r.reporters, suspect: r.suspect === 1, seen_at: r.last_seen
    })),
    snapshot: { source: "contributors", at: now }
  }, 200, origin, "public, max-age=30");
}

// ---- cached passthrough ---------------------------------------------------------------------------
// Only a fixed list of routes and parameters is forwarded, so nobody can use the Worker to reach anything else.
const PROXY_ROUTES = {
  "/v1/ah": { upstream: "/ah", ttl: 600, params: (q) => {
    const item = clean(q.get("item") || "", 80);
    if (!/^[a-z0-9_.:\/-]{1,80}$/.test(item)) return null;
    return new URLSearchParams({ item, limit: String(clampInt(q.get("limit"), 1, 100, 45)) });
  } },
  "/v1/status/history": { upstream: "/status/history", ttl: 1800, params: (q) =>
    new URLSearchParams({ hours: String(clampInt(q.get("hours"), 1, 720, 24)) }) },
  "/v1/chat": { upstream: "/chat", ttl: 120, params: (q) => {
    const out = new URLSearchParams({ limit: String(clampInt(q.get("limit"), 1, 100, 50)) });
    const search = clean(q.get("q") || "", 60);
    if (search) out.set("q", search);
    const after = q.get("after");
    if (after) {
      if (!/^[A-Za-z0-9_-]{1,40}$/.test(after)) return null;
      out.set("after", after);
    }
    return out;
  } }
};

function clampInt(value, min, max, fallback) {
  const n = parseInt(value, 10);
  return Number.isFinite(n) ? Math.min(max, Math.max(min, n)) : fallback;
}

async function proxy(env, url, origin) {
  const route = PROXY_ROUTES[url.pathname];
  const params = route && route.params(url.searchParams);
  if (!params) return json({ error: "Invalid request" }, 400, origin);

  const key = url.pathname + "?" + params.toString();
  const now = Date.now();
  const cached = await env.DB.prepare("SELECT at, body FROM proxy_cache WHERE k = ?1").bind(key).first();
  if (cached && now - cached.at < route.ttl * 1000) {
    return rawJson(cached.body, origin, { "x-cache": "hit", "x-cached-at": String(cached.at) });
  }

  // Anything that stops a fresh fetch falls back to the older copy if there is one.
  const fallback = (status, message, retry) => cached
    ? rawJson(cached.body, origin, { "x-cache": "stale", "x-cached-at": String(cached.at) })
    : json({ error: message, retry_after: retry }, status, origin);

  const budgetKey = "proxy_" + Math.floor(now / HOUR_MS);
  const [budgetRow, skip] = await Promise.all([
    env.DB.prepare("SELECT value FROM app_meta WHERE key = ?1").bind(budgetKey).first(),
    quotaGate(env, now, intVar(env.PROXY_QUOTA_FLOOR, 2000))
  ]);
  if (skip) return fallback(503, "Data is being refreshed. Please try again in a few minutes.", 300);
  if ((Number(budgetRow && budgetRow.value) || 0) >= intVar(env.PROXY_HOURLY_BUDGET, 12)) {
    return fallback(503, "Busy right now. Please try again in a few minutes.", 300);
  }
  await env.DB.prepare(SQL_BUMP_BUDGET).bind(budgetKey, "1", new Date(now).toISOString()).run();

  let res;
  try {
    res = await fetch(DONUT + route.upstream + "?" + params.toString(), { headers: donutHeaders(env), signal: AbortSignal.timeout(20000) });
  } catch {
    return fallback(502, "The data source is not answering right now.", 60);
  }
  await recordQuota(env, res.headers, now);
  if (res.status === 429) {
    const wait = Math.min(1800, Number(res.headers.get("retry-after")) || 120);
    await setMeta(env, "backoff_until", now + wait * 1000, now);
    return fallback(503, "Data is being refreshed. Please try again in a few minutes.", wait);
  }
  if (!res.ok) return fallback(502, "The data source is not answering right now.", 60);

  const body = await res.text();
  if (body.length > 600000 || body.charCodeAt(0) !== 123) return fallback(502, "Unexpected answer from the data source.", 60);
  await env.DB.prepare("INSERT OR REPLACE INTO proxy_cache (k, at, body) VALUES (?1, ?2, ?3)").bind(key, now, body).run();
  return rawJson(body, origin, { "x-cache": "miss", "x-cached-at": String(now) });
}

// ---- cron ---------------------------------------------------------------------------------------

async function runCron(env, scheduledTime) {
  const now = Number(scheduledTime) || Date.now();
  const minute = Math.floor(now / 60000);
  const keyed = Boolean(env.DONUT_API_KEY);
  const ahEvery = intVar(keyed ? env.AH_EVERY_MIN : env.AH_EVERY_MIN_KEYLESS, keyed ? 5 : 20);
  const ordersEvery = intVar(keyed ? env.ORDERS_EVERY_MIN : env.ORDERS_EVERY_MIN_KEYLESS, keyed ? 10 : 60);

  await safe("status", () => pullStatus(env, now));
  if (minute % ahEvery === 0) await polled(env, "ah", now, () => pullBody(env, "/ah/items", "raw_ah", now, true));
  if (minute % ordersEvery === 0) await polled(env, "orders", now, () => pullBody(env, "/orders?limit=200", "raw_orders", now, false));
  await safe("rollup", () => rollup(env, now));
  await safe("cleanup", () => cleanup(env, now));
}

async function safe(label, fn) {
  try {
    const result = await fn();
    if (result) console.log(label, result);
  } catch (error) {
    console.error(label, "failed:", error && error.message);
  }
}

// Runs one poll and remembers how it went: poll_<name> = latest outcome, poll_<name>_ok = last time the source answered properly.
async function polled(env, label, now, fn) {
  let outcome;
  try {
    outcome = (await fn()) || "done";
  } catch (error) {
    outcome = "error: " + String((error && error.message) || error).slice(0, 180);
  }
  console.log(label, outcome);
  const ok = outcome.startsWith("stored") || outcome.startsWith("unchanged");
  const stamp = new Date(now).toISOString();
  const statements = [
    env.DB.prepare("INSERT OR REPLACE INTO app_meta (key, value, updated_at) VALUES (?1, ?2, ?3)")
      .bind("poll_" + label, JSON.stringify({ at: now, outcome: outcome.slice(0, 200) }), stamp)
  ];
  if (ok) {
    statements.push(env.DB.prepare("INSERT OR REPLACE INTO app_meta (key, value, updated_at) VALUES (?1, ?2, ?3)")
      .bind("poll_" + label + "_ok", String(now), stamp));
  }
  try { await env.DB.batch(statements); } catch (error) { console.error("could not record poll outcome", error && error.message); }
}

function intVar(value, fallback) {
  const n = parseInt(value, 10);
  return Number.isFinite(n) && n > 0 ? n : fallback;
}

function donutHeaders(env) {
  const headers = { accept: "application/json" };
  if (env.DONUT_API_KEY) headers.authorization = "Bearer " + env.DONUT_API_KEY;
  return headers;
}

async function getMeta(env, key) {
  const row = await env.DB.prepare("SELECT value FROM app_meta WHERE key = ?1").bind(key).first();
  return row ? row.value : null;
}

async function setMeta(env, key, value, now) {
  await env.DB.prepare("INSERT OR REPLACE INTO app_meta (key, value, updated_at) VALUES (?1, ?2, ?3)")
    .bind(key, String(value), new Date(now).toISOString()).run();
}

// Returns a reason to skip this pull, or null when it is fine to go ahead.
async function quotaGate(env, now, extraFloor = 0) {
  const rows = await env.DB.prepare("SELECT key, value FROM app_meta WHERE key IN ('backoff_until', 'quota')").all();
  const meta = Object.fromEntries(rows.results.map((r) => [r.key, r.value]));
  if (meta.backoff_until && Number(meta.backoff_until) > now) return "backing off after a rate limit";
  if (meta.quota) {
    try {
      const quota = JSON.parse(meta.quota);
      const reserve = intVar(env.QUOTA_RESERVE, 300);
      // A reading older than 30 minutes is not trusted: if it blocked every request it could never be refreshed.
      const fresh = quota.at && now - quota.at < 30 * 60000;
      if (fresh && quota.month != null && quota.month <= reserve + extraFloor) return `monthly quota nearly used up (${quota.month} left)`;
    } catch { /* ignore a broken quota row */ }
  }
  return null;
}

async function recordQuota(env, headers, now) {
  const month = headers.get("x-ratelimit-remaining-month");
  const minuteLeft = headers.get("x-ratelimit-remaining-minute");
  const plan = headers.get("x-ratelimit-plan");
  if (month == null && minuteLeft == null && plan == null) return;
  const quota = {
    month: month != null ? Number(month) : null,
    minute: minuteLeft != null ? Number(minuteLeft) : null,
    plan: plan || null,
    at: now
  };
  await setMeta(env, "quota", JSON.stringify(quota), now);
}

export function snapshotAt(body) {
  const i = body.lastIndexOf('"snapshot"');
  if (i < 0) return null;
  const m = /"at"\s*:\s*(\d{9,})/.exec(body.slice(i, i + 400));
  if (!m) return null;
  const value = Number(m[1]);
  return value < 1e12 ? value * 1000 : value;
}

async function pullBody(env, path, table, now, dedupe) {
  const skip = await quotaGate(env, now);
  if (skip) return "skipped: " + skip;

  const res = await fetch(DONUT + path, { headers: donutHeaders(env), signal: AbortSignal.timeout(25000) });
  await recordQuota(env, res.headers, now);
  if (res.status === 429) {
    const wait = Math.min(1800, Number(res.headers.get("retry-after")) || 120);
    await setMeta(env, "backoff_until", now + wait * 1000, now);
    return `rate limited, backing off ${wait}s`;
  }
  if (!res.ok) throw new Error(`${path} returned HTTP ${res.status}`);

  const body = await res.text();
  if (body.length > MAX_BODY_CHARS) throw new Error(`${path} response too large (${body.length} chars)`);
  if (body.charCodeAt(0) !== 123) throw new Error(`${path} did not return a JSON object: ${body.slice(0, 80).replace(/\s+/g, " ")}`);

  const at = snapshotAt(body) ?? now;
  if (dedupe) {
    const last = await env.DB.prepare(`SELECT at FROM ${table} ORDER BY at DESC LIMIT 1`).first();
    if (last && last.at === at) return "unchanged snapshot, not stored";
  }
  await env.DB.prepare(`INSERT OR REPLACE INTO ${table} (at, polled_at, body) VALUES (?1, ?2, ?3)`)
    .bind(at, now, body).run();
  return `stored ${body.length} chars, snapshot ${at}`;
}

// /status does not count against the quota (per the Donut API docs), so it is always safe to pull.
async function pullStatus(env, now) {
  const res = await fetch(DONUT + "/status", { headers: donutHeaders(env), signal: AbortSignal.timeout(15000) });
  if (!res.ok) throw new Error("status returned HTTP " + res.status);
  const body = await res.text();
  if (body.length > 200000 || body.charCodeAt(0) !== 123) throw new Error("unexpected status body");
  await setMeta(env, "status", body, now);
}

async function rollup(env, now) {
  const currentHour = Math.floor(now / HOUR_MS);
  const last = Number(await getMeta(env, "last_rollup_hour")) || 0;
  const from = Math.max(last + 1, currentHour - 6); // never reach further back than the raw data we keep
  if (from > currentHour - 1) return;
  for (let hr = from; hr < currentHour; hr++) {
    await env.DB.prepare(ROLLUP_SQL).bind(hr * HOUR_MS).run();
  }
  await setMeta(env, "last_rollup_hour", currentHour - 1, now);
  const minReporters = intVar(env.STACK_MIN_REPORTERS, 1);
  for (let hr = Math.max(from, currentHour - 2); hr < currentHour; hr++) {
    await env.DB.prepare(STACK_ROLLUP_SQL).bind(hr * HOUR_MS, minReporters).run();
  }
  const seenCutoff = now - 3 * HOUR_MS;
  await env.DB.batch([
    env.DB.prepare("DELETE FROM listings_seen WHERE last_seen < ?1").bind(seenCutoff),
    env.DB.prepare("DELETE FROM listing_reports WHERE at < ?1").bind(seenCutoff),
    env.DB.prepare("DELETE FROM contrib_daily WHERE day < ?1").bind(Math.floor(now / DAY_MS) - 90),
    env.DB.prepare("DELETE FROM stack_points WHERE hour < ?1").bind(Math.floor(now / HOUR_MS) - intVar(env.RETENTION_DAYS, 30) * 24),
    env.DB.prepare("DELETE FROM app_meta WHERE key LIKE 'ingest_writes_%' AND key < ?1").bind("ingest_writes_" + (Math.floor(now / DAY_MS) - 2)),
    env.DB.prepare("DELETE FROM app_meta WHERE key LIKE 'proxy_%' AND key < ?1").bind("proxy_" + (Math.floor(now / HOUR_MS) - 72))
  ]);
  return `rolled up hours ${from}..${currentHour - 1}`;
}

async function cleanup(env, now) {
  const day = Math.floor(now / DAY_MS);
  if (new Date(now).getUTCHours() < 3) return;
  if (Number(await getMeta(env, "last_cleanup_day")) === day) return;
  const rawCutoff = now - intVar(env.RAW_KEEP_HOURS, 12) * HOUR_MS;
  const candleCutoff = Math.floor(now / HOUR_MS) - intVar(env.RETENTION_DAYS, 30) * 24;
  await env.DB.batch([
    // Never delete the newest snapshots, however old: if the source is down for a day, they are all the site has.
    env.DB.prepare("DELETE FROM raw_ah WHERE at < ?1 AND at NOT IN (SELECT at FROM raw_ah ORDER BY at DESC LIMIT 2)").bind(rawCutoff),
    env.DB.prepare("DELETE FROM raw_orders WHERE at < ?1 AND at NOT IN (SELECT at FROM raw_orders ORDER BY at DESC LIMIT 2)").bind(rawCutoff),
    env.DB.prepare("DELETE FROM candles WHERE hour < ?1").bind(candleCutoff),
    env.DB.prepare("DELETE FROM proxy_cache WHERE at < ?1").bind(now - 2 * DAY_MS)
  ]);
  await setMeta(env, "last_cleanup_day", day, now);
  return "cleanup done";
}
