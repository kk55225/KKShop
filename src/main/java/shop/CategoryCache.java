package shop;

import java.time.Duration;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.*;
import tools.jackson.databind.ObjectMapper;

@Component
class CategoryCache {
  final JdbcTemplate db;
  final StringRedisTemplate cache;
  final ObjectMapper json;

  @Value("${shop.redis}")
  boolean redis;

  final String key = "kkshop:v1:categories";

  CategoryCache(JdbcTemplate db, StringRedisTemplate cache, ObjectMapper json) {
    this.db = db;
    this.cache = cache;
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
              synchronized (CategoryCache.this) {
                try {
                  cache.delete(key);
                } catch (Exception ignored) {
                }
              }
            }
          });
  }
}
