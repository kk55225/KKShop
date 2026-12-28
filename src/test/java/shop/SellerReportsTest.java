package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

@ShopTest
@Transactional
class SellerReportsTest {
  @Autowired SellerReports reports;
  @Autowired JdbcTemplate db;
  static final LocalDate DAY = LocalDate.of(2020, 3, 1);

  void order(String id, int offset, String state, long amount) {
    db.update(
        "insert into"
            + " purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,created)"
            + " values(?,1,?,'test',?,'demo',?,?,0,0,?)",
        id,
        id,
        state,
        amount,
        amount,
        DAY.plusDays(offset).atStartOfDay());
  }

  @Test
  void calendarWindowCrossesLeapDayAndFillsGaps() {
    order("excluded", -60, "PAID", 100);
    order("first", -59, "PAID", 200);
    order("leap", -1, "DONE", 300);
    order("last", 0, "SHIPPED", 450);
    order("future", 1, "PAID", 600);
    var points = reports.snapshot(DAY).trend();
    assertEquals(60, points.size());
    assertEquals(200, points.getFirst().amount());
    assertEquals(new SellerReports.Point("2020-02-29", 300, 1), points.get(58));
    assertEquals(new SellerReports.Point("2020-03-01", 450, 1), points.getLast());
    assertEquals(950, points.stream().mapToLong(SellerReports.Point::amount).sum());
    assertEquals(0, points.get(50).orders());
  }

  @Test
  void separatesOpenTasksFromCurrentTurnover() {
    var before = reports.snapshot(DAY).summary();
    order("paid", 0, "PAID", 999);
    order("waiting", 0, "REQUESTED", 444);
    order("refunded", 0, "REFUNDED", 250);
    order("cancelled", 0, "CANCELLED", 200);
    var view = reports.snapshot(DAY);
    var after = view.summary();
    assertEquals(4, after.orders() - before.orders());
    assertEquals(999, after.amount() - before.amount());
    assertEquals(1, after.refunded() - before.refunded());
    assertEquals(1, after.awaitingShipment() - before.awaitingShipment());
    assertEquals(1, after.awaitingRefund() - before.awaitingRefund());
    assertEquals(new SellerReports.Point("2020-03-01", 999, 4), view.trend().getLast());
    assertTrue(view.rank().stream().allMatch(r -> r.units() > 0));
  }

  @Test
  void cursorSkipsNoMembersAndOnlyIncludesListFields() {
    long base = db.queryForObject("select max(id) from member", Long.class);
    for (int i = 0; i < 51; i++)
      db.update(
          "insert into member(login,nickname,kind,passhash) values(?,'qa','BUYER','test')",
          "page" + i);
    var first = reports.membersAfter(base);
    assertEquals(50, first.rows().size());
    assertNotNull(first.next());
    assertEquals("page49", first.rows().getLast().get("login"));
    assertFalse(first.rows().getFirst().containsKey("passhash"));
    assertFalse(first.rows().getFirst().containsKey("address"));
    var last = reports.membersAfter(first.next());
    assertNull(last.next());
    assertEquals(1, last.rows().size());
    assertEquals("page50", last.rows().getFirst().get("login"));
  }
}
