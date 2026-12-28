package shop;

import java.time.Duration;
import java.util.concurrent.atomic.LongAdder;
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

  record Stats(boolean redis, long memoryHits, long redisHits, long databaseReads, long errors) {}

  private record Entry(Object value, long until) {}

  private volatile Entry local;
  private long retryAt;
  private final LongAdder localHits = new LongAdder(),
      remoteHits = new LongAdder(),
      reads = new LongAdder(),
      errors = new LongAdder();

  Stats stats() {
    return new Stats(redis, localHits.sum(), remoteHits.sum(), reads.sum(), errors.sum());
  }

  Object categories() {
    Entry current = local;
    if (current != null && current.until - System.nanoTime() > 0) {
      localHits.increment();
      return current.value;
    }
    return load();
  }

  private synchronized Object load() {
    if (local != null && local.until - System.nanoTime() > 0) {
      localHits.increment();
      return local.value;
    }
    boolean useRedis = redis && (retryAt == 0 || System.nanoTime() - retryAt >= 0);
    if (useRedis) {
      try {
        String data = cache.opsForValue().get(key);
        if (data != null) {
          var rows = json.readTree(data);
          if (!rows.isArray()) throw new IllegalArgumentException("Invalid category cache");
          remoteHits.increment();
          return remember(rows);
        }
      } catch (RuntimeException ex) {
        unavailable(5);
        useRedis = false;
      }
    }
    var list = db.queryForList("select * from category order by id");
    reads.increment();
    if (useRedis) {
      try {
        cache.opsForValue().set(key, json.writeValueAsString(list), Duration.ofSeconds(45));
      } catch (RuntimeException ex) {
        unavailable(5);
      }
    }
    return remember(list);
  }

  private Object remember(Object value) {
    local = new Entry(value, System.nanoTime() + Duration.ofSeconds(3).toNanos());
    return value;
  }

  private void unavailable(int seconds) {
    errors.increment();
    retryAt = System.nanoTime() + Duration.ofSeconds(seconds).toNanos();
  }

  void invalidate() {
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            synchronized (CategoryCache.this) {
              local = null;
              if (redis) {
                try {
                  cache.delete(key);
                  retryAt = 0;
                } catch (RuntimeException ex) {
                  unavailable(46);
                }
              }
            }
          }
        });
  }
}
