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
    if (request.method !== "GET" && request.method !== "HEAD") {
      return json({ error: "Method not allowed" }, 405, origin);
    }

    try {
      switch (url.pathname) {
        case "/":
          return json({
            name: "DonutItems API",
            status: "online",
            endpoints: ["/api/health", "/v1/ah/items", "/v1/orders", "/v1/status", "/v1/history"]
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
  return json({
    status: "ok",
    database: "connected",
    timestamp: new Date().toISOString(),
    keyed: Boolean(env.DONUT_API_KEY),
    ah_snapshot_at: row ? row.ah_at : null,
    orders_snapshot_at: row ? row.orders_at : null,
    ah_snapshots_kept: row ? row.ah_snapshots : 0,
    quota
  }, 200, origin);
}

async function latestBody(env, table, origin) {
  const row = await env.DB.prepare(`SELECT at, body FROM ${table} ORDER BY at DESC LIMIT 1`).first();
  if (!row) return json({ error: "No data collected yet" }, 503, origin);
  return rawJson(row.body, origin, { "x-snapshot-at": String(row.at) });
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

// ---- cron ---------------------------------------------------------------------------------------

async function runCron(env, scheduledTime) {
  const now = Number(scheduledTime) || Date.now();
  const minute = Math.floor(now / 60000);
  const keyed = Boolean(env.DONUT_API_KEY);
  const ahEvery = intVar(keyed ? env.AH_EVERY_MIN : env.AH_EVERY_MIN_KEYLESS, keyed ? 5 : 20);
  const ordersEvery = intVar(keyed ? env.ORDERS_EVERY_MIN : env.ORDERS_EVERY_MIN_KEYLESS, keyed ? 10 : 60);

  await safe("status", () => pullStatus(env, now));
  if (minute % ahEvery === 0) await safe("ah", () => pullBody(env, "/ah/items", "raw_ah", now, true));
  if (minute % ordersEvery === 0) await safe("orders", () => pullBody(env, "/orders?limit=200", "raw_orders", now, false));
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
async function quotaGate(env, now) {
  const rows = await env.DB.prepare("SELECT key, value FROM app_meta WHERE key IN ('backoff_until', 'quota')").all();
  const meta = Object.fromEntries(rows.results.map((r) => [r.key, r.value]));
  if (meta.backoff_until && Number(meta.backoff_until) > now) return "backing off after a rate limit";
  if (meta.quota) {
    try {
      const quota = JSON.parse(meta.quota);
      const reserve = intVar(env.QUOTA_RESERVE, 300);
      if (quota.month != null && quota.month <= reserve) return `monthly quota nearly used up (${quota.month} left)`;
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
    const wait = Number(res.headers.get("retry-after")) || 120;
    await setMeta(env, "backoff_until", now + wait * 1000, now);
    return `rate limited, backing off ${wait}s`;
  }
  if (!res.ok) throw new Error(`${path} returned HTTP ${res.status}`);

  const body = await res.text();
  if (body.length > MAX_BODY_CHARS) throw new Error(`${path} response too large (${body.length} chars)`);
  if (body.charCodeAt(0) !== 123) throw new Error(`${path} did not return a JSON object`);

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
  return `rolled up hours ${from}..${currentHour - 1}`;
}

async function cleanup(env, now) {
  const day = Math.floor(now / DAY_MS);
  if (new Date(now).getUTCHours() < 3) return;
  if (Number(await getMeta(env, "last_cleanup_day")) === day) return;
  const rawCutoff = now - intVar(env.RAW_KEEP_HOURS, 12) * HOUR_MS;
  const candleCutoff = Math.floor(now / HOUR_MS) - intVar(env.RETENTION_DAYS, 30) * 24;
  await env.DB.batch([
    env.DB.prepare("DELETE FROM raw_ah WHERE at < ?1").bind(rawCutoff),
    env.DB.prepare("DELETE FROM raw_orders WHERE at < ?1").bind(rawCutoff),
    env.DB.prepare("DELETE FROM candles WHERE hour < ?1").bind(candleCutoff)
  ]);
  await setMeta(env, "last_cleanup_day", day, now);
  return "cleanup done";
}
