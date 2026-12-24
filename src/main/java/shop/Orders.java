package shop;

import static shop.Problem.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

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

  Orders(JdbcTemplate db) {
    this.db = db;
  }

  record Line(int sid, int qty, int cents) {}

  record Checkout(String address, Integer coupon, List<Line> items) {}

  record Snapshot(int sid, String name, String spec, int art, int price, int qty) {}

  @Transactional
  public String create(long user, Checkout c, String key) {
    check(key.matches("[a-zA-Z0-9_-]{12,80}"), "请求编号无效");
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
    String signature = hash(address.length() + "#" + address + "#" + c.coupon + "#" + sorted);
    // Serialize checkouts by buyer, then lock inventory in increasing SKU order.
    db.queryForObject("select id from member where id=? for update", Long.class, user);
    var prior =
        db.queryForList(
            "select signature,id from purchase where uid=? and request_id=?", user, key);
    if (!prior.isEmpty()) {
      check(prior.getFirst().get("signature").equals(signature), "同一请求的结算内容发生变化");
      return prior.getFirst().get("id").toString();
    }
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
      check(s.price == l.cents, "价格有变化，请重新核对");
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
            + " purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,coupon)"
            + " values(?,?,?,?,'PENDING',?,?,?,?,?,?)",
        id,
        user,
        key,
        signature,
        address,
        subtotal,
        subtotal + freight - discount,
        freight,
        discount,
        c.coupon);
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
      db.update("update preference set qty=0 where uid=? and sid=?", user, s.sid);
    }
    event(id, "PENDING", user, "已锁定库存");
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
      if (!action.equals("pay")) db.update("update voucher set used_by=null where used_by=?", id);
    }
    event(
        id,
        next,
        user,
        Set.of("refund", "ship", "reject").contains(action)
            ? note
            : action.equals("pay") ? "模拟支付" : action.equals("accept") ? "模拟退款并回库" : "");
  }

  List<Map<String, Object>> list(long user, boolean seller) {
    var orders =
        db.queryForList(
            "select id,state,address,created,amount,subtotal,freight,discount,tracking,reason from"
                + " purchase "
                + (seller ? "" : "where uid=? ")
                + "order by created desc,id desc limit 200",
            seller ? new Object[] {} : new Object[] {user});
    if (orders.isEmpty()) return orders;
    // Two batched lookups regardless of the number of orders on screen.
    Object[] ids = orders.stream().map(row -> row.get("id")).toArray();
    String marks = String.join(",", Collections.nCopies(ids.length, "?"));
    var byOrder =
        java.util.stream.Collectors.groupingBy((Map<String, Object> row) -> row.get("oid"));
    var items =
        db
            .queryForList(
                "select l.*,f.stars from line_item l left join feedback f on f.oid=l.oid and"
                    + " f.sid=l.sid where l.oid in ("
                    + marks
                    + ") order by l.sid",
                ids)
            .stream()
            .collect(byOrder);
    var events =
        db
            .queryForList(
                "select oid,state,note,created from history where oid in ("
                    + marks
                    + ") order by id",
                ids)
            .stream()
            .collect(byOrder);
    for (var o : orders) {
      o.put("items", items.getOrDefault(o.get("id"), List.of()));
      o.put("events", events.getOrDefault(o.get("id"), List.of()));
    }
    return orders;
  }
}

@RestController
@RequestMapping("/api")
class Transactions {
  final Orders o;
  final Accounts a;

  Transactions(Orders o, Accounts a) {
    this.o = o;
    this.a = a;
  }

  @Scheduled(fixedDelay = 30000)
  void expire() {
    for (String id :
        a.jdbc()
            .queryForList(
                "select id from purchase where state='PENDING' and created<=? limit 100",
                String.class,
                LocalDateTime.now().minusMinutes(o.ttl()))) {
      try {
        o.change(0, true, id, "expire", "");
      } catch (Problem ignored) {
      }
    }
  }

  @PostMapping("/orders")
  Object create(
      HttpServletRequest r,
      @RequestHeader("Idempotency-Key") String key,
      @RequestBody Orders.Checkout c) {
    return Map.of("id", o.create(a.require(r, "BUYER"), c, key));
  }

  @GetMapping("/orders")
  Object orders(HttpServletRequest r, @RequestParam(defaultValue = "false") boolean seller) {
    return o.list(a.require(r, seller ? "SELLER" : "BUYER"), seller);
  }

  record Change(String note) {}

  @PostMapping("/orders/{id}/{action}")
  void change(
      HttpServletRequest r,
      @PathVariable String id,
      @PathVariable String action,
      @RequestBody Change c) {
    boolean seller = Set.of("ship", "accept", "reject").contains(action);
    o.change(a.require(r, seller ? "SELLER" : "BUYER"), seller, id, action, c.note);
  }

  record Review(int stars, String body) {}

  @PostMapping("/review/{id}/{sid}")
  void review(
      HttpServletRequest r, @PathVariable String id, @PathVariable int sid, @RequestBody Review v) {
    check(v.stars >= 1 && v.stars <= 5, "评分需为 1–5");
    check(
        a.jdbc()
                .update(
                    "insert into feedback(oid,sid,stars,body) select l.oid,l.sid,?,? from line_item"
                        + " l join purchase p on p.id=l.oid where p.uid=? and p.state='DONE' and"
                        + " l.oid=? and l.sid=?",
                    v.stars,
                    field(v.body, 300),
                    a.require(r, "BUYER"),
                    id,
                    sid)
            == 1,
        "仅可评价本人已完成的订单");
  }
}
