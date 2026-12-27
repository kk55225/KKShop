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
class OrderQueryTest {
  @Autowired JdbcTemplate db;
  @Autowired OrderQuery query;
  private static final LocalDateTime DAY = LocalDateTime.of(2020, 4, 10, 10, 0);

  private void insert(String id, long user, String state, LocalDateTime time, long cents) {
    db.update(
        """
INSERT INTO purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,created)
VALUES (?,?,?,'test',?,'demo',?,?,0,0,?)
""",
        id,
        user,
        id,
        state,
        cents,
        cents,
        time);
  }

  @Test
  void aggregatesByCalendarDateAndStateWithoutLosingCents() {
    insert("sale-a", 1, "PAID", DAY, 2000);
    insert("sale-b", 1, "PAID", DAY.plusSeconds(2), 3500);
    insert("sale-c", 3, "CANCELLED", DAY.plusHours(1), 799);
    insert("sale-d", 3, "PAID", DAY.plusDays(1), 999);
    var daily = SalesReport.daily(db).stream().filter(x -> x.dt().startsWith("2020-04-")).toList();
    assertEquals(
        List.of(
            new SalesReport.DailySales("2020-04-10", "CANCELLED", 1, 799),
            new SalesReport.DailySales("2020-04-10", "PAID", 2, 5500),
            new SalesReport.DailySales("2020-04-11", "PAID", 1, 999)),
        daily);
  }

  @Test
  void searchesBeforeLimitingAndReturnsEveryLineOfAnOlderOrder() {
    insert("window-original", 1, "PAID", DAY, 4000);
    for (int i = 1; i <= 201; i++)
      insert("window-later-" + i, 3, "CANCELLED", DAY.plusSeconds(i), 1000);
    for (int sid : List.of(1, 2)) {
      db.update(
          "INSERT INTO line_item(oid,sid,name,spec,art,qty,cents)"
              + " VALUES('window-original',?,?,'a',1,1,2000)",
          sid,
          sid == 1 ? "限定 50%_款" : "附赠品");
    }
    var byState = query.find(2, true, "PAID", "window-", "", 10);
    assertEquals(1, byState.rows().size());
    var byName = query.find(2, true, "", "50%_款", "", 1);
    assertEquals(byState, byName);
    assertEquals(2, byName.rows().getFirst().items().size());
    assertEquals("window-original", byName.rows().getFirst().id());
    assertTrue(query.find(2, true, "", "50%款", "", 10).rows().isEmpty());
    assertTrue(query.find(3, false, "", "window-original", "", 10).rows().isEmpty());
    assertThrows(Problem.class, () -> query.find(3, false, "", "", "window-original", 10));
  }

  @Test
  void tiedTimestampsAndIncomingOrdersDoNotRepeatOrSkipRows() {
    for (int i = 0; i < 11; i++) insert("tie-" + (10 + i), 1, "PAID", DAY, 100);
    List<String> actual = new ArrayList<>();
    var page = query.find(1, false, "PAID", "tie-", "", 4);
    assertEquals("tie-17", page.nextCursor());
    insert("tie-21", 1, "PAID", DAY.plusSeconds(1), 100);
    db.update("UPDATE purchase SET state='SHIPPED' WHERE id=?", page.nextCursor());
    for (int n = 0; n < 3; n++) {
      actual.addAll(page.rows().stream().map(OrderQuery.Order::id).toList());
      if (page.nextCursor() == null) break;
      page = query.find(1, false, "PAID", "tie-", page.nextCursor(), 4);
    }
    assertNull(page.nextCursor());
    assertEquals(11, actual.size());
    for (int i = 0; i < 11; i++) assertEquals("tie-" + (20 - i), actual.get(i));
  }

  @Test
  void validatesPagingAndFilterInputs() {
    for (int size : List.of(0, -1, 201))
      assertEquals(
          400, assertThrows(Problem.class, () -> query.find(2, true, "", "", "", size)).code);
    assertThrows(Problem.class, () -> query.find(2, true, "LOST", "", "", 1));
    assertThrows(Problem.class, () -> query.find(2, true, "", "", "absent", 1));
    assertThrows(Problem.class, () -> query.find(2, true, "", "x".repeat(81), "", 1));
  }
}
