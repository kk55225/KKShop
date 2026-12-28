package shop;

import static shop.Problem.*;

import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Orders {
  final JdbcTemplate db;

  @Value("${shop.timeout}")
  int timeout;

  int ttl() {
    return timeout;
  }

  JdbcTemplate jdbc() {
    return db;
  }

  private final FlashSales sales;

  Orders(JdbcTemplate db, FlashSales sales) {
    this.sales = sales;
    this.db = db;
  }

  record Line(int sid, int qty, int cents) {}

  record Checkout(String address, Integer coupon, List<Line> items, Long saleId) {
    Checkout(String address, Integer coupon, List<Line> items) {
      this(address, coupon, items, null);
    }
  }

  record Snapshot(int sid, String name, String spec, int art, int price, int qty) {}

  record Receipt(String outcome, String id, Long amount) {}

  private boolean closed(long user, String key) {
    return !db.queryForList(
            "select 1 from closed_checkout where uid=? and request_id=?", Integer.class, user, key)
        .isEmpty();
  }

  // Both paths lock the same buyer before the first snapshot read. A missing order
  // is definitive only once the original request can no longer create one.
  @Transactional
  public Receipt resolve(long user, String key) {
    validateKey(key);
    lockBuyer(user);
    var found =
        db.query(
            "select id,amount from purchase where uid=? and request_id=?",
            (rs, i) -> new Receipt("FOUND", rs.getString(1), rs.getLong(2)),
            user,
            key);
    if (!found.isEmpty()) return found.getFirst();
    if (!closed(user, key))
      db.update("insert into closed_checkout(uid,request_id) values(?,?)", user, key);
    return new Receipt("CLOSED", null, null);
  }

  private void lockBuyer(long user) {
    db.queryForObject("select id from member where id=? for update", Long.class, user);
  }

  private static void validateKey(String key) {
    check(key != null && key.matches("[a-zA-Z0-9_-]{12,80}"), "请求编号无效");
  }

  @Transactional
  public String create(long user, Checkout c, String key) {
    validateKey(key);
    String address = field(c.address, 255);
    check(c.items != null && !c.items.isEmpty() && c.items.size() <= 80, "请选择商品");
    var sorted = new TreeMap<Integer, Line>();
    for (Line l : c.items) {
      check(l != null && l.qty > 0 && l.qty <= 99 && l.cents > 0, "商品数量或价格无效");
      sorted.merge(
          l.sid,
          l,
          (a, b) -> {
            check(a.cents == b.cents && a.qty + b.qty <= 99, "同款商品数量或价格有误");
            return new Line(a.sid, a.qty + b.qty, a.cents);
          });
    }
    if (c.saleId != null)
      check(
          c.coupon == null && c.items.size() == 1 && c.items.getFirst().qty == 1,
          "限时购每人一件，不能合并结算或用券");
    String signature =
        hash(
            address.length()
                + "#"
                + address
                + "#"
                + c.coupon
                + "#"
                + sorted
                + (c.saleId == null ? "" : "#sale:" + c.saleId));
    // Serialize checkouts by buyer, then lock inventory in increasing SKU order.
    lockBuyer(user);
    var prior =
        db.queryForList(
            "select signature,id from purchase where uid=? and request_id=?", user, key);
    if (!prior.isEmpty()) {
      check(prior.getFirst().get("signature").equals(signature), "同一请求的结算内容发生变化");
      return prior.getFirst().get("id").toString();
    }
    check(!closed(user, key), "本次请求已关闭，请重新确认商品后提交");
    String id = UUID.randomUUID().toString();
    List<Snapshot> lines = new ArrayList<>();
    long subtotal = 0;
    for (Line l : sorted.values()) {
      var s =
          db.queryForObject(
              "select s.id,p.name,s.spec,p.art,s.cents from sku s join product p on p.id=s.pid"
                  + " where s.id=? and p.visible=true for update",
              (rs, i) ->
                  new Snapshot(
                      rs.getInt(1),
                      rs.getString(2),
                      rs.getString(3),
                      rs.getInt(4),
                      rs.getInt(5),
                      l.qty),
              l.sid);
      if (c.saleId == null) check(s.price == l.cents, "价格有变化，请重新核对");
      else {
        check(s.price > l.cents, "活动商品价格已变化");
        sales.reserve(c.saleId, user, l);
        s = new Snapshot(s.sid, s.name, s.spec, s.art, l.cents, 1);
      }
      check(
          db.update("update sku set stock=stock-? where id=? and stock>=?", l.qty, l.sid, l.qty)
              == 1,
          "库存不足");
      db.update(
          "insert into inventory_log(sid,delta,cause,actor) values(?,?,?,?)",
          l.sid,
          -l.qty,
          "下单 " + id,
          user);
      lines.add(s);
      subtotal += (long) l.qty * s.price;
    }
    int freight = subtotal >= 9900 ? 0 : 800, discount = 0;
    if (c.coupon != null) {
      discount =
          db.queryForObject(
              "select discount from campaign where id=? and ends>current_timestamp and"
                  + " threshold_cents<=?",
              Integer.class,
              c.coupon,
              subtotal);
      check(
          db.update(
                  "update voucher set used_by=? where uid=? and cid=? and used_by is null",
                  id,
                  user,
                  c.coupon)
              == 1,
          "优惠券不可用");
    }
    db.update(
        "insert into"
            + " purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,coupon,sale_id)"
            + " values(?,?,?,?,'PENDING',?,?,?,?,?,?,?)",
        id,
        user,
        key,
        signature,
        address,
        subtotal,
        subtotal + freight - discount,
        freight,
        discount,
        c.coupon,
        c.saleId);
    if (c.saleId != null) sales.claim(c.saleId, user, id);
    for (Snapshot s : lines) {
      db.update(
          "insert into line_item(oid,sid,name,spec,art,qty,cents) values(?,?,?,?,?,?,?)",
          id,
          s.sid,
          s.name,
          s.spec,
          s.art,
          s.qty,
          s.price);
      if (c.saleId == null)
        db.update("update preference set qty=0 where uid=? and sid=?", user, s.sid);
    }
    event(id, "PENDING", user, c.saleId == null ? "已锁定库存" : "限时购 · 已锁定库存与名额");
    return id;
  }

  void event(String id, String state, long actor, String note) {
    db.update("insert into history(oid,state,actor,note) values(?,?,?,?)", id, state, actor, note);
  }

  @Transactional
  public void change(long user, boolean seller, String id, String action, String note) {
    var order = db.queryForMap("select * from purchase where id=? for update", id);
    if (!seller && ((Number) order.get("uid")).longValue() != user)
      throw new Problem(403, "无权操作此订单");
    String from = order.get("state").toString();
    String next =
        switch (action) {
          case "pay" -> !seller && from.equals("PENDING") ? "PAID" : null;
          case "cancel" -> !seller && from.equals("PENDING") ? "CANCELLED" : null;
          case "expire" -> user == 0 && from.equals("PENDING") ? "EXPIRED" : null;
          case "ship" -> seller && from.equals("PAID") ? "SHIPPED" : null;
          case "finish" -> !seller && from.equals("SHIPPED") ? "DONE" : null;
          case "refund" ->
              !seller && Set.of("PAID", "SHIPPED", "DONE").contains(from) ? "REQUESTED" : null;
          case "accept" -> seller && from.equals("REQUESTED") ? "REFUNDED" : null;
          case "reject" ->
              seller && from.equals("REQUESTED") ? (String) order.get("prior_state") : null;
          default -> null;
        };
    check(next != null, "此操作与订单状态不符");
    if (action.equals("pay"))
      check(
          db.queryForObject(
                  "select count(*) from purchase where id=? and created>?",
                  Integer.class,
                  id,
                  LocalDateTime.now().minusMinutes(timeout))
              == 1,
          "订单已超时");
    if (action.equals("ship"))
      db.update("update purchase set tracking=? where id=?", field(note, 80), id);
    if (action.equals("refund"))
      db.update(
          "update purchase set prior_state=?,reason=? where id=?", from, field(note, 200), id);
    if (action.equals("reject")) field(note, 200);
    check(
        db.update("update purchase set state=? where id=? and state=?", next, id, from) == 1,
        "订单已更新");
    if (Set.of("pay", "cancel", "expire", "accept").contains(action)) {
      for (var l : db.queryForList("select sid,qty from line_item where oid=? order by sid", id)) {
        int n = ((Number) l.get("qty")).intValue();
        Object sid = l.get("sid");
        if (action.equals("pay")) db.update("update sku set sold=sold+? where id=?", n, sid);
        else {
          db.update(
              "update sku set stock=stock+?, sold=sold-? where id=?",
              n,
              action.equals("accept") ? n : 0,
              sid);
          db.update(
              "insert into inventory_log(sid,delta,cause,actor) values(?,?,?,?)",
              sid,
              n,
              next + " " + id,
              user);
        }
      }
      if (!action.equals("pay")) {
        if (order.get("sale_id") != null) sales.release(order.get("sale_id"), id);
        if (order.get("coupon") != null)
          db.update(
              "update voucher set used_by=null where uid=? and cid=? and used_by=?",
              order.get("uid"),
              order.get("coupon"),
              id);
      }
    }
    event(
        id,
        next,
        user,
        Set.of("refund", "ship", "reject").contains(action)
            ? note
            : action.equals("pay") ? "模拟支付" : action.equals("accept") ? "模拟退款并回库" : "");
  }
}
