package shop;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
class Reconciliation {
  static final int GRACE_SECONDS = 60;
  private final JdbcTemplate db;
  private final boolean broker;
  private final CategoryCache categories;

  Reconciliation(
      JdbcTemplate db, @Value("${shop.rabbit}") boolean broker, CategoryCache categories) {
    this.db = db;
    this.broker = broker;
    this.categories = categories;
  }

  record Check(String code, String label, long errors, List<String> examples) {}

  record Delivery(long pending, long inFlight, long received, long overdue, List<Delay> missing) {}

  record Delay(long id, String oid, String state, Instant sent) {}

  record Report(
      Instant checkedAt,
      long orders,
      long skus,
      long campaigns,
      List<Check> checks,
      String transport,
      Delivery delivery,
      CategoryCache.Stats cache) {}

  // Each query returns just the keys of offending records. Limit samples without
  // losing the count. No delivery address, login, customer name or token is returned.
  private Check check(String code, String label, String sql) {
    var rows =
        db.queryForList(
            "select bad.ref,count(*) over() as total from ("
                + sql
                + ") bad order by bad.ref limit 5");
    return new Check(
        code,
        label,
        rows.isEmpty() ? 0 : ((Number) rows.getFirst().get("total")).longValue(),
        rows.stream().map(r -> r.get("ref").toString()).toList());
  }

