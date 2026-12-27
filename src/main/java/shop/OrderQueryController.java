package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/orders")
class OrderQueryController {
  private final Accounts accounts;
  private final OrderQuery query;

  OrderQueryController(Accounts accounts, OrderQuery query) {
    this.accounts = accounts;
    this.query = query;
  }

  @GetMapping("/page")
  OrderQuery.Page page(
      HttpServletRequest request,
      @RequestParam(defaultValue = "false") boolean seller,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String after,
      @RequestParam(defaultValue = "20") int size) {
    long uid = accounts.require(request, seller ? "SELLER" : "BUYER");
    return query.find(uid, seller, state, q, after, size);
  }

  // RC1 clients consume a bare array. They can continue from the last order ID.
  @GetMapping
  List<OrderQuery.Order> list(
      HttpServletRequest request,
      @RequestParam(defaultValue = "false") boolean seller,
      @RequestParam(defaultValue = "") String state,
      @RequestParam(defaultValue = "") String q,
      @RequestParam(defaultValue = "") String after,
      @RequestParam(defaultValue = "200") int size) {
    return page(request, seller, state, q, after, size).rows();
  }
}
