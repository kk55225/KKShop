package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@ShopTest
@Transactional
class ReconciliationTest {
  @Autowired Reconciliation ops;
  @Autowired OrderInbox inbox;
  @Autowired JdbcTemplate db;
  @Autowired Orders orders;

  private Map<String, Long> issues() {
    var errors = new HashMap<String, Long>();
    ops.inspect().checks().forEach(c -> errors.put(c.code(), c.errors()));
    return errors;
  }

  private String purchase() {
    int price = db.queryForObject("select cents from sku where id=27", Integer.class);
    return orders.create(
        1,
        new Orders.Checkout("QA", null, List.of(new Orders.Line(27, 1, price))),
        UUID.randomUUID().toString());
  }

  @Test
  void validOrderIsBalancedAndDriftIsDetectedWithoutAutoCorrection() {
    var before = issues();
    String id = purchase();
    orders.change(1, false, id, "pay", "");
    orders.change(1, false, id, "refund", "QA");
    assertEquals(before, issues());
    orders.change(2, true, id, "accept", "");
    assertEquals(before, issues());
    db.update("update sku set stock=stock+1,sold=sold+2 where id=27");
    db.update("update purchase set state='DONE',amount=amount+1,discount=1 where id=?", id);
    db.update("update flash_sale set remaining=remaining-1 where id=1");
    var after = issues();
    for (String code : List.of("stock", "sold", "money", "sale", "history", "voucher")) {
      assertEquals(before.get(code) + 1, after.get(code), code);
    }
    assertEquals(after, issues());
  }

  @Test
  void replayIsAuditedAndOnlyAvailableOncePerUnreceivedPublication() {
    String id = purchase();
    long event = db.queryForObject("select id from history where oid=?", Long.class, id);
    db.update("update history set published=true,published_at=current_timestamp where id=?", event);
    assertThrows(Problem.class, () -> ops.replay(2, event));
    db.update(
        "update history set published_at=? where id=?", LocalDateTime.now().minusMinutes(3), event);
    assertTrue(ops.inspect().delivery().missing().stream().anyMatch(m -> m.id() == event));
    ops.replay(2, event);
    assertFalse(
        db.queryForObject("select published from history where id=?", Boolean.class, event));
    assertEquals(
        1,
        db.queryForObject(
            "select count(*) from audit where actor=2 and action_name=?",
            Integer.class,
            "补发订单通知 #" + event));
    assertThrows(Problem.class, () -> ops.replay(2, event));
    inbox.deliver(event);
    assertEquals(
        1,
        db.queryForObject(
            "select count(*) from order_notice where event_id=?", Integer.class, event));
    db.update(
        "update history set published=true,published_at=? where id=?",
        LocalDateTime.now().minusMinutes(2),
        event);
    assertThrows(Problem.class, () -> ops.replay(2, event));
    assertTrue(ops.inspect().delivery().missing().stream().noneMatch(m -> m.id() == event));
  }
}
