package shop;

import java.time.LocalDate;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** Gross order totals by creation day and current state, in integer cents. */
final class SalesReport {
  private SalesReport() {}

  record DailySales(String dt, String state, long orders_count, long total) {}

  static List<DailySales> daily(JdbcTemplate db) {
    // Keep the selected grouping key identical to GROUP BY. Format only after aggregation.
    return db.query(
        """
        SELECT CAST(created AS DATE) AS dt, state, COUNT(*) AS orders_count, SUM(amount) AS total
        FROM purchase
        GROUP BY CAST(created AS DATE), state
        ORDER BY dt, state
        """,
        (row, i) ->
            new DailySales(
                row.getObject("dt", LocalDate.class).toString(),
                row.getString("state"),
                row.getLong("orders_count"),
                row.getLong("total")));
  }
}
