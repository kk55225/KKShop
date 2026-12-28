package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@ShopTest
@Transactional
class GuideDatabaseTest {
  @Autowired JdbcTemplate db;
  @Autowired GuideController guide;
  static final LocalDateTime NOW = LocalDateTime.of(2021, 4, 18, 12, 30);

  @Test
  void onlyVisibleAvailableVariantsAreReturned() {
    db.update("update product set visible=true where id=1");
    db.update("update sku set stock=7 where id=2");
    db.update("update sku set stock=0 where id=1");
    var request = new GuideController.Request("耳机", null, false);
    var results = guide.find(null, request).picks();
    assertEquals(1, results.size());
    assertEquals(2, results.getFirst().sid());
    assertEquals(7, results.getFirst().stock());
    db.update("update product set visible=false where id=1");
    assertTrue(guide.find(null, request).picks().isEmpty());
  }

  private void order(String id, String state, int qty, LocalDateTime time) {
    db.update(
        "insert into"
            + " purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,created)"
            + " values(?,1,?,'test',?,'demo',100,100,0,0,?)",
        id,
        id,
        state,
        time);
    db.update(
        "insert into line_item(oid,sid,name,spec,art,qty,cents) values(?,1,'test','a',1,?,100)",
        id,
        qty);
  }

  @Test
  void paidDemandUsesTwoNonoverlappingWindowsAndSkipsRefunds() {
    db.update("update product set visible=true where id=1");
    db.update("update sku set stock=2 where id=1");
    order("new-1", "PAID", 4, NOW);
    order("new-2", "SHIPPED", 5, NOW.minusDays(7));
    order("old-1", "DONE", 6, NOW.minusDays(14));
    order("old-2", "DONE", 5, NOW.minusDays(14).minusSeconds(1));
    order("new-refund", "REFUNDED", 30, NOW.minusDays(3));
    order("new-pending", "PENDING", 30, NOW.minusDays(2));
    order("new-future", "PAID", 30, NOW.plusMinutes(1));
    var actual =
        RestockController.report(db, 14, NOW).stream()
            .filter(r -> r.sid() == 1)
            .findFirst()
            .orElseThrow();
    assertEquals(new RestockController.Demand(1, 2, 9, 6, 16, 14), actual);
    db.update("update product set visible=false where id=1");
    assertTrue(RestockController.report(db, 14, NOW).stream().noneMatch(r -> r.sid() == 1));
  }
}
