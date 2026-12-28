package shop;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/flash-sales")
class FlashSaleController {
  private final Accounts accounts;
  private final FlashSales sales;

  FlashSaleController(Accounts accounts, FlashSales sales) {
    this.accounts = accounts;
    this.sales = sales;
  }

  @PostMapping
  void launch(HttpServletRequest r, @RequestBody FlashSales.Offer offer) {
    sales.launch(accounts.require(r, "ADMIN"), offer);
  }

  @PostMapping("/{id}/stop")
  void stop(HttpServletRequest r, @PathVariable long id) {
    sales.stop(accounts.require(r, "ADMIN"), id);
  }
}
