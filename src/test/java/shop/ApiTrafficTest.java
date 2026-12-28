package shop;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ApiTrafficTest {
  @Test
  void slidingWindowForgetsExpiredData() {
    var stats = new ApiTraffic();
    stats.record(40, 500, 12000);
    stats.record(41, 429, 250);
    stats.record(41, 200, 1000);
    stats.record(100, 200, 100);
    var window = stats.window(100);
    assertEquals(60, window.series().size());
    assertEquals(2, window.series().getFirst().requests());
    assertEquals(3, window.requests());
    assertEquals(1, window.throttled());
    assertEquals(0, window.failures());
    assertEquals(1000, window.maxUs());
    assertEquals(1350, window.totalUs());
    assertEquals(0, stats.window(160).requests());
  }

  @Test
  void observerAndLabAreExcluded() {
    var stats = new ApiTraffic();
    assertTrue(stats.shouldNotFilter(new MockHttpServletRequest("GET", "/api/operations/runtime")));
    assertTrue(stats.shouldNotFilter(new MockHttpServletRequest("GET", "/api/lab/runs")));
    assertFalse(stats.shouldNotFilter(new MockHttpServletRequest("GET", "/api/catalog")));
  }
}