  private long count(String sql) {
    return db.queryForObject(sql, Long.class);
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Report inspect() {
    Instant now = Instant.now();
    var checks =
        List.of(
            check(
                "stock",
                "库存流水",
                """
SELECT s.id AS ref FROM sku s LEFT JOIN stock_origin b ON b.sid=s.id
LEFT JOIN (SELECT sid,SUM(delta) AS change_qty FROM inventory_log GROUP BY sid) m ON m.sid=s.id
WHERE s.stock <> COALESCE(b.units,0)+COALESCE(m.change_qty,0)
"""),
            check(
                "sold",
                "成交件数",
                """
                SELECT s.id AS ref FROM sku s LEFT JOIN (
                  SELECT l.sid,SUM(l.qty) AS units FROM line_item l JOIN purchase p ON p.id=l.oid
                  WHERE p.state IN ('PAID','SHIPPED','DONE','REQUESTED') GROUP BY l.sid
                ) m ON m.sid=s.id WHERE s.sold<>COALESCE(m.units,0)
                """),
            check(
                "money",
                "订单金额",
                """
SELECT p.id AS ref FROM purchase p LEFT JOIN (
  SELECT oid,SUM(1.0*qty*cents) AS gross FROM line_item GROUP BY oid
) l ON l.oid=p.id
WHERE l.oid IS NULL OR p.subtotal<>l.gross OR p.amount<>p.subtotal+p.freight-p.discount
   OR p.freight<>CASE WHEN p.subtotal>=9900 THEN 0 ELSE 800 END
   OR p.discount<0 OR p.discount>p.subtotal
"""),
            check(
                "sale",
                "限购名额",
                """
SELECT f.id AS ref FROM flash_sale f LEFT JOIN
(SELECT sale_id,COUNT(*) AS taken FROM sale_claim GROUP BY sale_id) c ON f.id=c.sale_id
LEFT JOIN (SELECT sale_id,COUNT(*) AS active_count FROM purchase
  WHERE sale_id IS NOT NULL AND state NOT IN ('REFUNDED','EXPIRED','CANCELLED')
  GROUP BY sale_id) p ON p.sale_id=f.id
WHERE f.quota-f.remaining<>COALESCE(c.taken,0)
   OR f.quota-f.remaining<>COALESCE(p.active_count,0)
   OR EXISTS(SELECT 1 FROM sale_claim a JOIN purchase o ON o.id=a.oid WHERE a.sale_id=f.id
     AND (o.uid<>a.uid OR o.sale_id IS NULL OR o.sale_id<>a.sale_id OR o.state IN ('REFUNDED','CANCELLED','EXPIRED')))
"""),
            check(
                "voucher",
                "优惠券占用",
                """
SELECT p.id AS ref FROM purchase p LEFT JOIN voucher v ON v.cid=p.coupon AND v.uid=p.uid
LEFT JOIN campaign c ON c.id=p.coupon
WHERE (p.coupon IS NULL AND p.discount<>0) OR (p.coupon IS NOT NULL AND
  (c.id IS NULL OR p.discount<>c.discount OR p.subtotal<c.threshold_cents OR
  (p.state NOT IN ('CANCELLED','EXPIRED','REFUNDED') AND (v.used_by IS NULL OR v.used_by<>p.id))))
UNION SELECT v.used_by AS ref FROM voucher v LEFT JOIN purchase p ON p.id=v.used_by
WHERE v.used_by IS NOT NULL AND (p.id IS NULL OR p.uid<>v.uid OR p.coupon IS NULL OR p.coupon<>v.cid
  OR p.state IN ('CANCELLED','EXPIRED','REFUNDED'))
"""),
            check(
                "history",
                "订单状态",
                """
                SELECT p.id AS ref FROM purchase p LEFT JOIN
                (SELECT oid,MAX(id) AS last_id FROM history GROUP BY oid) t ON t.oid=p.id
                LEFT JOIN history h ON h.id=t.last_id WHERE h.id IS NULL OR h.state<>p.state
                """));
    return new Report(
        now,
        count("select count(*) from purchase"),
        count("select count(*) from sku"),
        count("select count(*) from flash_sale"),
        checks,
        broker ? "RabbitMQ" : "LOCAL",
        delivery(now),
        categories.stats());
  }

  private Delivery delivery(Instant now) {
    LocalDateTime threshold =
        LocalDateTime.ofInstant(now.minusSeconds(GRACE_SECONDS), ZoneId.systemDefault());
    // Legacy messages published before the notice feature have no published_at.
    var rows =
        db.query(
            """
            SELECT h.id,h.oid,h.state,h.published_at,COUNT(*) OVER() AS total FROM history h
            LEFT JOIN order_notice n ON h.id=n.event_id
            WHERE h.published=true AND h.published_at<=? AND n.event_id IS NULL
            ORDER BY h.published_at,h.id LIMIT 20
            """,
            (r, i) ->
                Map.entry(
                    r.getLong("total"),
                    new Delay(
                        r.getLong("id"),
                        r.getString("oid"),
                        r.getString("state"),
                        r.getTimestamp("published_at").toInstant())),
            threshold);
    long pending = count("select count(*) from history where published=false");
    long received = count("select count(*) from order_notice");
    long waiting =
        count(
            "select count(*) from history h left join order_notice n on n.event_id=h.id where"
                + " h.published=true and h.published_at is not null and n.event_id is null");
    long overdue = rows.isEmpty() ? 0 : rows.getFirst().getKey();
    return new Delivery(
        pending,
        waiting - overdue,
        received,
        overdue,
        rows.stream().map(Map.Entry::getValue).toList());
  }

  @Transactional
  public void replay(long actor, long eventId) {
    var eligible =
        db.queryForList(
            """
            SELECT id FROM history
            WHERE id=? AND published=true AND published_at<=? FOR UPDATE
            """,
            Long.class,
            eventId,
            LocalDateTime.now().minusSeconds(GRACE_SECONDS));
    Problem.check(!eligible.isEmpty(), "仅可补发已发布超 60 秒且尚未送达的通知，请重新核对");
    Problem.check(
        db.queryForList(
                "select event_id from order_notice where event_id=? for update",
                Long.class,
                eventId)
            .isEmpty(),
        "该通知已经送达");
    db.update("update history set published=false,published_at=null where id=?", eventId);
    db.update("insert into audit(actor,action_name) values(?,?)", actor, "补发订单通知 #" + eventId);
  }
}
