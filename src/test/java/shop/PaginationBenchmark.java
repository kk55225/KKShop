package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

// Opt in with -Dtest=PaginationBenchmark. Create a private data set and roll it back.
@ShopTest
class PaginationBenchmark {
  @Autowired JdbcTemplate db;
  private static final String OFFSET =
      """
      SELECT id FROM purchase WHERE uid=?
       ORDER BY created DESC,id DESC LIMIT 20 OFFSET ?
      """;
  private static final String SEEK =
      """
      SELECT id FROM purchase WHERE uid=? AND (created<? OR (created=? AND id<?))
       ORDER BY created DESC,id DESC LIMIT 20
      """;
  private static final int COUNT = 50000, DEPTH = 45000, SAMPLES = 60;
  private long uid;
  private String anchor;

  private List<String> page(boolean seek) {
    if (!seek) return db.queryForList(OFFSET, String.class, uid, DEPTH);
    Timestamp at =
        db.queryForObject(
            "select created from purchase where uid=? and id=?", Timestamp.class, uid, anchor);
    return db.queryForList(SEEK, String.class, uid, at, at, anchor);
  }

  @Test
  @Transactional
  void compareSameKeys() {
    db.update(
        "insert into member(login,nickname,kind,passhash)"
            + " values('bench_member','benchmark','BUYER','disabled')");
    uid = db.queryForObject("select id from member where login='bench_member'", Long.class);
    LocalDateTime start = LocalDateTime.of(2025, 1, 1, 0, 0);
    db.batchUpdate(
        """
INSERT INTO purchase(id,uid,request_id,signature,state,address,subtotal,amount,freight,discount,created)
VALUES(?,?,?,'test','DONE','example',12000,12000,0,0,?)
""",
        IntStream.range(0, COUNT).boxed().toList(),
        500,
        (p, n) -> {
          p.setString(1, new UUID(0, n).toString());
          p.setLong(2, uid);
          p.setString(3, "req-" + n);
          p.setObject(4, start.plusSeconds(n / 10));
        });
    anchor =
        db.queryForObject(
            "SELECT id FROM purchase WHERE uid=? ORDER BY created DESC,id DESC LIMIT 1 OFFSET ?",
            String.class,
            uid,
            DEPTH - 1);
    var expected = page(false);
    assertEquals(20, expected.size());
    assertEquals(expected, page(true));
    long[][] times = new long[2][SAMPLES];
    for (int i = -10; i < SAMPLES; i++) {
      for (int j = 0; j < 2; j++) {
        int kind = (i + j) & 1;
        long before = System.nanoTime();
        var result = page(kind == 1);
        long elapsed = System.nanoTime() - before;
        assertEquals(expected, result);
        if (i >= 0) times[kind][i] = elapsed;
      }
    }
    for (int k = 0; k < 2; k++) {
      Arrays.sort(times[k]);
      System.out.printf(
          Locale.ROOT,
          "BENCHMARK %s rows=%d depth=%d samples=%d median_ms=%.3f p95_ms=%.3f%n",
          k == 0 ? "offset" : "cursor",
          COUNT,
          DEPTH,
          SAMPLES,
          (times[k][29] + times[k][30]) / 2000000.0,
          times[k][56] / 1000000.0);
    }
    if (db.queryForObject("select version()", String.class).startsWith("8.")) {
      var at =
          db.queryForObject(
              "select created from purchase where uid=? and id=?", Timestamp.class, uid, anchor);
      System.out.println(db.queryForObject("EXPLAIN ANALYZE " + OFFSET, String.class, uid, DEPTH));
      System.out.println(
          db.queryForObject("EXPLAIN ANALYZE " + SEEK, String.class, uid, at, at, anchor));
    }
  }
}
