package shop;

import static org.mockito.Mockito.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.ReturnedMessage;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.jdbc.core.JdbcTemplate;

class OrderRelayTest {
  @Test
  void doNotMarkPublishedOnNackOrUnroutableReturn() {
    var db = mock(JdbcTemplate.class);
    var inbox = mock(OrderInbox.class);
    var broker = mock(RabbitTemplate.class);
    var relay = new OrderRelay(db, inbox, broker, true);
    when(db.queryForList(anyString(), eq(Long.class))).thenReturn(List.of(17L));
    doAnswer(i -> confirm(i.getArgument(3), false, false))
        .doAnswer(i -> confirm(i.getArgument(3), true, true))
        .doAnswer(i -> confirm(i.getArgument(3), true, false))
        .when(broker)
        .convertAndSend(eq(""), eq(OrderRelay.QUEUE), eq("17"), any(CorrelationData.class));
    relay.publish();
    relay.publish();
    verify(db, never()).update(anyString(), eq(17L));
    relay.publish();
    verify(db, times(1)).update(anyString(), eq(17L));
    verifyNoInteractions(inbox);
  }

  private Object confirm(CorrelationData data, boolean ack, boolean returned) {
    if (returned) data.setReturned(mock(ReturnedMessage.class));
    data.getFuture().complete(new CorrelationData.Confirm(ack, null));
    return null;
  }
}
