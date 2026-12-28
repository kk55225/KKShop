-- A late request must still be rejected after the buyer resolves a missing receipt.
CREATE TABLE closed_checkout (
  uid BIGINT NOT NULL,
  request_id VARCHAR(80) NOT NULL,
  closed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP NOT NULL,
  PRIMARY KEY (uid, request_id),
  FOREIGN KEY (uid) REFERENCES member(id)
);
