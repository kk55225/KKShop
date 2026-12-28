package shop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import tools.jackson.databind.ObjectMapper;

@ShopTest
class ApiContractTest {
  @Autowired RequestMappingHandlerMapping routes;
  @Autowired ObjectMapper mapper;

  static boolean hasBuild() {
    return ApiContractTest.class.getResource("/static/reference/openapi.json") != null;
  }

  @Test
  void onlyExplicitOptInEnablesModelRequests() throws Exception {
    for (String flag :
        List.of("", ",\"useModel\":null", ",\"useModel\":false", ",\"useModel\":true")) {
      var request =
          mapper.readValue("{\"query\":\"自习\"" + flag + "}", GuideController.Request.class);
      assertEquals(flag.endsWith("true"), request.useModel());
      assertNull(request.maxCents());
    }
  }

  @Test
  @EnabledIf("hasBuild")
  void swaggerDescribesEveryControllerRoute() throws Exception {
    var expected = new TreeSet<String>();
    routes
        .getHandlerMethods()
        .forEach(
            (route, handler) -> {
              for (String path : route.getPatternValues()) {
                if (path.startsWith("/api/"))
                  for (var method : route.getMethodsCondition().getMethods())
                    expected.add(method.name() + " " + path);
              }
            });
    var actual = new TreeSet<String>();
    try (var in = getClass().getResourceAsStream("/static/reference/openapi.json")) {
      var doc = mapper.readTree(in);
      String root = doc.get("servers").get(0).get("url").asString();
      for (var entry : doc.get("paths").properties()) {
        for (var verb : entry.getValue().properties())
          actual.add(verb.getKey().toUpperCase(Locale.ROOT) + " " + root + entry.getKey());
      }
    }
    assertFalse(expected.isEmpty());
    assertEquals(expected, actual);
  }
}
