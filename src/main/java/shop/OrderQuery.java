package shop;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class OrderQuery {
  private static final Set<String> STATES =
      Set.of("PENDING", "PAID", "SHIPPED", "DONE", "CANCELLED", "EXPIRED", "REQUESTED", "REFUNDED");
  private final JdbcTemplate db;

  OrderQuery(JdbcTemplate db) {
    this.db = db;
  }

  record Item(
      String oid, int sid, String name, String spec, int art, int qty, int cents, Integer stars) {}

  record Event(String oid, String state, String note, Instant created) {}

  record Order(
      String id,
      String state,
      String address,
      Instant created,
      long amount,
      long subtotal,
      int freight,
      int discount,
      String tracking,
      String reason,
      Long saleId,
      List<Item> items,
      List<Event> events) {}

  record Page(List<Order> rows, String nextCursor) {}

  @Transactional(readOnly = true)
  public Page find(long uid, boolean seller, String state, String search, String after, int size) {
    String term = search.strip().toLowerCase(Locale.ROOT);
    if (size < 1
        || size > 200
        || after.length() > 40
        || term.length() > 80
        || (!state.isEmpty() && !STATES.contains(state))) {
      throw new Problem(400, "请检查订单状态、搜索词和分页参数");
    }
    StringBuilder sql =
        new StringBuilder(
            """
            SELECT p.id,p.state,p.address,p.created,p.amount,p.subtotal,
                   p.freight,p.discount,p.tracking,p.reason,p.sale_id
            FROM purchase p WHERE 1=1
            """);
    var args = new ArrayList<Object>();
    if (!seller) {
      sql.append(" AND p.uid=?");
      args.add(uid);
    }
    if (!state.isEmpty()) {
      sql.append(" AND p.state=?");
      args.add(state);
    }
    if (!term.isEmpty()) {
      // LOCATE treats percent and underscore as literal characters, even in snapshot names.
      sql.append(
          """
           AND (LOCATE(?, LOWER(p.id)) > 0 OR EXISTS (
             SELECT 1 FROM line_item l WHERE l.oid=p.id AND LOCATE(?, LOWER(l.name)) > 0))
          """);
      args.add(term);
      args.add(term);
    }
    if (!after.isEmpty()) {
      // A state transition may move the anchor out of the filter. Its position remains valid.
      Timestamp at = anchorTime(uid, seller, after);
      sql.append(" AND (p.created < ? OR (p.created = ? AND p.id < ?))");
      Collections.addAll(args, at, at, after);
    }
    sql.append(" ORDER BY p.created DESC, p.id DESC LIMIT ?");
    args.add(size + 1);
    var orders =
        db.query(
            sql.toString(),
            (r, i) ->
                new Order(
                    r.getString("id"),
                    r.getString("state"),
                    r.getString("address"),
                    r.getTimestamp("created").toInstant(),
                    r.getLong("amount"),
                    r.getLong("subtotal"),
                    r.getInt("freight"),
                    r.getInt("discount"),
                    r.getString("tracking"),
                    r.getString("reason"),
                    r.getObject("sale_id", Long.class),
                    new ArrayList<>(),
                    new ArrayList<>()),
            args.toArray());
    if (orders.isEmpty()) return new Page(List.of(), null);
    String next = null;
    if (orders.size() > size) {
      orders.removeLast();
      next = orders.getLast().id();
    }
    populate(orders);
    return new Page(orders, next);
  }

  private Timestamp anchorTime(long uid, boolean seller, String after) {
    String sql = "SELECT created FROM purchase WHERE id=?" + (seller ? "" : " AND uid=?");
    var times =
        db.queryForList(
            sql, Timestamp.class, seller ? new Object[] {after} : new Object[] {after, uid});
    if (times.isEmpty()) throw new Problem(400, "订单分页位置无效，请重新查询");
    return times.getFirst();
  }

  // Fetch the complete order even if the search matched just one line.
  private void populate(List<Order> orders) {
    var byId = orders.stream().collect(Collectors.toMap(Order::id, o -> o));
    Object[] ids = byId.keySet().toArray();
    String marks = String.join(",", Collections.nCopies(ids.length, "?"));
    db.query(
        """
        SELECT l.oid,l.sid,l.name,l.spec,l.art,l.qty,l.cents,f.stars FROM line_item l
        LEFT JOIN feedback f ON f.oid=l.oid AND f.sid=l.sid WHERE l.oid IN (
        """
            + marks
            + ") ORDER BY l.oid,l.sid",
        r -> {
          String id = r.getString("oid");
          byId.get(id)
              .items()
              .add(
                  new Item(
                      id,
                      r.getInt("sid"),
                      r.getString("name"),
                      r.getString("spec"),
                      r.getInt("art"),
                      r.getInt("qty"),
                      r.getInt("cents"),
                      r.getObject("stars", Integer.class)));
        },
        ids);
    db.query(
        "SELECT oid,state,note,created FROM history WHERE oid IN (" + marks + ") ORDER BY oid,id",
        r -> {
          String id = r.getString("oid");
          byId.get(id)
              .events()
              .add(
                  new Event(
                      id,
                      r.getString("state"),
                      r.getString("note"),
                      r.getTimestamp("created").toInstant()));
        },
        ids);
  }
}
