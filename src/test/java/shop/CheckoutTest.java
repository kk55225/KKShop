package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

@ShopTest
class CheckoutTest {
  @Autowired Orders orders;

  int stock(int sid) {
    return orders.jdbc().queryForObject("select stock from sku where id=?", Integer.class, sid);
  }

  Orders.Line line(int sid) {
    return new Orders.Line(
        sid,
        1,
        orders.jdbc().queryForObject("select cents from sku where id=?", Integer.class, sid));
  }

  Orders.Checkout cart(int sid) {
    return new Orders.Checkout("验收地址", null, List.of(line(sid)));
  }

  String submit(long u, Orders.Checkout c) {
    return orders.create(u, c, UUID.randomUUID().toString());
  }

  @Test
  void expiresAndReleases() {
    int old = stock(9);
    String id = submit(1, cart(9));
    orders
        .jdbc()
        .update(
            "update purchase set created=? where id=?",
            java.time.LocalDateTime.now().minusDays(1),
            id);
    assertThrows(Problem.class, () -> orders.change(1, false, id, "pay", ""));
    orders.change(0, true, id, "expire", "");
    assertEquals(old, stock(9));
    assertThrows(Problem.class, () -> orders.change(1, false, id, "cancel", ""));
  }

  @Test
  void rollback() {
    int old = stock(3);
    assertThrows(
        Problem.class,
        () -> submit(1, new Orders.Checkout("验收地址", null, List.of(line(3), line(72)))));
    assertEquals(old, stock(3));
  }

  @Test
  void lifecycle() {
    int old = stock(6);
    String id = submit(1, cart(6));
    assertThrows(Problem.class, () -> orders.change(3, false, id, "pay", ""));
    assertThrows(Problem.class, () -> orders.change(1, false, id, "finish", ""));
    orders.change(1, false, id, "pay", "");
    orders.change(2, true, id, "ship", "PK0001");
    orders.change(1, false, id, "finish", "");
    orders.change(1, false, id, "refund", "退货");
    orders.change(2, true, id, "accept", "");
    assertThrows(Problem.class, () -> orders.change(2, true, id, "accept", ""));
    assertEquals(old, stock(6));
  }

  @Test
  void retryAndCancel() throws Exception {
    var c = cart(7);
    int old = stock(7);
    try (var pool = Executors.newFixedThreadPool(16)) {
      var ids = new HashSet<String>();
      for (var f :
          pool.invokeAll(
              Collections.nCopies(
                  16, (Callable<String>) () -> orders.create(1, c, "repeated-request"))))
        ids.add(f.get());
      assertEquals(1, ids.size());
      assertEquals(old - 1, stock(7));
      assertThrows(Problem.class, () -> orders.create(1, cart(8), "repeated-request"));
      int ok = 0;
      for (var f :
          pool.invokeAll(
              Collections.nCopies(
                  8,
                  (Callable<Integer>)
                      () -> {
                        try {
                          orders.change(1, false, ids.iterator().next(), "cancel", "");
                          return 1;
                        } catch (Problem e) {
                          return 0;
                        }
                      }))) ok += f.get();
      assertEquals(1, ok);
      assertEquals(old, stock(7));
    }
  }

  @Test
  void closedKeyCannotCreateAnOrderOrAffectAnotherBuyer() {
    int old = stock(15);
    String key = UUID.randomUUID().toString();
    assertThrows(Problem.class, () -> orders.resolve(1, "short"));
    var receipt = orders.resolve(1, key);
    assertEquals(new Orders.Receipt("CLOSED", null, null), receipt);
    assertEquals(receipt, orders.resolve(1, key));
    assertThrows(Problem.class, () -> orders.create(1, cart(15), key));
    assertEquals(old, stock(15));
    orders
        .jdbc()
        .update(
            "insert into member(login,nickname,kind,passhash)"
                + " values('otherreceipt','other','BUYER','disabled')");
    long buyer =
        orders
            .jdbc()
            .queryForObject("select id from member where login='otherreceipt'", Long.class);
    String id = orders.create(buyer, cart(15), key);
    var found = new Orders.Receipt("FOUND", id, (long) line(15).cents() + 800);
    assertEquals(found, orders.resolve(buyer, key));
    assertEquals(receipt, orders.resolve(1, key));
    assertEquals(old - 1, stock(15));
    orders.change(buyer, false, id, "cancel", "");
    assertEquals(found, orders.resolve(buyer, key));
    assertEquals(old, stock(15));
  }

  @Test
  void racingSubmitAndResolutionAgreeOnOneOutcome() throws Exception {
    var body = cart(15);
    int old = stock(15);
    try (var pool = Executors.newFixedThreadPool(2)) {
      for (int i = 0; i < 12; i++) {
        var barrier = new CyclicBarrier(2);
        String key = UUID.randomUUID().toString();
        var submit =
            pool.submit(
                () -> {
                  barrier.await(5, TimeUnit.SECONDS);
                  try {
                    return orders.create(1, body, key);
                  } catch (Problem ex) {
                    assertTrue(ex.getMessage().contains("请求已关闭"));
                    return null;
                  }
                });
        var check =
            pool.submit(
                () -> {
                  barrier.await(5, TimeUnit.SECONDS);
                  return orders.resolve(1, key);
                });
        var receipt = check.get(12, TimeUnit.SECONDS);
        var id = submit.get(12, TimeUnit.SECONDS);
        assertEquals(receipt, orders.resolve(1, key));
        assertEquals(id, receipt.id());
        if (id == null) {
          assertEquals("CLOSED", receipt.outcome());
          assertThrows(Problem.class, () -> orders.create(1, body, key));
        } else {
          assertEquals("FOUND", receipt.outcome());
          assertEquals(id, orders.create(1, body, key));
          assertEquals(old - 1, stock(15));
          orders.change(1, false, id, "cancel", "");
        }
        assertEquals(old, stock(15));
      }
    }
  }

  @Test
  void limitedStock() throws Exception {
    var c = cart(1);
    assertEquals(10, stock(1));
    var ids = new ArrayList<Long>();
    for (int i = 0; i < 100; i++) {
      orders
          .jdbc()
          .update(
              "insert into member(login,nickname,kind,passhash) values(?,?,'BUYER','disabled')",
              "test" + i,
              "load");
      ids.add(
          orders
              .jdbc()
              .queryForObject("select id from member where login=?", Long.class, "test" + i));
    }
    try (var pool = Executors.newFixedThreadPool(20)) {
      var tasks =
          ids.stream()
              .map(
                  uid ->
                      (Callable<Integer>)
                          () -> {
                            try {
                              submit(uid, c);
                              return 1;
                            } catch (Problem e) {
                              assertEquals("库存不足", e.getMessage());
                              return 0;
                            }
                          })
              .toList();
      int ok = 0;
      for (var f : pool.invokeAll(tasks)) ok += f.get();
      assertEquals(10, ok);
      assertEquals(0, stock(1));
    }
  }
}
