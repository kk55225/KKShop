package shop;

import java.util.*;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
class OrderInbox {
  private final JdbcTemplate db;

  OrderInbox(JdbcTemplate db) {
    this.db = db;
  }

  // The event is only a reference. Resolve owner and state from our own database.
  void deliver(long eventId) {
    try {
      int n =
          db.update(
              """
              INSERT INTO order_notice(event_id,uid)
              SELECT h.id,p.uid FROM history h JOIN purchase p ON p.id=h.oid WHERE h.id=?
              """,
              eventId);
      if (n != 1) throw new IllegalArgumentException("Unknown event id");
    } catch (DuplicateKeyException alreadyDelivered) {
      // Re-delivery must preserve the read flag.
    }
  }

  List<Map<String, Object>> recent(long buyer) {
    return db.queryForList(
        """
        SELECT n.event_id, n.seen, h.oid, h.state, h.created
          FROM order_notice n JOIN history h ON h.id=n.event_id
         WHERE n.uid=? ORDER BY n.event_id DESC LIMIT 20
        """,
        buyer);
  }

  void markRead(long buyer, long id) {
    if (db.update("update order_notice set seen=true where uid=? and event_id=?", buyer, id) == 0)
      throw new Problem(404, "通知不存在");
  }
}
