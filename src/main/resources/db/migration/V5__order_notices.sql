CREATE TABLE order_notice (
  event_id BIGINT PRIMARY KEY,
  uid BIGINT NOT NULL,
  seen BOOLEAN DEFAULT FALSE NOT NULL,
  FOREIGN KEY(event_id) REFERENCES history(id),
  FOREIGN KEY(uid) REFERENCES member(id)
);
CREATE INDEX notice_by_member ON order_notice(uid,event_id);
