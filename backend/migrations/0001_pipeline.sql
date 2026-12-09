-- app_meta already exists on the live database; IF NOT EXISTS keeps this safe on a fresh one too.
CREATE TABLE IF NOT EXISTS app_meta (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

-- Raw Donut API responses, stored as text and never parsed in the Worker (free plan = 10 ms CPU).
-- `at` is the snapshot time reported by the API, so an unchanged snapshot is not stored twice.
CREATE TABLE IF NOT EXISTS raw_ah (
  at INTEGER PRIMARY KEY,
  polled_at INTEGER NOT NULL,
  body TEXT NOT NULL CHECK (json_valid(body))
);

CREATE TABLE IF NOT EXISTS raw_orders (
  at INTEGER PRIMARY KEY,
  polled_at INTEGER NOT NULL,
  body TEXT NOT NULL CHECK (json_valid(body))
);

-- Hourly OHLC per item (the 30-day history). `hour` = hours since epoch.
-- Flat hours are not stored; readers carry the previous close forward.
CREATE TABLE IF NOT EXISTS candles (
  item TEXT NOT NULL,
  hour INTEGER NOT NULL,
  o REAL NOT NULL,
  h REAL NOT NULL,
  l REAL NOT NULL,
  c REAL NOT NULL,
  n INTEGER,
  PRIMARY KEY (item, hour)
) WITHOUT ROWID;
