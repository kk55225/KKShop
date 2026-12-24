package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    properties = {
      "spring.datasource.url=${TEST_DB_URL:jdbc:h2:mem:test;MODE=MySQL;DATABASE_TO_LOWER=TRUE;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=20000}",
      "spring.datasource.username=${TEST_DB_USER:sa}",
      "spring.datasource.password=${TEST_DB_PASSWORD:}",
      "shop.demo=true",
      "shop.redis=false",
      "shop.rabbit=false"
    })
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
