package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
class RestockController {
  private final Accounts accounts;

  RestockController(Accounts accounts) {
    this.accounts = accounts;
  }

  record Demand(int sid, int stock, long recent, long previous, long target, long gap) {}

  static Demand demand(int sid, int stock, long recent, long previous, int days) {
    // Give the latest week twice the weight. Keep a minimum five-unit display buffer.
    long target = Math.max(5, ((recent * 2 + previous) * days + 20) / 21);
    return new Demand(sid, stock, recent, previous, target, Math.max(0, target - stock));
  }

  static List<Demand> report(JdbcTemplate db, int days, LocalDateTime now) {
    return db
        .query(
            """
select s.id, s.stock,
coalesce(sum(case when o.created>=? then l.qty else 0 end),0) as recent,
coalesce(sum(case when o.created<? then l.qty else 0 end),0) as previous
from sku s join product p on s.pid=p.id
left join line_item l on l.sid=s.id
left join purchase o on o.id=l.oid and o.created>=? and o.created<=? and o.state in ('PAID','SHIPPED','DONE')
where p.visible=true group by s.id,s.stock
""",
            (rs, i) -> demand(rs.getInt(1), rs.getInt(2), rs.getLong(3), rs.getLong(4), days),
            now.minusDays(7),
            now.minusDays(7),
            now.minusDays(14),
            now)
        .stream()
        .sorted(
            Comparator.comparingLong(Demand::gap)
                .reversed()
                .thenComparingInt(Demand::stock)
                .thenComparingInt(Demand::sid))
        .toList();
  }

  @GetMapping("/api/operations/restock")
  List<Demand> restock(HttpServletRequest r, @RequestParam(defaultValue = "14") int days) {
    accounts.require(r, "SELLER");
    if (days < 1 || days > 60) throw new Problem(400, "备货周期为 1 到 60 天");
    return report(accounts.jdbc(), days, LocalDateTime.now());
  }
}
