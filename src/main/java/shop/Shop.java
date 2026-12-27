package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@SpringBootApplication
@EnableScheduling
public class Shop {
  public static void main(String[] args) {
    SpringApplication.run(Shop.class, args);
  }

  @Bean
  SecurityFilterChain web(HttpSecurity http) throws Exception {
    return http.csrf(c -> c.disable())
        .sessionManagement(m -> m.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .authorizeHttpRequests(r -> r.anyRequest().permitAll())
        .headers(
            h ->
                h.contentSecurityPolicy(
                    p ->
                        p.policyDirectives(
                            "default-src 'self'; img-src 'self' data:; style-src 'self'"
                                + " 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'")))
        .build();
  }

  @Bean
  org.springframework.security.core.userdetails.UserDetailsService noDefaultUser() {
    return name -> {
      throw new org.springframework.security.core.userdetails.UsernameNotFoundException(
          "No basic auth");
    };
  }

  @Bean
  ApplicationRunner init(Accounts a, Orders orders, @Value("${shop.demo}") boolean demo) {
    return args -> {
      if (!demo || a.jdbc().queryForObject("select count(*) from member", Integer.class) > 0)
        return;
      a.seed();
      for (int i = 0; i < 9; i++) {
        int sid = 5 + 6 * i;
        String id =
            orders.create(
                1,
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
        if (i != 0) orders.change(1, false, id, "pay", "");
        if (i >= 3) orders.change(2, true, id, "ship", "DEMO-100" + i);
        if (i >= 5) orders.change(1, false, id, "finish", "");
        var date = LocalDateTime.now().minusDays(i % 7);
        a.jdbc().update("update purchase set created=? where id=?", date, id);
        a.jdbc().update("update history set created=? where oid=?", date, id);
      }
    };
  }
}

@org.springframework.stereotype.Controller
class SellerRoute {
  @GetMapping("/seller")
  String view() {
    return "forward:/index.html";
  }
}

class Problem extends RuntimeException {
  final int code;

  Problem(int code, String msg) {
    super(msg);
    this.code = code;
  }

  static void check(boolean ok, String msg) {
    if (!ok) throw new Problem(409, msg);
  }

  static String field(String s, int max) {
    if (s == null || s.isBlank() || s.length() > max) throw new Problem(400, "请检查必填项和长度");
    return s.strip();
  }

  static String hash(String text) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(Problem.class)
  ResponseEntity<?> known(Problem e) {
    return ResponseEntity.status(e.code).body(Map.of("error", e.getMessage()));
  }

  @ExceptionHandler({
    org.springframework.dao.DataIntegrityViolationException.class,
    org.springframework.dao.ConcurrencyFailureException.class
  })
  ResponseEntity<?> conflict() {
    return ResponseEntity.status(409).body(Map.of("error", "记录冲突，请刷新后再试"));
  }

  @ExceptionHandler(org.springframework.dao.EmptyResultDataAccessException.class)
  ResponseEntity<?> missing() {
    return ResponseEntity.status(404).body(Map.of("error", "未找到记录"));
  }
}

@Component
class Accounts {
  final JdbcTemplate db;
  final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(11);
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
            "select m.id,m.kind from ticket t join member m on m.id=t.uid where t.digest=? and"
                + " t.expires>current_timestamp and m.enabled=true",
            Problem.hash(h.substring(7)));
    if (rows.isEmpty()) throw new Problem(401, "登录已过期");
    var m = rows.getFirst();
    String role = m.get("kind").toString();
    if (!kind.equals("ANY")
        && !role.equals(kind)
        && !(kind.equals("SELLER") && !role.equals("BUYER"))) throw new Problem(403, "无此操作权限");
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

@RestController
@RequestMapping("/api")
class Identity {
  final Accounts a;
  final JdbcTemplate db;

  @Value("${shop.demo}")
  boolean demo;

  Identity(Accounts a) {
    this.a = a;
    db = a.jdbc();
  }

  record Login(String login, String password, String nickname) {}

  @GetMapping("/status")
  Object status() {
    return Map.of(
        "demo",
        demo,
        "status",
        "ok",
        "version",
        Objects.requireNonNullElse(Shop.class.getPackage().getImplementationVersion(), "dev"));
  }

  @PostMapping("/session/{mode}")
  @Transactional
  Object login(HttpServletRequest r, @PathVariable String mode, @RequestBody Login input) {
    a.limit(r);
    String name = Problem.field(input.login, 50).toLowerCase(Locale.ROOT);
    if (mode.equals("demo")) {
      if (!demo || !Set.of("buyer", "visitor", "seller", "staff").contains(name))
        throw new Problem(403, "演示入口已关闭");
    } else {
      String pass = input.password;
      Problem.check(
          name.matches("[a-z0-9_-]{4,40}")
              && pass != null
              && pass.length() >= 8
              && pass.getBytes(StandardCharsets.UTF_8).length <= 72,
          "账号 4–40 位英文、数字或横线，密码至少 8 位且不超过 72 字节");
      if (mode.equals("register")) {
        Problem.check(!Set.of("buyer", "seller", "visitor", "staff").contains(name), "保留账号");
        db.update(
            "insert into member(login,nickname,kind,passhash) values(?,?,'BUYER',?)",
            name,
            Problem.field(input.nickname, 32),
            a.passwords().encode(pass));
      } else {
        var list = db.queryForList("select passhash from member where login=?", String.class, name);
        if (!mode.equals("login")
            || list.isEmpty()
            || !a.passwords().matches(pass, list.getFirst())) throw new Problem(401, "账号或密码不匹配");
      }
    }
    return a.issue(
        db.queryForObject(
            "select id from member where login=? and enabled=true", Long.class, name));
  }

  @PostMapping("/logout")
  void logout(HttpServletRequest r) {
    a.require(r, "ANY");
    db.update(
        "delete from ticket where digest=?",
        Problem.hash(r.getHeader("Authorization").substring(7)));
  }

  @GetMapping("/me")
  Object me(HttpServletRequest r) {
    return a.profile(a.require(r, "ANY"));
  }

  record Profile(String nickname, String address, String oldPass, String newPass) {}

  @PutMapping("/me")
  @Transactional
  void edit(HttpServletRequest r, @RequestBody Profile p) {
    long id = a.require(r, "ANY");
    String address = Objects.requireNonNullElse(p.address, "");
    Problem.check(address.length() <= 255, "地址过长");
    db.update(
        "update member set nickname=?,address=? where id=?",
        Problem.field(p.nickname, 32),
        address,
        id);
    if (p.newPass != null && !p.newPass.isBlank()) {
      Problem.check(
          p.newPass.length() >= 8
              && p.newPass.getBytes(StandardCharsets.UTF_8).length <= 72
              && p.oldPass != null
              && a.passwords()
                  .matches(
                      p.oldPass,
                      db.queryForObject(
                          "select passhash from member where id=?", String.class, id)),
          "原密码有误或新密码长度不符合要求");
      db.update("update member set passhash=? where id=?", a.passwords().encode(p.newPass), id);
      db.update("delete from ticket where uid=?", id);
    }
  }
}
