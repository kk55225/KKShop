package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.*;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class SellerReports {
  private final Accounts accounts;
  private final JdbcTemplate db;

  SellerReports(Accounts accounts) {
    this.accounts = accounts;
    this.db = accounts.jdbc();
  }

  record Summary(
      long orders, long amount, long refunded, long awaitingShipment, long awaitingRefund) {}

  record Point(String date, long amount, long orders) {}

  record Ranked(String name, int art, long units) {}

  record Overview(String today, Summary summary, List<Point> trend, List<Ranked> rank) {}

  @GetMapping("/operations/overview")
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  Overview overview(HttpServletRequest request) {
    accounts.require(request, "SELLER");
    return snapshot(LocalDate.now());
  }

  Overview snapshot(LocalDate today) {
    var summary =
        db.queryForObject(
            """
            select count(*),
            coalesce(sum(case when state in ('PAID','SHIPPED','DONE') then amount else 0 end), 0),
            count(case when state='REFUNDED' then 1 end),
            count(case when state='PAID' then 1 end),
            count(case when state='REQUESTED' then 1 end)
            from purchase
            """,
            (r, i) ->
                new Summary(r.getLong(1), r.getLong(2), r.getLong(3), r.getLong(4), r.getLong(5)));
    // A single bounded series serves the 7- and 30-day views, including their previous periods.
    LocalDate start = today.minusDays(59);
    var rows =
        db.query(
            """
            select cast(created as date) as dt,
            sum(case when state in ('PAID','SHIPPED','DONE') then amount else 0 end),count(*)
            from purchase where created >= ? and created < ?
            group by cast(created as date)
            """,
            (r, i) ->
                new Point(r.getObject(1, LocalDate.class).toString(), r.getLong(2), r.getLong(3)),
            start.atStartOfDay(),
            today.plusDays(1).atStartOfDay());
    var byDate = new HashMap<String, Point>();
    for (var row : rows) byDate.put(row.date(), row);
    var trend =
        start
            .datesUntil(today.plusDays(1))
            .map(LocalDate::toString)
            .map(d -> byDate.getOrDefault(d, new Point(d, 0, 0)))
            .toList();
    var rank =
        db.query(
            """
            select p.name,p.art,sum(s.sold) as units from sku s join product p on p.id=s.pid
            group by p.id,p.name,p.art having sum(s.sold)>0 order by units desc,p.id limit 10
            """,
            (r, i) -> new Ranked(r.getString(1), r.getInt(2), r.getLong(3)));
    return new Overview(today.toString(), summary, trend, rank);
  }

  @GetMapping("/management/log/{section}")
  List<Map<String, Object>> log(HttpServletRequest request, @PathVariable String section) {
    accounts.require(request, "SELLER");
    return records(section);
  }

  private List<Map<String, Object>> records(String section) {
    return switch (section) {
      case "audit" -> db.queryForList("select * from audit order by id desc limit 100");
      case "stock" ->
          db.queryForList(
              "select i.*,p.name,s.spec from inventory_log i join sku s on i.sid=s.id join product"
                  + " p on p.id=s.pid order by i.id desc limit 200");
      default -> throw new Problem(400, "未知记录类型");
    };
  }

  record Members(List<Map<String, Object>> rows, Long next) {}

  @GetMapping("/management/members")
  Members members(HttpServletRequest request, @RequestParam(defaultValue = "0") long after) {
    accounts.require(request, "ADMIN");
    if (after < 0) throw new Problem(400, "会员游标无效");
    return membersAfter(after);
  }

  Members membersAfter(long after) {
    var rows =
        db.queryForList(
            "select id,nickname,login,kind,enabled from member where id>? order by id limit 51",
            after);
    if (rows.size() <= 50) return new Members(rows, null);
    return new Members(rows.subList(0, 50), ((Number) rows.get(49).get("id")).longValue());
  }

  // Compatibility for existing clients. The current seller app requests one section at a time.
  @GetMapping("/management")
  Object management(HttpServletRequest r) {
    long u = accounts.require(r, "SELLER");
    boolean admin = accounts.profile(u).get("kind").equals("ADMIN");
    return Map.of(
        "members",
        admin
            ? db.queryForList("select id,nickname,login,kind,enabled from member order by id")
            : List.of(),
        "audit",
        records("audit"),
        "stock",
        records("stock"),
        "today",
        LocalDate.now().toString(),
        "sales",
        SalesReport.daily(db),
        "rank",
        db.queryForList(
            "select p.name,sum(s.sold) as units from sku s join product p on p.id=s.pid group by"
                + " p.id,p.name order by units desc limit 10"));
  }
}
