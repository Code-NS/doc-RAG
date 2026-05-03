package com.rag.platform.service.cache;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.rag.platform.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
@ConditionalOnProperty(prefix = "rag.cache", name = "type", havingValue = "inmemory")
public class InMemoryCacheService implements CacheService {

    private final Cache<String, Object> cache;

    public InMemoryCacheService(AppProperties props) {
        long ttl = props.getCache().getTtlSeconds();
        this.cache = Caffeine.newBuilder()
                .expireAfterWrite(Duration.ofSeconds(ttl))
                .maximumSize(50_000)
                .recordStats()
                .build();
        log.info("InMemoryCacheService initialized (ttl={}s)", ttl);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> T get(String key, Class<T> type) {
        Object v = cache.getIfPresent(key);
        if (v == null) return null;
        if (type.isInstance(v)) return (T) v;
        return (T) v;
    }

    @Override public void put(String key, Object value) { cache.put(key, value); }

    @Override public void put(String key, Object value, long ttlSeconds) { cache.put(key, value); }

    @Override public void evict(String key) { cache.invalidate(key); }

    @Override
    public void evictPrefix(String prefix) {
        cache.asMap().keySet().removeIf(k -> k.startsWith(prefix));
    }
}
