package shop;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;

@ShopTest
class AccountPolicyTest {
  @Autowired Accounts demo;

  @Test
  void oldDemoTicketCannotCrossIntoNonDemoMode() {
    var live = new Accounts(demo.jdbc());
    live.demo = false;
    var request = new MockHttpServletRequest();
    request.addHeader("Authorization", "Bearer " + demo.issue(2).get("token"));
    assertEquals(2, demo.require(request, "ADMIN"));
    assertEquals(401, assertThrows(Problem.class, () -> live.require(request, "ADMIN")).code);
    assertThrows(IllegalArgumentException.class, () -> live.bootstrap("too-short"));
  }
}
