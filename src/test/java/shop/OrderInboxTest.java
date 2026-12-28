package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

@ShopTest
class OrderInboxTest {
  @Autowired Orders orders;
  @Autowired OrderInbox inbox;
  @Autowired JdbcTemplate db;

  @Test
  void concurrentRedeliveryDoesNotDuplicateOrResetSeen() throws Exception {
    int cents = db.queryForObject("select cents from sku where id=54", Integer.class);
    String id =
        orders.create(
            3,
            new Orders.Checkout("示例路", null, List.of(new Orders.Line(54, 1, cents))),
            UUID.randomUUID().toString());
    long event = db.queryForObject("select id from history where oid=?", Long.class, id);
    try (var pool = Executors.newFixedThreadPool(8)) {
      for (var f :
          pool.invokeAll(
              Collections.nCopies(
                  12,
                  (Callable<Void>)
                      () -> {
                        inbox.deliver(event);
                        return null;
                      }))) f.get();
    }
    assertEquals(1, inbox.recent(3).stream().filter(n -> n.get("oid").equals(id)).count());
    assertThrows(Problem.class, () -> inbox.markRead(1, event));
    inbox.markRead(3, event);
    inbox.deliver(event);
    assertEquals(
        true,
        db.queryForObject("select seen from order_notice where event_id=?", Boolean.class, event));
    assertThrows(IllegalArgumentException.class, () -> inbox.deliver(-1));
  }
}
