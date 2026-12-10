-- Short-lived copies of Donut API answers for the pages that used to call it straight from visitors' browsers
-- (item offers, server history, chat). One shared copy per request, so visitors never hit a rate limit.
CREATE TABLE IF NOT EXISTS proxy_cache (
  k TEXT PRIMARY KEY,
  at INTEGER NOT NULL,
  body TEXT NOT NULL CHECK (json_valid(body))
) WITHOUT ROWID;
