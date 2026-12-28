package shop;

import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import org.springframework.web.bind.annotation.*;

@RestController
class RuntimeController {
  private final Accounts accounts;
  private final ApiTraffic traffic;
  private final HikariDataSource pool;

  RuntimeController(Accounts accounts, ApiTraffic traffic, HikariDataSource pool) {
    this.accounts = accounts;
    this.traffic = traffic;
    this.pool = pool;
  }

  record Sample(
      Instant sampledAt,
      long uptimeSeconds,
      long heapBytes,
      long maxHeapBytes,
      int dbActive,
      int dbIdle,
      int dbWaiting,
      int dbCapacity,
      ApiTraffic.Window traffic) {}

  @GetMapping("/api/operations/runtime")
  Sample sample(HttpServletRequest request) {
    accounts.require(request, "ADMIN");
    var now = Instant.now();
    var jvm = Runtime.getRuntime();
    var connections = pool.getHikariPoolMXBean();
    return new Sample(
        now,
        ManagementFactory.getRuntimeMXBean().getUptime() / 1000,
        jvm.totalMemory() - jvm.freeMemory(),
        jvm.maxMemory(),
        connections.getActiveConnections(),
        connections.getIdleConnections(),
        connections.getThreadsAwaitingConnection(),
        pool.getMaximumPoolSize(),
        traffic.window(now.getEpochSecond()));
  }
}
