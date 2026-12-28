package shop;

import static shop.Problem.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import java.util.concurrent.Semaphore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Transactions {
  final Orders o;
  final Accounts a;

  private final Semaphore permits;

  Transactions(Orders o, Accounts a, @Value("${shop.checkout-capacity}") int capacity) {
    if (capacity < 1) throw new IllegalArgumentException("CHECKOUT_CAPACITY must be positive");
    permits = new Semaphore(capacity);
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
    long uid = a.require(r, "BUYER");
    if (!permits.tryAcquire()) throw new Problem(429, "当前结算繁忙，请稍后使用原请求重试");
    try {
      return Map.of("id", o.create(uid, c, key));
    } finally {
      permits.release();
    }
  }

  @PostMapping("/orders/resolve")
  Orders.Receipt resolve(HttpServletRequest r, @RequestHeader("Idempotency-Key") String key) {
    long uid = a.require(r, "BUYER");
    if (!permits.tryAcquire()) throw new Problem(429, "结算繁忙，请稍后再次核对");
    try {
      return o.resolve(uid, key);
    } finally {
      permits.release();
    }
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
