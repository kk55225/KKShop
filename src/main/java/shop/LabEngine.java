package shop;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import java.util.function.BooleanSupplier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * A deliberately small transaction model. No application DataSource, arbitrary SQL or URL is
 * accepted.
 */
final class LabEngine {
  enum Strategy {
    CONDITIONAL,
    LOCK,
    VERSION
  }

  enum Scenario {
    NORMAL,
    ROLLBACK,
    RETRY,
    REDELIVER
  }

  record Plan(
      int buyers, int stock, int parallelism, Scenario scenario, List<Strategy> strategies) {
    Plan {
      if (buyers < 1
          || buyers > 1000
          || stock < 1
          || stock > 1000
          || parallelism < 1
          || parallelism > Math.min(32, buyers)
          || scenario == null
          || strategies == null
          || strategies.isEmpty()
          || strategies.stream().anyMatch(Objects::isNull)
          || strategies.size() > 3
          || new HashSet<>(strategies).size() != strategies.size())
        throw new Problem(400, "请检查实验参数，买家和库存为 1–1000，并发不超过买家数和 32，策略不可重复");
      strategies = List.copyOf(strategies);
    }
  }

  record Sale(
      int sequence,
      int buyer,
      int remaining,
      long elapsedUs,
      long latencyUs,
      int conflicts,
      boolean rolledBack,
      boolean retried,
      int duplicates) {}

  record Result(
      Strategy strategy,
      int orders,
      int stock,
      int rejected,
      int notices,
      int rollbacks,
      int replays,
      int duplicates,
      int conflicts,
      long durationUs,
      long p50Us,
      long p95Us,
      long p99Us,
      boolean balanced,
      List<Sale> sales) {}

  private record Outcome(
      int sequence,
      int buyer,
      long end,
      long latency,
      int conflicts,
      boolean rollback,
      boolean retry,
      int duplicates) {}

  private static class Tally {
    int conflicts;
    boolean rollback;
  }

  private static JdbcTemplate jdbc(Connection c) {
    return new JdbcTemplate(new SingleConnectionDataSource(c, true));
  }

  private static void create(JdbcTemplate db, int stock) {
    db.execute(
        "create table inventory(id int primary key, available int not null check(available>=0), rev"
            + " int not null)");
    db.execute(
        "create table receipt(buyer int primary key, seq int unique not null, remaining int not"
            + " null)");
    db.execute("create table notice(seq int primary key references receipt(seq))");
    db.update("insert into inventory values(1,?,0)", stock);
  }

  // A miss on a version comparison is not evidence of a sell-out. Read again.
  private static int claim(
      JdbcTemplate db, Connection c, Strategy strategy, Tally tally, BooleanSupplier stop)
      throws SQLException {
    for (; ; ) {
      checkStop(stop);
      if (strategy == Strategy.CONDITIONAL) {
        if (db.update(
                "update inventory set available=available-1, rev=rev+1 where id=1 and available>0")
            == 0) return 0;
        return db.queryForObject("select rev from inventory where id=1", Integer.class);
      }
      int[] row =
          db.queryForObject(
              "select available, rev from inventory where id=1"
                  + (strategy == Strategy.LOCK ? " for update" : ""),
              (rs, i) -> new int[] {rs.getInt(1), rs.getInt(2)});
      if (row[0] == 0) return 0;
      if (strategy == Strategy.LOCK) {
        db.update("update inventory set available=available-1, rev=rev+1 where id=1");
        return row[1] + 1;
      }
      if (db.update(
              "update inventory set available=available-1, rev=rev+1 where id=1 and available>0 and"
                  + " rev=?",
              row[1])
          == 1) return row[1] + 1;
      c.rollback();
      tally.conflicts++;
    }
  }

  private static int submit(
      Connection c,
      JdbcTemplate db,
      Plan plan,
      Strategy strategy,
      int buyer,
      Tally tally,
      BooleanSupplier stop)
      throws SQLException {
    for (; ; ) {
      checkStop(stop);
      var prior = db.queryForList("select seq from receipt where buyer=?", Integer.class, buyer);
      if (!prior.isEmpty()) {
        c.commit();
        return prior.getFirst();
      }
      int sequence = claim(db, c, strategy, tally, stop);
      if (sequence == 0) {
        c.rollback();
        return 0;
      }
      if (plan.scenario == Scenario.ROLLBACK && !tally.rollback) {
        c.rollback();
        tally.rollback = true;
        continue;
      }
      db.update(
          "insert into receipt(buyer,seq,remaining) select ?,rev,available from inventory where"
              + " id=1",
          buyer);
      c.commit();
      return sequence;
    }
  }

