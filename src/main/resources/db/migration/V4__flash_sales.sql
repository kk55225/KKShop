CREATE TABLE flash_sale (
  id BIGINT AUTO_INCREMENT PRIMARY KEY,
  sid INT NOT NULL,
  cents INT NOT NULL CHECK(cents > 0),
  quota INT NOT NULL CHECK(quota > 0),
  remaining INT NOT NULL,
  ends_ms BIGINT NOT NULL,
  stopped BOOLEAN NOT NULL DEFAULT FALSE,
  CHECK(remaining >= 0 AND remaining <= quota),
  FOREIGN KEY(sid) REFERENCES sku(id)
);
CREATE INDEX sale_window ON flash_sale(sid, stopped, ends_ms);
ALTER TABLE purchase ADD COLUMN sale_id BIGINT;
ALTER TABLE purchase ADD CONSTRAINT purchase_sale FOREIGN KEY(sale_id) REFERENCES flash_sale(id);

-- Keep the order snapshot after cancellation. Only active claims consume a place.
CREATE TABLE sale_claim (
  sale_id BIGINT NOT NULL,
  uid BIGINT NOT NULL,
  oid VARCHAR(40) NOT NULL UNIQUE,
  PRIMARY KEY(sale_id,uid),
  FOREIGN KEY(sale_id) REFERENCES flash_sale(id),
  FOREIGN KEY(uid) REFERENCES member(id),
  FOREIGN KEY(oid) REFERENCES purchase(id)
);
