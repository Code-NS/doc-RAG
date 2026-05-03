package com.rag.platform.service.cache;

/**
 * Generic cache abstraction. Two implementations exist:
 *   - {@link RedisCacheService}    (selected when {@code rag.cache.type=redis} and the connection works)
 *   - {@link InMemoryCacheService} (Caffeine-based fallback)
 */
public interface CacheService {

    <T> T get(String key, Class<T> type);

    void put(String key, Object value);

    void put(String key, Object value, long ttlSeconds);

    void evict(String key);

    void evictPrefix(String prefix);
}
