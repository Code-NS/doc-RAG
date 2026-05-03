package com.rag.platform.service.cache;

import com.rag.platform.config.AppProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.Cursor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "rag.cache", name = "type", havingValue = "redis", matchIfMissing = true)
public class RedisCacheService implements CacheService {

    private final RedisTemplate<String, Object> redis;
    private final AppProperties props;
    private final com.fasterxml.jackson.databind.ObjectMapper mapper;

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> type) {
        try {
            Object v = redis.opsForValue().get(key);
            if (v == null) return null;
            if (type.isInstance(v)) return (T) v;
            // If it was deserialized as a Map (e.g. by GenericJackson2JsonRedisSerializer),
            // convert it explicitly to the target type.
            return mapper.convertValue(v, type);
        } catch (Exception e) {
            log.warn("Redis GET failed for key {}: {}", key, e.getMessage());
            return null;
        }
    }

    @Override
    public void put(String key, Object value) {
        put(key, value, props.getCache().getTtlSeconds());
    }

    @Override
    public void put(String key, Object value, long ttlSeconds) {
        try {
            redis.opsForValue().set(key, value, Duration.ofSeconds(ttlSeconds));
        } catch (Exception e) {
            log.warn("Redis PUT failed: {}", e.getMessage());
        }
    }

    @Override
    public void evict(String key) {
        try { redis.delete(key); } catch (Exception e) { log.warn("Redis DEL failed: {}", e.getMessage()); }
    }

    @Override
    public void evictPrefix(String prefix) {
        try (Cursor<String> cursor = redis.scan(ScanOptions.scanOptions().match(prefix + "*").count(500).build())) {
            while (cursor.hasNext()) redis.delete(cursor.next());
        } catch (Exception e) {
            log.warn("Redis evictPrefix failed: {}", e.getMessage());
        }
    }
}
