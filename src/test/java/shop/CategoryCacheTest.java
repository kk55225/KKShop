package shop;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.*;
import tools.jackson.databind.ObjectMapper;

class CategoryCacheTest {
  @Test
  void redisFailureUsesDatabaseAndCommittedChangesEvictLocalCopy() {
    var redis = mock(StringRedisTemplate.class);
    var db = mock(JdbcTemplate.class);
    var cache = new CategoryCache(db, redis, new ObjectMapper());
    cache.redis = true;
    when(redis.opsForValue()).thenThrow(new IllegalStateException("offline"));
    when(redis.delete(anyString())).thenThrow(new IllegalStateException("offline"));
    List<Map<String, Object>> a = List.of(Map.of("id", 1)), b = List.of(Map.of("id", 2));
    when(db.queryForList(anyString())).thenReturn(a).thenReturn(b);
    assertSame(a, cache.categories());
    assertSame(a, cache.categories());
    TransactionSynchronizationManager.initSynchronization();
    try {
      cache.invalidate();
      assertSame(a, cache.categories());
      TransactionSynchronizationManager.getSynchronizations()
          .forEach(TransactionSynchronization::afterCommit);
      assertSame(b, cache.categories());
      verify(redis, times(1)).opsForValue();
      assertEquals(2, cache.stats().databaseReads());
      assertEquals(2, cache.stats().errors());
    } finally {
      TransactionSynchronizationManager.clearSynchronization();
    }
  }
}
