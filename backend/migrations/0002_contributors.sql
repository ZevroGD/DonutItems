-- Crowdsourced listings from the mod, plus who sent them (for the leaderboard).

-- One row per mod install. `id` is the SHA-256 of the install's random token, so the token itself is never stored.
-- `name` is only filled when the user opted in to appear on the leaderboard (case-insensitive unique, first claim wins).
CREATE TABLE IF NOT EXISTS contributors (
  id TEXT PRIMARY KEY,
  name TEXT,
  name_lc TEXT UNIQUE,
  public INTEGER NOT NULL DEFAULT 0,
  first_seen INTEGER NOT NULL,
  last_seen INTEGER NOT NULL,
  last_batch INTEGER NOT NULL DEFAULT 0,
  mc TEXT,
  mod_ver TEXT,
  reports_total INTEGER NOT NULL DEFAULT 0,
  banned INTEGER NOT NULL DEFAULT 0
);

-- New (listing, contributor) pairs per UTC day. Drives the weekly leaderboard and the per-day cap.
CREATE TABLE IF NOT EXISTS contrib_daily (
  id TEXT NOT NULL,
  day INTEGER NOT NULL,
  reports INTEGER NOT NULL,
  PRIMARY KEY (id, day)
) WITHOUT ROWID;

-- Active listings seen in game. `k` hashes item|variant|seller|price|count.
CREATE TABLE IF NOT EXISTS listings_seen (
  k TEXT PRIMARY KEY,
  item TEXT NOT NULL,
  variant TEXT NOT NULL DEFAULT '',
  name TEXT NOT NULL DEFAULT '',
  count INTEGER NOT NULL,
  price INTEGER NOT NULL,
  unit REAL NOT NULL,
  seller TEXT NOT NULL,
  worth INTEGER,
  first_seen INTEGER NOT NULL,
  last_seen INTEGER NOT NULL,
  ends_at INTEGER
) WITHOUT ROWID;
CREATE INDEX IF NOT EXISTS idx_listings_seen_item ON listings_seen (item, unit);

-- Which contributors saw which listing. Two or more contributors = corroborated.
CREATE TABLE IF NOT EXISTS listing_reports (
  k TEXT NOT NULL,
  id TEXT NOT NULL,
  at INTEGER NOT NULL,
  PRIMARY KEY (k, id)
) WITHOUT ROWID;
