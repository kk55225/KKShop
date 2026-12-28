package shop;

import java.util.concurrent.TimeUnit;
import org.slf4j.*;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
class OrderRelay {
  static final String QUEUE = "kkshop.notices.v1";
  private static final Logger log = LoggerFactory.getLogger(OrderRelay.class);
  private final JdbcTemplate db;
  private final OrderInbox inbox;
  private final RabbitTemplate mq;
  private final boolean broker;

  OrderRelay(
      JdbcTemplate db,
      OrderInbox inbox,
      RabbitTemplate mq,
      @Value("${shop.rabbit}") boolean broker) {
    this.db = db;
    this.inbox = inbox;
    this.mq = mq;
    this.broker = broker;
  }

  @Scheduled(fixedDelay = 1500)
  void publish() {
    try {
      for (long id :
          db.queryForList(
              "select id from history where published=false order by id limit 100", Long.class)) {
        if (broker) send(id);
        else inbox.deliver(id);
        db.update(
            "update history set published=true,published_at=current_timestamp where id=? and"
                + " published=false",
            id);
      }
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    } catch (Exception ex) {
      log.warn(
          "Order notification delivery pending, will retry ({})", ex.getClass().getSimpleName());
    }
  }

  private void send(long id) throws Exception {
    var correlation = new CorrelationData();
    mq.convertAndSend("", QUEUE, Long.toString(id), correlation);
    var confirmed = correlation.getFuture().get(4, TimeUnit.SECONDS);
    if (!confirmed.ack() || correlation.getReturned() != null)
      throw new IllegalStateException("Notification was not routed");
  }
}
