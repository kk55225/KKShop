package shop;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/notices")
class InboxController {
  private final Accounts accounts;
  private final OrderInbox inbox;

  InboxController(Accounts accounts, OrderInbox inbox) {
    this.accounts = accounts;
    this.inbox = inbox;
  }

  @GetMapping
  Object recent(HttpServletRequest r) {
    return inbox.recent(accounts.require(r, "BUYER"));
  }

  @PutMapping("/{id}/seen")
  void markRead(HttpServletRequest r, @PathVariable long id) {
    inbox.markRead(accounts.require(r, "BUYER"), id);
  }
}
