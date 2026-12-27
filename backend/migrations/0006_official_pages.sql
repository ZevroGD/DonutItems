-- Raw pages of the official Auction House list, kept only while one full sweep is in progress.
-- A sweep stores a few pages per cron run as text; when the last page is in, SQL aggregates them into one market snapshot.
CREATE TABLE IF NOT EXISTS official_pages (
  started INTEGER NOT NULL,
  page INTEGER NOT NULL,
  body TEXT NOT NULL,
  PRIMARY KEY (started, page)
) WITHOUT ROWID;
