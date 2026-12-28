package shop;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class CheckoutCapacityTest {
  @Test
  void overloadRejectsNewWorkAndFreesSlotAfterFailure() throws Exception {
    var orders = mock(Orders.class);
    var accounts = mock(Accounts.class);
    var request = new MockHttpServletRequest();
    var controller = new Transactions(orders, accounts, 1);
    when(accounts.require(request, "BUYER")).thenReturn(1L);
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    when(orders.create(1, null, "test-key"))
        .thenAnswer(
            i -> {
              entered.countDown();
              release.await(5, TimeUnit.SECONDS);
              throw new Problem(409, "out of stock");
            })
        .thenReturn("same-order");
    try (var pool = Executors.newSingleThreadExecutor()) {
      var first = pool.submit(() -> controller.create(request, "test-key", null));
      try {
        assertTrue(entered.await(5, TimeUnit.SECONDS));
        assertEquals(
            429,
            assertThrows(Problem.class, () -> controller.create(request, "test-key", null)).code);
      } finally {
        release.countDown();
      }
      assertInstanceOf(
          Problem.class, assertThrows(ExecutionException.class, first::get).getCause());
      assertEquals(
          java.util.Map.of("id", "same-order"), controller.create(request, "test-key", null));
    }
  }
}
