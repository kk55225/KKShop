package shop;

import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "shop.rabbit", havingValue = "true")
class NoticeBroker {
  static final String DEAD = OrderRelay.QUEUE + ".dead";
  private final OrderInbox inbox;

  NoticeBroker(OrderInbox inbox) {
    this.inbox = inbox;
  }

  @Bean
  Queue failedNotices() {
    return QueueBuilder.durable(DEAD).build();
  }

  @Bean
  Queue noticeQueue() {
    return QueueBuilder.durable(OrderRelay.QUEUE)
        .deadLetterExchange("")
        .deadLetterRoutingKey(DEAD)
        .build();
  }

  @RabbitListener(queues = OrderRelay.QUEUE)
  void receive(String eventId) {
    inbox.deliver(Long.parseLong(eventId));
  }
}
