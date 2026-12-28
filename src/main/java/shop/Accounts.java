package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
class Accounts {
  final JdbcTemplate db;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);

  @Value("${shop.demo}")
  boolean demo;

  static final Set<String> DEMO_NAMES = Set.of("buyer", "visitor", "seller", "staff");
  final Map<String, Integer> attempts = new ConcurrentHashMap<>();

  JdbcTemplate jdbc() {
    return db;
  }

  BCryptPasswordEncoder passwords() {
    return encoder;
  }

  Accounts(JdbcTemplate db) {
    this.db = db;
  }

  @Transactional
  public void bootstrap(String password) {
    if (db.queryForObject(
            "select count(*) from member where kind='ADMIN' and login<>'seller'", Integer.class)
        > 0) return;
    if (password.isBlank()
        || password.length() < 12
        || password.getBytes(StandardCharsets.UTF_8).length > 72)
      throw new IllegalArgumentException(
          "Administrator password requires 12+ characters and at most 72 UTF-8 bytes");
    db.update(
        "insert into member(login,nickname,kind,passhash) values('admin','管理员','ADMIN',?)",
        encoder.encode(password));
  }

  @Transactional
  public void seed() {
    for (String[] row :
        new String[][] {
          {"buyer", "小林", "BUYER"},
          {"seller", "店铺管理员", "ADMIN"},
          {"visitor", "小周", "BUYER"},
          {"staff", "运营员", "STAFF"}
        })
      db.update(
          "insert into member(login,nickname,kind,passhash) values(?,?,?,?)",
          row[0],
          row[1],
          row[2],
          encoder.encode(UUID.randomUUID().toString()));
    db.update(
        "insert into campaign(name,threshold_cents,discount,remaining,ends) values(?,?,?,?,?)",
        "新客礼遇",
        19900,
        2000,
        200,
        LocalDateTime.now().plusDays(30));
  }

  @Scheduled(fixedDelay = 60000)
  void clean() {
    attempts.clear();
    db.update("delete from ticket where expires<=current_timestamp");
  }

  void limit(HttpServletRequest r) {
    if (attempts.merge(r.getRemoteAddr(), 1, Integer::sum) > 40)
      throw new Problem(429, "请求过多，请稍后再试");
  }

  long require(HttpServletRequest r, String kind) {
    String h = r.getHeader("Authorization");
    if (h == null || !h.startsWith("Bearer ")) throw new Problem(401, "请先登录");
    var rows =
        db.queryForList(
            "select m.id,m.login,m.kind from ticket t join member m on m.id=t.uid where t.digest=?"
                + " and t.expires>current_timestamp and m.enabled=true",
            Problem.hash(h.substring(7)));
    if (rows.isEmpty()) throw new Problem(401, "登录已过期");
    var m = rows.getFirst();
    if (!demo && DEMO_NAMES.contains(m.get("login"))) throw new Problem(401, "演示登录已过期");
    String role = m.get("kind").toString();
    if (!kind.equals("ANY")
        && !role.equals(kind)
        && !(kind.equals("SELLER") && Set.of("STAFF", "ADMIN").contains(role)))
      throw new Problem(403, "无此操作权限");
    return ((Number) m.get("id")).longValue();
  }

  Map<String, Object> profile(long id) {
    return db.queryForMap("select id,login,kind,nickname,address from member where id=?", id);
  }

  Map<String, Object> issue(long uid) {
    byte[] b = new byte[32];
    new SecureRandom().nextBytes(b);
    String token = HexFormat.of().formatHex(b);
    db.update(
        "insert into ticket(digest,uid,expires) values(?,?,?)",
        Problem.hash(token),
        uid,
        LocalDateTime.now().plusHours(8));
    return Map.of("user", profile(uid), "token", token);
  }
}
