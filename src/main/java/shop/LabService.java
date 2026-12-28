package shop;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
class LabService {
  private static final int KEEP = 8;
  private static final long TIMEOUT_NANOS = TimeUnit.SECONDS.toNanos(60);
  private final Deque<Trial> history = new ArrayDeque<>();
  private Trial active;

  enum State {
    RUNNING,
    DONE,
    FAILED,
    CANCELLED
  }

  record Snapshot(
      String id,
      Instant started,
      LabEngine.Plan plan,
      State state,
      int completed,
      String message,
      List<LabEngine.Result> results) {}

  record Summary(String id, Instant started, LabEngine.Plan plan, State state) {}

  private static final class Trial {
    final String id = UUID.randomUUID().toString();
    final Instant started = Instant.now();
    final long owner;
    final LabEngine.Plan plan;
    final AtomicInteger completed = new AtomicInteger();
    final List<LabEngine.Result> results = new ArrayList<>();
    final long deadline = System.nanoTime() + TIMEOUT_NANOS;
    volatile boolean cancelled;
    State state = State.RUNNING;
    String message = "";

    Trial(long owner, LabEngine.Plan plan) {
      this.owner = owner;
      this.plan = plan;
    }

    boolean stopped() {
      return cancelled || System.nanoTime() - deadline >= 0;
    }

    Snapshot snapshot() {
      return new Snapshot(id, started, plan, state, completed.get(), message, List.copyOf(results));
    }
  }

  synchronized Snapshot start(long owner, LabEngine.Plan plan) {
    if (active != null) throw new Problem(429, "已有实验运行中，请稍后再试");
    var trial = new Trial(owner, plan);
    active = trial;
    history.addFirst(trial);
    if (history.size() > KEEP) history.removeLast();
    Thread.startVirtualThread(() -> run(trial));
    return trial.snapshot();
  }

  private void run(Trial trial) {
    boolean finished = false;
    try {
      for (var strategy : trial.plan.strategies()) {
        var result = LabEngine.run(trial.plan, strategy, trial::stopped, trial.completed);
        synchronized (this) {
          trial.results.add(result);
        }
      }
      finished = true;
    } catch (Exception ex) {
      if (!trial.stopped())
        LoggerFactory.getLogger(LabService.class).warn("Trial failed: {}", trial.id, ex);
    } finally {
      synchronized (this) {
        if (trial.cancelled) trial.state = State.CANCELLED;
        else if (finished && !trial.stopped()) trial.state = State.DONE;
        else {
          trial.state = State.FAILED;
          trial.message = trial.stopped() ? "超过 60 秒，请减小并发规模" : "实验未完成，请减少并发量后重试";
        }
        active = null;
      }
    }
  }

  synchronized List<Summary> recent(long owner) {
    return history.stream()
        .filter(x -> x.owner == owner)
        .map(x -> new Summary(x.id, x.started, x.plan, x.state))
        .toList();
  }

  synchronized Snapshot get(long owner, String id) {
    return find(owner, id).snapshot();
  }

  synchronized void cancel(long owner, String id) {
    var trial = find(owner, id);
    if (trial.state == State.RUNNING) trial.cancelled = true;
  }

  private Trial find(long owner, String id) {
    return history.stream()
        .filter(x -> x.owner == owner && x.id.equals(id))
        .findFirst()
        .orElseThrow(() -> new Problem(404, "实验不存在或已清理"));
  }

  @jakarta.annotation.PreDestroy
  synchronized void close() {
    if (active != null) active.cancelled = true;
  }
}
