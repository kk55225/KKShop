package shop;

import static shop.Problem.check;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class FlashSales {
  private final JdbcTemplate db;

  FlashSales(JdbcTemplate db) {
    this.db = db;
  }

  record Offer(int sid, int cents, int quota, int minutes) {}

  List<Map<String, Object>> list(boolean seller) {
    return db.queryForList(
        """
        SELECT f.id, f.sid, f.cents, f.quota, f.remaining, f.ends_ms, f.stopped,
               p.name, p.art, s.spec, s.stock, s.cents AS regular
          FROM flash_sale f JOIN sku s ON s.id=f.sid JOIN product p ON p.id=s.pid
         WHERE f.stopped=false AND f.ends_ms>?
        """
            + (seller ? "" : " AND p.visible=true AND s.cents>f.cents")
            + " ORDER BY f.id DESC",
        System.currentTimeMillis());
  }

  @Transactional
  public void launch(long actor, Offer offer) {
    check(offer.minutes >= 1 && offer.minutes <= 10080, "活动时长为 1 分钟至 7 天");
    var sku =
        db.queryForMap(
            "select s.stock,s.cents from sku s join product p on s.pid=p.id where s.id=? and"
                + " p.visible=true for update",
            offer.sid);
    check(offer.cents > 0 && offer.cents < ((Number) sku.get("cents")).intValue(), "活动价须低于在售价");
    check(offer.quota > 0 && offer.quota <= ((Number) sku.get("stock")).intValue(), "限量需在现有库存范围内");
    long now = System.currentTimeMillis();
    check(
        db.queryForList(
                "select id from flash_sale where sid=? and stopped=false and ends_ms>? for update",
                offer.sid,
                now)
            .isEmpty(),
        "该规格已有进行中的活动");
    db.update(
        "insert into flash_sale(sid,cents,quota,remaining,ends_ms) values(?,?,?,?,?)",
        offer.sid,
        offer.cents,
        offer.quota,
        offer.quota,
        now + offer.minutes * 60000L);
    audit(actor, "发布限时购 · 规格 #" + offer.sid + " 限量 " + offer.quota);
  }

  @Transactional
  public void stop(long actor, long id) {
    check(
        db.update("update flash_sale set stopped=true where id=? and stopped=false", id) == 1,
        "活动不存在或已停止");
    audit(actor, "停止限时购 #" + id);
  }

  private void audit(long actor, String action) {
    db.update("insert into audit(actor,action_name) values(?,?)", actor, action);
  }

  // Buyer and SKU locks are already held. Idempotent retries have returned earlier.
  void reserve(long id, long uid, Orders.Line line) {
    check(
        db.queryForList("select oid from sale_claim where sale_id=? and uid=?", id, uid).isEmpty(),
        "每人限购一件，请查看已有订单");
    check(
        db.update(
                """
                UPDATE flash_sale SET remaining=remaining-1
                 WHERE id=? AND sid=? AND cents=? AND stopped=false AND remaining>0 AND ends_ms>?
                """,
                id,
                line.sid(),
                line.cents(),
                System.currentTimeMillis())
            == 1,
        "活动已结束、售罄或价格有变化");
  }

  void claim(long id, long uid, String oid) {
    db.update("insert into sale_claim(sale_id,uid,oid) values(?,?,?)", id, uid, oid);
  }

  void release(Object id, String oid) {
    check(db.update("delete from sale_claim where sale_id=? and oid=?", id, oid) == 1, "活动记录异常");
    check(
        db.update("update flash_sale set remaining=remaining+1 where id=? and remaining<quota", id)
            == 1,
        "活动名额异常");
  }
}
