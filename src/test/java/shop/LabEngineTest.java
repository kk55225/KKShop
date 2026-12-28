package shop;

import static org.junit.jupiter.api.Assertions.*;
import static shop.LabEngine.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class LabEngineTest {
  static final List<Strategy> ALL = List.of(Strategy.values());

  @ParameterizedTest
  @EnumSource(Scenario.class)
  void sameConstraintsAcrossAllStrategies(Scenario scenario) throws Exception {
    var plan = new Plan(96, 24, 12, scenario, ALL);
    var completed = new AtomicInteger();
    for (var strategy : ALL) {
      var r = run(plan, strategy, () -> false, completed);
      assertTrue(r.balanced(), strategy.name());
      assertEquals(24, r.orders());
      assertEquals(0, r.stock());
      assertEquals(72, r.rejected());
      assertEquals(24, r.notices());
      assertEquals(24, r.sales().stream().map(Sale::buyer).distinct().count());
      assertEquals(23, r.sales().getFirst().remaining());
      assertEquals(0, r.sales().getLast().remaining());
      assertTrue(r.p99Us() >= r.p95Us() && r.p95Us() >= r.p50Us());
      assertEquals(scenario == Scenario.RETRY ? 24 : 0, r.replays());
      assertEquals(scenario == Scenario.REDELIVER ? 48 : 0, r.duplicates());
      if (scenario == Scenario.ROLLBACK) assertTrue(r.rollbacks() >= 24);
      if (strategy != Strategy.VERSION) assertEquals(0, r.conflicts());
    }
    assertEquals(288, completed.get());
  }

  @Test
  void abundantStockAndSingleWorker() throws Exception {
    var p = new Plan(5, 10, 1, Scenario.NORMAL, ALL);
    for (var s : ALL) {
      var r = run(p, s, () -> false, new AtomicInteger());
      assertEquals(5, r.stock());
      assertEquals(0, r.rejected());
      assertEquals(0, r.conflicts());
      assertTrue(r.balanced());
    }
  }

  @Test
  void rejectUnboundedOrAmbiguousRuns() {
    assertThrows(Problem.class, () -> new Plan(1001, 1, 1, Scenario.NORMAL, ALL));
    assertThrows(Problem.class, () -> new Plan(1, 0, 1, Scenario.NORMAL, ALL));
    assertThrows(Problem.class, () -> new Plan(2, 1, 3, Scenario.NORMAL, ALL));
    assertThrows(Problem.class, () -> new Plan(40, 10, 33, Scenario.NORMAL, ALL));
    assertThrows(
        Problem.class,
        () -> new Plan(40, 10, 1, Scenario.NORMAL, Collections.nCopies(2, Strategy.LOCK)));
    assertThrows(
        Problem.class,
        () -> new Plan(40, 10, 1, Scenario.NORMAL, Arrays.asList(Strategy.LOCK, null)));
    assertThrows(Problem.class, () -> new Plan(40, 10, 1, Scenario.NORMAL, List.of()));
  }

  @Test
  void onlyLastEightTrialsSurviveAndAreReproducible() throws Exception {
    var lab = new LabService();
    var plan = new Plan(2, 3, 1, Scenario.RETRY, List.of(Strategy.LOCK));
    String first = null;
    for (int i = 0; i < 9; i++) {
      String id = lab.start(7, plan).id();
      if (i == 0) first = id;
      for (int n = 0; n < 500 && lab.get(7, id).state() == LabService.State.RUNNING; n++)
        Thread.sleep(10);
      var result = lab.get(7, id);
      assertEquals(LabService.State.DONE, result.state());
      assertEquals(2, result.completed());
      assertTrue(result.results().getFirst().balanced());
      assertEquals(id, lab.recent(7).getFirst().id());
    }
    assertEquals(8, lab.recent(7).size());
    String expired = first;
    assertEquals(404, assertThrows(Problem.class, () -> lab.get(7, expired)).code);
  }

  @Test
  void oneRunPerInstanceAndNoCrossOwnerAccess() throws Exception {
    var lab = new LabService();
    var plan = new Plan(1000, 1000, 2, Scenario.ROLLBACK, ALL);
    String id;
    synchronized (lab) {
      id = lab.start(2, plan).id();
      assertEquals(429, assertThrows(Problem.class, () -> lab.start(2, plan)).code);
      assertTrue(lab.recent(1).isEmpty());
      assertEquals(404, assertThrows(Problem.class, () -> lab.get(1, id)).code);
      assertThrows(Problem.class, () -> lab.cancel(1, id));
      lab.cancel(2, id);
    }
    for (int n = 0; n < 500 && lab.get(2, id).state() == LabService.State.RUNNING; n++)
      Thread.sleep(10);
    assertEquals(LabService.State.CANCELLED, lab.get(2, id).state());
    assertEquals(0, lab.get(2, id).results().size());
  }
}
