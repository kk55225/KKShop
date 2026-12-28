-- Existing deployments do not have an opening-balance ledger. Establish a
-- baseline once. No historical movement or customer order is rewritten.
CREATE TABLE stock_origin (
  sid INT PRIMARY KEY,
  units BIGINT NOT NULL,
  FOREIGN KEY (sid) REFERENCES sku(id)
);
INSERT INTO stock_origin(sid, units)
SELECT s.id, s.stock - COALESCE(m.units, 0) FROM sku s
LEFT JOIN (SELECT sid, SUM(delta) units FROM inventory_log GROUP BY sid) m ON m.sid=s.id;

ALTER TABLE history ADD COLUMN published_at TIMESTAMP NULL;
CREATE INDEX history_delivery ON history(published, published_at, id);
CREATE INDEX inventory_by_sku ON inventory_log(sid);
CREATE INDEX items_by_sku ON line_item(sid);
