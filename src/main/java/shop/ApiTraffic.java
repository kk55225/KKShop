package shop;

import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Sixty aggregate buckets only. No request paths, bodies, tokens or user identifiers are stored.
 */
@Component
@Order(0)
class ApiTraffic extends OncePerRequestFilter {
  record Second(long second, int requests, int throttled, int failures, long totalUs, long maxUs) {}

  record Window(
      long requests,
      long throttled,
      long failures,
      long totalUs,
      long maxUs,
      int active,
      List<Second> series) {}

  private final Second[] ring = new Second[60];
  private final AtomicInteger active = new AtomicInteger();

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    String path = request.getRequestURI().substring(request.getContextPath().length());
    return !path.startsWith("/api/")
        || path.startsWith("/api/lab/")
        || path.equals("/api/operations/runtime");
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain chain)
      throws ServletException, IOException {
    long start = System.nanoTime();
    active.incrementAndGet();
    boolean failed = true;
    try {
      chain.doFilter(request, response);
      failed = false;
    } finally {
      active.decrementAndGet();
      record(
          Instant.now().getEpochSecond(),
          failed ? 500 : response.getStatus(),
          (System.nanoTime() - start) / 1000);
    }
  }

  synchronized void record(long second, int status, long elapsedUs) {
    int i = Math.floorMod(second, 60);
    var prior = ring[i];
    if (prior != null && prior.second > second) return;
    if (prior == null || prior.second != second) prior = new Second(second, 0, 0, 0, 0, 0);
    ring[i] =
        new Second(
            second,
            prior.requests + 1,
            prior.throttled + (status == 429 ? 1 : 0),
            prior.failures + (status >= 500 ? 1 : 0),
            prior.totalUs + elapsedUs,
            Math.max(prior.maxUs, elapsedUs));
  }

  synchronized Window window(long now) {
    long requests = 0, throttled = 0, failures = 0, totalUs = 0, maxUs = 0;
    var series = new ArrayList<Second>();
    for (long t = now - 59; t <= now; t++) {
      var s = ring[Math.floorMod(t, 60)];
      if (s == null || s.second != t) s = new Second(t, 0, 0, 0, 0, 0);
      requests += s.requests;
      throttled += s.throttled;
      failures += s.failures;
      totalUs += s.totalUs;
      maxUs = Math.max(s.maxUs, maxUs);
      series.add(s);
    }
    return new Window(
        requests, throttled, failures, totalUs, maxUs, active.get(), List.copyOf(series));
  }
}
