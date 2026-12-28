package shop;

import static org.junit.jupiter.api.Assertions.*;
import static shop.IntentIndex.Scene;
import static shop.ShoppingGuide.*;

import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.ObjectMapper;

class GuideTest {
  static final List<Goods> goods =
      List.of(
          new Goods(1, 1, "阅读灯", "杏黄", "阅读", "办公", 1, 29900),
          new Goods(1, 2, "阅读灯", "竹青", "学习", "办公", 4, 28900),
          new Goods(2, 3, "方格本", "灰色", "文具", "办公", 2, 3900),
          new Goods(3, 4, "耳机", "白色", "音乐", "数码", 0, 1500),
          new Goods(4, 5, "露营提灯", "草绿", "营地", "户外", 5, 16900));

  static Result guide(String query) {
    return search(goods, query, null, "offline", false, null);
  }

  @ParameterizedTest
  @CsvSource({
    "去图书馆复习考研,STUDY",
    "装饰办公室工位,DESK",
    "和朋友去山里露营,CAMP",
    "上下班坐地铁,TRAVEL",
    "想在家锻炼力量,SPORT",
    "想布置一下卧室,HOME",
    "喜欢听歌听播客,MUSIC",
    "想给同学买生日礼物,GIFT"
  })
  void classifiesHeldOutRequests(String q, Scene expected) {
    assertEquals(expected, IntentIndex.infer(q));
  }

  @Test
  void rangesAndCheapestAvailableVariant() {
    var r = guide("预算300元，买个台灯");
    assertEquals(30000, r.maxCents());
    assertEquals(List.of(2), r.picks().stream().map(Pick::sid).toList());
    assertEquals(1, guide("杏黄台灯").picks().getFirst().sid());
    assertEquals(5, guide("１００到１８０元户外露营").picks().getFirst().sid());
    assertTrue(guide("自习用的耳机").picks().isEmpty());
    assertTrue(guide("学习不要阅读灯").picks().stream().noneMatch(p -> p.sid() <= 2));
    assertTrue(guide("不存在的电冰箱").picks().isEmpty());
  }

  @Test
  void spokenAndStrictPriceBounds() {
    assertEquals(25000, guide("露营，两百五十元以内").maxCents());
    assertEquals(30000, guide("三百以内的台灯").maxCents());
    assertEquals(3900, guide("三十九块钱买方格本").maxCents());
    assertTrue(guide("低于39元的方格本").picks().isEmpty());
    assertTrue(guide("笔记本电脑").picks().isEmpty());
    assertEquals(1, guide("30至50元").picks().size());
  }

  @Test
  void modelCannotOverrideHardConstraints() {
    var hint = new GuideModel.Hint(Scene.CAMP, "提灯");
    assertTrue(search(goods, "上限100元", 20000, "ollama", false, hint).picks().isEmpty());
    assertTrue(search(goods, "预算500元", 8500, "qwen", false, hint).picks().isEmpty());
    assertEquals(3900, guide("预算39.00元的方格本").picks().getFirst().cents());
    assertThrows(Problem.class, () -> guide("300到10元"));
    assertThrows(Problem.class, () -> guide("预算999999999999999999元"));
  }

  @Test
  void intersectsSeparateBoundsWithCap() {
    assertEquals(10000, guide("自习至少一百元").minCents());
    assertNull(guide("预算一百元以上").maxCents());
    assertEquals(3901, guide("高于39元").minCents());
    assertTrue(guide("至少39.01元的方格本").picks().isEmpty());
    var bounded = search(goods, "不低于289元，不超过300元的台灯", 29500, "offline", false, null);
    assertEquals(28900, bounded.minCents());
    assertEquals(29500, bounded.maxCents());
    assertEquals(2, bounded.picks().getFirst().sid());
    assertThrows(Problem.class, () -> search(goods, "自习至少100元", 9900, "offline", false, null));
    assertEquals(3900, guide("价格不要超过39元").maxCents());
    assertThrows(Problem.class, () -> guide("超过21474836.47元"));
  }

  @Test
  void excludesListsAndRespectsScopeEvenWithModelHint() {
    assertTrue(guide("去自习，不要台灯和方格本").picks().isEmpty());
    assertTrue(guide("学习，排除杏黄、竹青，只要方格本").picks().stream().allMatch(p -> p.sid() == 3));
    assertEquals(3, guide("不要阅读灯，想要方格本").picks().getFirst().sid());
    assertEquals(2, guide("不要方格本只要台灯").picks().getFirst().sid());
    var hint = new GuideModel.Hint(Scene.STUDY, "方格本");
    assertTrue(search(goods, "学习，不要折臂阅读灯、方格本", null, "qwen", false, hint).picks().isEmpty());
  }

  @Test
  void configurationQuotaAndInvalidClassification() {
    var json = new ObjectMapper();
    var noKey = new GuideModel(json, "qwen", "", "", 10);
    assertEquals("offline", noKey.provider());
    assertTrue(noKey.classify("露营").isEmpty());
    var available = new GuideModel(json, "ollama", "", "", 7);
    for (int i = 0; i < 6; i++) assertTrue(available.reserve(0));
    assertFalse(available.reserve(1));
    assertTrue(available.reserve(60));
    assertFalse(available.reserve(120));
    assertTrue(available.reserve(86400));
    for (String text :
        List.of(
            "",
            "{}",
            "not json",
            "{\"scene\":\"CAMP\",\"item\":\"url\"}",
            "{\"scene\":\"SPORT\",\"item\":\"\",\"price\":1}"))
      assertTrue(available.parse(envelope(json, text)).isEmpty());
  }

  static String envelope(ObjectMapper json, String content) {
    return json.writeValueAsString(
        Map.of("choices", List.of(Map.of("message", Map.of("content", content)))));
  }

  @Test
  void loopbackContractAndOutage() throws Exception {
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var json = new ObjectMapper();
    var body = new AtomicReference<String>();
    var auth = new AtomicReference<String>();
    server.createContext(
        "/chat/completions",
        exchange -> {
          try (exchange) {
            body.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            auth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            byte[] out =
                envelope(json, "{\"scene\":\"CAMP\",\"item\":\"提灯\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, out.length);
            exchange.getResponseBody().write(out);
          }
        });
    server.start();
    var uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/chat/completions");
    var local = new GuideModel(json, "ollama", "test", "unused", 10, uri);
    try {
      var cloud = new GuideModel(json, "qwen", "test", "fake-for-test", 10, uri);
      assertEquals("提灯", cloud.classify("小夜灯").orElseThrow().item());
      assertEquals("Bearer fake-for-test", auth.get());
      assertFalse(body.get().contains("fake-for-test"));
      assertFalse(json.readTree(body.get()).path("enable_thinking").asBoolean());
      assertEquals(Scene.CAMP, local.classify("周末露营").orElseThrow().scene());
      assertNull(auth.get());
      assertEquals("周末露营", json.readTree(body.get()).at("/messages/1/content").asString());
    } finally {
      server.stop(0);
    }
    assertTrue(local.classify("周末露营").isEmpty());
  }

  @Test
  void restockWeightsRecentSalesAndRoundsUp() {
    var low = RestockController.demand(7, 2, 0, 0, 14);
    assertEquals(3, low.gap());
    assertEquals(12, RestockController.demand(7, 0, 9, 0, 14).target());
    assertEquals(7, RestockController.demand(7, 10, 0, 10, 14).target());
    assertEquals(0, RestockController.demand(7, 18, 1, 1, 30).gap());
  }
}
