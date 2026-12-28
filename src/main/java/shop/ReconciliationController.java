package shop;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/operations")
class ReconciliationController {
  private final Accounts accounts;
  private final Reconciliation service;

  ReconciliationController(Accounts accounts, Reconciliation service) {
    this.accounts = accounts;
    this.service = service;
  }

  @GetMapping("/report")
  Reconciliation.Report report(HttpServletRequest request) {
    accounts.require(request, "ADMIN");
    return service.inspect();
  }

  @PostMapping("/notices/{id}/retry")
  void replay(HttpServletRequest request, @PathVariable long id) {
    service.replay(accounts.require(request, "ADMIN"), id);
  }
}
