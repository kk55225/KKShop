package shop;

import static shop.Problem.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Catalog {
  final Accounts a;
  final JdbcTemplate db;
  private final CategoryCache cache;

  private final FlashSales sales;

  Catalog(Accounts a, CategoryCache cache, FlashSales sales) {
    this.sales = sales;
    this.a = a;
    this.db = a.jdbc();
    this.cache = cache;
  }

  @GetMapping("/catalog")
  Object all(HttpServletRequest r, @RequestParam(defaultValue = "false") boolean seller) {
    if (seller) a.require(r, "SELLER");
    return Map.of(
        "flashSales",
        sales.list(seller),
        "serverNow",
        System.currentTimeMillis(),
        "categories",
        cache.categories(),
        "goods",
        db.queryForList(
            "select p.id,p.name,p.detail,p.visible,p.featured,p.art,p.cid,p.version,c.name as"
                + " category,s.id as sid,s.spec,s.stock,s.sold,s.cents from product p join category"
                + " c on c.id=p.cid join sku s on s.pid=p.id "
                + (seller ? "" : "where p.visible=true ")
                + "order by p.id,s.id"),
        "coupons",
        db.queryForList("select * from campaign where ends>current_timestamp order by id desc"));
  }

  @GetMapping("/reviews/{pid}")
  Object reviews(@PathVariable int pid) {
    return db.queryForList(
        "select stars,body,created from feedback f join sku s on s.id=f.sid where s.pid=? order by"
            + " created desc limit 30",
        pid);
  }

  @GetMapping("/bag")
  Object bag(HttpServletRequest r) {
    long u = a.require(r, "BUYER");
    return Map.of(
        "claimed",
        db.queryForList("select cid from voucher where uid=?", Integer.class, u),
        "rows",
        db.queryForList("select * from preference where uid=? and (qty>0 or saved=true)", u),
        "owned",
        db.queryForList(
            "select cid from voucher where uid=? and used_by is null", Integer.class, u));
  }

  record Pref(int qty, boolean saved) {}

  @PutMapping("/bag/{sid}")
  @Transactional
  void pref(HttpServletRequest r, @PathVariable int sid, @RequestBody Pref p) {
    long u = a.require(r, "BUYER");
    check(p.qty >= 0 && p.qty <= 99, "每种规格限购 99 件");
    db.queryForObject("select id from member where id=? for update", Long.class, u);
    db.update("delete from preference where uid=? and sid=?", u, sid);
    if (p.qty > 0 || p.saved)
      db.update(
          "insert into preference(uid,sid,qty,saved) values(?,?,?,?)", u, sid, p.qty, p.saved);
  }

  @PostMapping("/claim/{cid}")
  @Transactional
  void claim(HttpServletRequest r, @PathVariable int cid) {
    long u = a.require(r, "BUYER");
    check(
        db.update(
                "update campaign set remaining=remaining-1 where id=? and remaining>0 and"
                    + " ends>current_timestamp",
                cid)
            == 1,
        "券已领完或到期");
    db.update("insert into voucher(uid,cid) values(?,?)", u, cid);
  }

  void audit(long u, String action) {
    db.update("insert into audit(actor,action_name) values(?,?)", u, action);
  }

  record Variant(int sid, String spec, int cents, int stock, int original) {}

  record Product(
      int id,
      int version,
      String name,
      String detail,
      int cid,
      int art,
      boolean visible,
      int featured,
      List<Variant> variants) {}

  @PutMapping("/goods")
  @Transactional
  void save(HttpServletRequest r, @RequestBody Product p) {
    long u = a.require(r, "SELLER");
    String name = field(p.name, 60), detail = field(p.detail, 500);
    check(
        p.art >= 1
            && p.art <= 36
            && p.featured >= 0
            && p.featured <= 4
            && p.variants != null
            && !p.variants.isEmpty()
            && p.variants.size() <= 12,
        "请检查图片、推荐位和规格");
    int pid = p.id;
    if (pid == 0) {
      var keys = new org.springframework.jdbc.support.GeneratedKeyHolder();
      db.update(
          con -> {
            var ps =
                con.prepareStatement(
                    "insert into product(name,detail,cid,art,visible,featured) values(?,?,?,?,?,?)",
                    new String[] {"id"});
            ps.setString(1, name);
            ps.setString(2, detail);
            ps.setInt(3, p.cid);
            ps.setInt(4, p.art);
            ps.setBoolean(5, p.visible);
            ps.setInt(6, p.featured);
            return ps;
          },
          keys);
      pid = keys.getKey().intValue();
    } else
      check(
          db.update(
                  "update product set"
                      + " name=?,detail=?,cid=?,art=?,visible=?,featured=?,version=version+1 where"
                      + " id=? and version=?",
                  name,
                  detail,
                  p.cid,
                  p.art,
                  p.visible,
                  p.featured,
                  pid,
                  p.version)
              == 1,
          "商品已被修改，请刷新");
    for (Variant v : p.variants) {
      check(
          v != null && v.cents > 0 && v.cents <= 100000000 && v.stock >= 0 && v.stock <= 1000000,
          "价格或库存不合法");
      String spec = field(v.spec, 32);
      int sid = v.sid;
      if (sid == 0) {
        check(v.original == 0, "新规格原库存必须为零");
        db.update(
            "insert into sku(pid,spec,cents,stock) values(?,?,?,?)", pid, spec, v.cents, v.stock);
        sid =
            db.queryForObject(
                "select id from sku where pid=? and spec=?", Integer.class, pid, spec);
      } else
        check(
            db.update(
                    "update sku set spec=?,stock=?,cents=? where pid=? and id=? and stock=?",
                    spec,
                    v.stock,
                    v.cents,
                    pid,
                    sid,
                    v.original)
                == 1,
            "库存已变化，请刷新");
      if (v.stock != v.original)
        db.update(
            "insert into inventory_log(sid,delta,cause,actor) values(?,?,'卖家调整',?)",
            sid,
            v.stock - v.original,
            u);
    }
    audit(u, "商品 #" + pid + " " + name);
  }

  record Offer(String name, int threshold, int discount, int count, int days) {}

  @PostMapping("/offers")
  @Transactional
  void offer(HttpServletRequest r, @RequestBody Offer o) {
    long u = a.require(r, "ADMIN");
    check(
        o.threshold >= o.discount && o.discount > 0 && o.count > 0 && o.days > 0 && o.days <= 365,
        "请检查门槛、金额、数量与有效期");
    db.update(
        "insert into campaign(name,threshold_cents,discount,remaining,ends) values(?,?,?,?,?)",
        field(o.name, 48),
        o.threshold,
        o.discount,
        o.count,
        LocalDateTime.now().plusDays(o.days));
    audit(u, "发布优惠券 " + o.name);
  }

  record Category(int id, String name) {}

  @PostMapping("/categories")
  @Transactional
  void category(HttpServletRequest r, @RequestBody Category c) {
    long u = a.require(r, "ADMIN");
    String n = field(c.name, 24);
    if (c.id == 0) db.update("insert into category(name) values(?)", n);
    else check(db.update("update category set name=? where id=?", n, c.id) == 1, "分类不存在");
    audit(u, "分类 " + n);
    cache.invalidate();
  }

  @GetMapping("/management")
  Object management(HttpServletRequest r) {
    long u = a.require(r, "SELLER");
    boolean admin = a.profile(u).get("kind").equals("ADMIN");
    return Map.of(
        "members",
        admin
            ? db.queryForList("select id,nickname,login,kind,enabled from member order by id")
            : List.of(),
        "audit",
        db.queryForList("select * from audit order by id desc limit 100"),
        "stock",
        db.queryForList(
            "select i.*,p.name,s.spec from inventory_log i join sku s on i.sid=s.id join product p"
                + " on p.id=s.pid order by i.id desc limit 200"),
        "today",
        java.time.LocalDate.now().toString(),
        "sales",
        SalesReport.daily(db),
        "rank",
        db.queryForList(
            "select p.name,sum(s.sold) as units from sku s join product p on p.id=s.pid group by"
                + " p.id,p.name order by units desc limit 10"));
  }

  record Access(boolean enabled, String kind) {}

  @PutMapping("/member/{id}")
  @Transactional
  void access(HttpServletRequest r, @PathVariable long id, @RequestBody Access change) {
    long u = a.require(r, "ADMIN");
    check(
        u != id && change.kind != null && Set.of("BUYER", "STAFF", "ADMIN").contains(change.kind),
        "角色不合法或试图调整自己");
    check(
        db.update(
                "update member set enabled=?,kind=? where id=? and login not in"
                    + " ('seller','buyer','visitor','staff')",
                change.enabled,
                change.kind,
                id)
            == 1,
        "演示账号受保护");
    db.update("delete from ticket where uid=?", id);
    audit(u, "用户 #" + id + " " + change.kind + " " + change.enabled);
  }
}
