package shop;

import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;
import tools.jackson.databind.ObjectMapper;

@Component
class Extras {
  final JdbcTemplate db;
  final StringRedisTemplate cache;
  final RabbitTemplate mq;
  final ObjectMapper json;

  @Value("${shop.redis}")
  boolean redis;

  @Value("${shop.rabbit}")
  boolean events;

  final String key = "kkshop:v1:categories";

  Extras(JdbcTemplate db, StringRedisTemplate cache, RabbitTemplate mq, ObjectMapper json) {
    this.db = db;
    this.cache = cache;
    this.mq = mq;
    this.json = json;
  }

  synchronized Object categories() {
    if (redis)
      try {
        var data = cache.opsForValue().get(key);
        if (data != null) return json.readTree(data);
      } catch (Exception ignored) {
      }
    var list = db.queryForList("select * from category order by id");
    if (redis)
      try {
        cache.opsForValue().set(key, json.writeValueAsString(list), Duration.ofSeconds(45));
      } catch (Exception ignored) {
      }
    return list;
  }

  void invalidate() {
    if (redis)
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            public void afterCommit() {
              synchronized (Extras.this) {
                try {
                  cache.delete(key);
                } catch (Exception ignored) {
                }
              }
            }
          });
  }

  @Scheduled(fixedDelay = 5000)
  void publish() {
    if (!events) return;
    try {
      var admin = new RabbitAdmin(mq.getConnectionFactory());
      admin.declareQueue(new org.springframework.amqp.core.Queue("kkshop.order.v1", true));
      for (var row :
          db.queryForList(
              "select id,oid,state from history where published=false order by id limit 50")) {
        var corr = new CorrelationData(row.get("id").toString());
        mq.convertAndSend("", "kkshop.order.v1", json.writeValueAsString(row), corr);
        if (!corr.getFuture().get(4, TimeUnit.SECONDS).ack()) break;
        db.update("update history set published=true where id=?", row.get("id"));
      }
    } catch (Exception e) {
      org.slf4j.LoggerFactory.getLogger(Extras.class).warn("Order outbox unavailable, will retry");
    }
  }
}
