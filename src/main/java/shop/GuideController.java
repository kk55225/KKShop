package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.web.bind.annotation.*;

@RestController
class GuideController {
  private final Accounts accounts;
  private final GuideModel model;

  GuideController(Accounts accounts, GuideModel model) {
    this.accounts = accounts;
    this.model = model;
  }

  record Request(String query, Integer maxCents, Boolean useModel) {
    Request {
      // Jackson rejects missing primitive booleans. Omitted consent must stay offline.
      useModel = Boolean.TRUE.equals(useModel);
    }
  }

  @PostMapping("/api/guide")
  ShoppingGuide.Result find(HttpServletRequest r, @RequestBody Request input) {
    String text = Problem.field(input.query, 140);
    if (input.maxCents != null && input.maxCents < 0) throw new Problem(400, "预算不能为负");
    Optional<GuideModel.Hint> hint = Optional.empty();
    if (input.useModel) {
      accounts.require(r, "BUYER");
      if (!text.matches("(?s).*(?:[0-9]{7,}|@|收货地址|手机号|联系电话|身份证|密码|sk-).*"))
        hint = model.classify(text);
    }
    var goods =
        accounts
            .jdbc()
            .query(
                "select p.id,s.id,p.name,s.spec,p.detail,c.name,s.stock,s.cents from product p join"
                    + " sku s on s.pid=p.id join category c on c.id=p.cid where p.visible=true"
                    + " order by p.id,s.id",
                (rs, i) ->
                    new ShoppingGuide.Goods(
                        rs.getInt(1),
                        rs.getInt(2),
                        rs.getString(3),
                        rs.getString(4),
                        rs.getString(5),
                        rs.getString(6),
                        rs.getInt(7),
                        rs.getInt(8)));
    return ShoppingGuide.search(
        goods,
        text,
        input.maxCents,
        hint.isPresent() ? model.provider() : "offline",
        input.useModel && hint.isEmpty(),
        hint.orElse(null));
  }
}
