-- A listing priced far below the item's recent normal price is flagged. Flagged listings only count toward
-- price series once two different players have reported them. One player alone cannot drag a price down.
ALTER TABLE listings_seen ADD COLUMN suspect INTEGER NOT NULL DEFAULT 0;
