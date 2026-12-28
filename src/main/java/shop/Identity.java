package shop;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
class Identity {
  final Accounts a;
  final JdbcTemplate db;

  @Value("${shop.demo}")
  boolean demo;

  @Value("${shop.lab}")
  boolean lab;

  private final ApplicationAvailability availability;

  private final GuideModel model;

  Identity(Accounts a, ApplicationAvailability availability, GuideModel model) {
    this.model = model;
    this.availability = availability;
    this.a = a;
    db = a.jdbc();
  }

  record Login(String login, String password, String nickname) {}

  @GetMapping("/status")
  Object status() {
    return Map.of(
        "ready",
        availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC,
        "guide",
        model.provider(),
        "lab",
        demo && lab,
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
      if (!demo || !Accounts.DEMO_NAMES.contains(name)) throw new Problem(403, "演示入口已关闭");
    } else {
      if (!demo && Accounts.DEMO_NAMES.contains(name)) throw new Problem(403, "演示入口已关闭");
      String pass = input.password;
      Problem.check(
          name.matches("[a-z0-9_-]{4,40}")
              && pass != null
              && pass.length() >= 8
              && pass.getBytes(StandardCharsets.UTF_8).length <= 72,
          "账号 4–40 位英文、数字或横线，密码至少 8 位且不超过 72 字节");
      if (mode.equals("register")) {
        Problem.check(!Accounts.DEMO_NAMES.contains(name) && !name.equals("admin"), "保留账号");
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
