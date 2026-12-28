package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@ShopTest
class FlashSaleTest {
  @Autowired Orders orders;
  @Autowired FlashSales sales;
  @Autowired JdbcTemplate db;

  int number(String query, Object... args) {
    return db.queryForObject(query, Integer.class, args);
  }

  int stock(int sid) {
    return number("select stock from sku where id=?", sid);
  }

  int remaining(long sale) {
    return number("select remaining from flash_sale where id=?", sale);
  }

  long offer(int sid, int quota) {
    sales.launch(2, new FlashSales.Offer(sid, 4900, quota, 30));
    return db.queryForObject("select max(id) from flash_sale where sid=?", Long.class, sid);
  }

  Orders.Checkout checkout(int sid, long sale) {
    return new Orders.Checkout("示例路", null, List.of(new Orders.Line(sid, 1, 4900)), sale);
  }

  String key() {
    return UUID.randomUUID().toString();
  }

  @Test
  void sixtyBuyersShareSevenPlaces() throws Exception {
    int sid = 62, initial = stock(sid);
    long sale = offer(sid, 7);
    var cart = checkout(sid, sale);
    var tasks = new ArrayList<Callable<Integer>>();
    for (int n = 0; n < 60; n++) {
      String login = "flash" + n;
      db.update(
          "insert into member(login,nickname,kind,passhash) values(?,'test','BUYER','disabled')",
          login);
      long uid = db.queryForObject("select id from member where login=?", Long.class, login);
      tasks.add(
          () -> {
            try {
              orders.create(uid, cart, key());
              return 1;
            } catch (Problem e) {
              assertTrue(e.getMessage().contains("售罄"));
              return 0;
            }
          });
    }
    try (var pool = Executors.newFixedThreadPool(16)) {
      int accepted = 0;
      for (var result : pool.invokeAll(tasks)) accepted += result.get();
      assertEquals(7, accepted);
    }
    assertEquals(initial - 7, stock(sid));
    assertEquals(0, remaining(sale));
    assertEquals(7, number("select count(*) from sale_claim where sale_id=?", sale));
    assertEquals(7, number("select count(*) from purchase where sale_id=? and amount=5700", sale));
  }

  @Test
  void retriesLimitsAndReleases() {
    int sid = 61, initial = stock(sid);
    long sale = offer(sid, 3);
    String key = key();
    var cart = checkout(sid, sale);
    db.update("insert into preference(uid,sid,qty) values(1,?,2)", sid);
    String id = orders.create(1, cart, key);
    assertEquals(id, orders.create(1, cart, key));
    assertEquals(2, number("select qty from preference where uid=1 and sid=?", sid));
    assertThrows(Problem.class, () -> orders.create(1, cart, key()));
    assertThrows(Problem.class, () -> orders.create(1, checkout(sid, sale + 1), key));
    assertEquals(2, remaining(sale));
    orders.change(1, false, id, "cancel", "");
    assertEquals(3, remaining(sale));
    id = orders.create(1, cart, key());
    orders.change(0, true, id, "expire", "");
    assertEquals(3, remaining(sale));
    id = orders.create(1, cart, key());
    orders.change(1, false, id, "pay", "");
    orders.change(1, false, id, "refund", "不合适");
    orders.change(2, true, id, "accept", "");
    assertEquals(initial, stock(sid));
    assertEquals(3, remaining(sale));
    assertEquals(0, number("select count(*) from sale_claim where sale_id=?", sale));
  }

  @Test
  void priceTimeAndStockAreAuthoritative() {
    int sid = 63, initial = stock(sid);
    long sale = offer(sid, 3);
    var cart = checkout(sid, sale);
    assertThrows(Problem.class, () -> offer(sid, 1));
    assertThrows(
        Problem.class,
        () -> orders.create(1, new Orders.Checkout("示例路", 1, cart.items(), sale), key()));
    assertThrows(
        Problem.class,
        () ->
            orders.create(
                1,
                new Orders.Checkout("示例路", null, List.of(new Orders.Line(sid, 1, 1)), sale),
                key()));
    assertThrows(Problem.class, () -> orders.create(1, checkout(sid + 1, sale), key()));
    db.update("update sku set stock=0 where id=?", sid);
    assertThrows(Problem.class, () -> orders.create(1, cart, key()));
    assertEquals(3, remaining(sale));
    db.update("update sku set stock=? where id=?", initial, sid);
    db.update("update flash_sale set ends_ms=1 where id=?", sale);
    assertThrows(Problem.class, () -> orders.create(1, cart, key()));
    long second = offer(sid, 2);
    var newCart = checkout(sid, second);
    var key = key();
    var id = orders.create(1, newCart, key);
    sales.stop(2, second);
    assertThrows(Problem.class, () -> orders.create(3, newCart, key()));
    assertEquals(id, orders.create(1, newCart, key));
    assertEquals(initial - 1, stock(sid));
  }
}