  private static Outcome execute(
      Connection c, JdbcTemplate db, Plan p, Strategy strategy, int buyer, BooleanSupplier stop)
      throws SQLException {
    long start = System.nanoTime();
    Tally tally = new Tally();
    try {
      int seq = submit(c, db, p, strategy, buyer, tally, stop);
      boolean retry = seq > 0 && p.scenario == Scenario.RETRY;
      if (retry && submit(c, db, p, strategy, buyer, tally, stop) != seq)
        throw new IllegalStateException("Replay did not return original receipt");
      int duplicates = 0;
      if (seq > 0) {
        int deliveries = p.scenario == Scenario.REDELIVER ? 3 : 1;
        for (int i = 0; i < deliveries; i++) {
          try {
            db.update("insert into notice(seq) values(?)", seq);
            c.commit();
          } catch (org.springframework.dao.DuplicateKeyException alreadySeen) {
            c.rollback();
            duplicates++;
          }
        }
      }
      long end = System.nanoTime();
      return new Outcome(
          seq, buyer, end, end - start, tally.conflicts, tally.rollback, retry, duplicates);
    } catch (RuntimeException | SQLException e) {
      c.rollback();
      throw e;
    }
  }

  static Result run(Plan p, Strategy strategy, BooleanSupplier stop, AtomicInteger completed)
      throws Exception {
    checkStop(stop);
    String url =
        "jdbc:h2:mem:trial_"
            + UUID.randomUUID()
            + ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;LOCK_TIMEOUT=5000;DB_CLOSE_DELAY=0";
    try (Connection anchor = DriverManager.getConnection(url)) {
      var db = jdbc(anchor);
      create(db, p.stock);
      var outcomes = new Outcome[p.buyers];
      var next = new AtomicInteger();
      var connections = new ArrayList<Connection>();
      long started, finished;
      try {
        for (int i = 0; i < p.parallelism; i++) {
          var worker = DriverManager.getConnection(url);
          connections.add(worker);
          worker.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
          worker.setAutoCommit(false);
        }
        try (var workers = Executors.newVirtualThreadPerTaskExecutor()) {
          var tasks = new ArrayList<Callable<Void>>();
          var ready = new CountDownLatch(connections.size());
          var gate = new CountDownLatch(1);
          for (var c : connections) {
            var local = jdbc(c);
            tasks.add(
                () -> {
                  ready.countDown();
                  gate.await();
                  for (int i = next.getAndIncrement(); i < p.buyers; i = next.getAndIncrement()) {
                    outcomes[i] = execute(c, local, p, strategy, i + 1, stop);
                    completed.incrementAndGet();
                  }
                  return null;
                });
          }
          var futures = tasks.stream().map(workers::submit).toList();
          try {
            ready.await();
            started = System.nanoTime();
          } finally {
            gate.countDown();
          }
          for (var task : futures) task.get();
          finished = System.nanoTime();
        }
      } finally {
        for (Connection worker : connections)
          try {
            worker.close();
          } catch (SQLException ignored) {
          }
      }
      checkStop(stop);
      long[] latency = Arrays.stream(outcomes).mapToLong(o -> o.latency / 1000).sorted().toArray();
      int rolled = 0, retries = 0, duplicates = 0, conflicts = 0, rejected = 0;
      for (var o : outcomes) {
        if (o.rollback) rolled++;
        if (o.retry) retries++;
        if (o.sequence == 0) rejected++;
        duplicates += o.duplicates;
        conflicts += o.conflicts;
      }
      List<Sale> sales =
          db.query(
              "select seq,buyer,remaining from receipt order by seq",
              (rs, i) -> {
                var o = outcomes[rs.getInt(2) - 1];
                if (o.sequence != rs.getInt(1))
                  throw new IllegalStateException("Receipt does not match response");
                return new Sale(
                    o.sequence,
                    o.buyer,
                    rs.getInt(3),
                    (o.end - started) / 1000,
                    o.latency / 1000,
                    o.conflicts,
                    o.rollback,
                    o.retry,
                    o.duplicates);
              });
      int remaining = db.queryForObject("select available from inventory", Integer.class);
      int notices = db.queryForObject("select count(*) from notice", Integer.class);
      int sold = sales.size();
      boolean ok =
          sold == Math.min(p.stock, p.buyers)
              && remaining + sold == p.stock
              && sold == notices
              && sold + rejected == p.buyers
              && (p.scenario != Scenario.RETRY || retries == sold)
              && (p.scenario != Scenario.REDELIVER || duplicates == 2 * sold);
      for (int i = 0; i < sold; i++) {
        Sale s = sales.get(i);
        ok &=
            s.sequence == i + 1
                && s.remaining == p.stock - i - 1
                && (p.scenario != Scenario.ROLLBACK || s.rolledBack);
      }
      return new Result(
          strategy,
          sold,
          remaining,
          rejected,
          notices,
          rolled,
          retries,
          duplicates,
          conflicts,
          (finished - started) / 1000,
          quantile(latency, 50),
          quantile(latency, 95),
          quantile(latency, 99),
          ok,
          List.copyOf(sales));
    }
  }

  private static long quantile(long[] sorted, int percentile) {
    return sorted[(sorted.length * percentile + 99) / 100 - 1];
  }

  private static void checkStop(BooleanSupplier stop) {
    if (stop.getAsBoolean() || Thread.currentThread().isInterrupted())
      throw new CancellationException();
  }
}
