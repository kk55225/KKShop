package shop;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class ShopInitializer implements ApplicationRunner {
  private final Accounts a;
  private final Orders orders;
  private final FlashSales sales;

  @Value("${shop.demo}")
  boolean demo;

  @Value("${shop.bootstrap-password:}")
  String password;

  ShopInitializer(Accounts a, Orders orders, FlashSales sales) {
    this.a = a;
    this.orders = orders;
    this.sales = sales;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    if (!demo) {
      if (!password.isEmpty()) a.bootstrap(password);
      return;
    }
    if (a.jdbc().queryForObject("select count(*) from member", Integer.class) > 0) return;
    a.seed();
    long buyer = a.jdbc().queryForObject("select id from member where login='buyer'", Long.class);
    long seller = a.jdbc().queryForObject("select id from member where login='seller'", Long.class);
    sales.launch(seller, new FlashSales.Offer(5, 29900, 12, 180));
    for (int i = 0; i < 9; i++) {
      int sid = 5 + 6 * i;
      String id =
          orders.create(
              buyer,
              new Orders.Checkout(
                  "演示收件人 · 示例路 8 号",
                  null,
                  List.of(
                      new Orders.Line(
                          sid,
                          1,
                          a.jdbc()
                              .queryForObject(
                                  "select cents from sku where id=?", Integer.class, sid)))),
              "demo-request-" + i);
      if (i != 0) orders.change(buyer, false, id, "pay", "");
      if (i >= 3) orders.change(seller, true, id, "ship", "DEMO-100" + i);
      if (i >= 5) orders.change(buyer, false, id, "finish", "");
      var date = LocalDateTime.now().minusDays(i % 7);
      a.jdbc().update("update purchase set created=? where id=?", date, id);
      a.jdbc().update("update history set created=? where oid=?", date, id);
    }
  }
}
