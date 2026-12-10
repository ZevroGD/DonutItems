-- The Donut API only gives one "lowest unit price" per item, mixing single items with full stacks.
-- Mod listings carry the stack size, so they can be split into separate price series.
ALTER TABLE listings_seen ADD COLUMN stack_max INTEGER NOT NULL DEFAULT 1;

-- Hourly lowest unit price per item and stack class (single / full / bulk), from mod reports only.
CREATE TABLE IF NOT EXISTS stack_points (
  item TEXT NOT NULL,
  hour INTEGER NOT NULL,
  cls TEXT NOT NULL,
  low REAL NOT NULL,
  n INTEGER NOT NULL,
  PRIMARY KEY (item, cls, hour)
) WITHOUT ROWID;
