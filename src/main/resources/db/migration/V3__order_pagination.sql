-- Indexes follow the stable (created, id) keyset ordering. Existing V1 indexes remain intact.
CREATE INDEX purchase_recent ON purchase(created, id);
CREATE INDEX purchase_by_member ON purchase(uid, created, id);
CREATE INDEX purchase_by_member_state ON purchase(uid, state, created, id);
