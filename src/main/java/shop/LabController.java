package shop;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/lab/runs")
class LabController {
  private final Accounts accounts;
  private final LabService lab;
  private final boolean enabled;

  LabController(
      Accounts accounts,
      LabService lab,
      @Value("${shop.demo}") boolean demo,
      @Value("${shop.lab}") boolean enabled) {
    this.accounts = accounts;
    this.lab = lab;
    this.enabled = demo && enabled;
  }

  private long user(HttpServletRequest request) {
    if (!enabled) throw new Problem(403, "交易实验室已关闭");
    return accounts.require(request, "ADMIN");
  }

  @GetMapping
  Object list(HttpServletRequest request) {
    return lab.recent(user(request));
  }

  @PostMapping
  Object start(HttpServletRequest request, @RequestBody LabEngine.Plan plan) {
    return lab.start(user(request), plan);
  }

  @GetMapping("/{id}")
  Object get(HttpServletRequest request, @PathVariable String id) {
    return lab.get(user(request), id);
  }

  @PostMapping("/{id}/cancel")
  void cancel(HttpServletRequest request, @PathVariable String id) {
    lab.cancel(user(request), id);
  }
}
