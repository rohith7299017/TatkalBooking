package com.tatkal.inventory.common.config;

import com.tatkal.inventory.catalog.dto.CatalogDtos.FareQuoteResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.StationResponse;
import com.tatkal.inventory.catalog.dto.CatalogDtos.TrainRunDetailResponse;
import com.tatkal.inventory.catalog.service.CatalogReadService.StaticTrainSearchEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.RedisSerializer;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Configures cache-aside Redis caching:
 * - Static catalogue caches (stations, trainRuns, fares, trainSearch): 10 minutes
 * - Dynamic availability cache (availability): 10 seconds
 * - Uses per-cache typed Jackson 3 serializers so Java records, lists, BigDecimal,
 *   and java.time types round-trip cleanly without unsafe default typing.
 * - Falls back to MySQL on any Redis read/write failure instead of failing catalogue calls.
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    public static final String STATIONS_CACHE = "stations";
    public static final String TRAIN_RUNS_CACHE = "trainRuns";
    public static final String FARES_CACHE = "fares";
    public static final String TRAIN_SEARCH_CACHE = "trainSearch";
    public static final String AVAILABILITY_CACHE = "availability";

    private static final Duration STATIC_TTL = Duration.ofMinutes(10);
    private static final Duration AVAILABILITY_TTL = Duration.ofSeconds(10);

    static JsonMapper cacheJsonMapper() {
        return JsonMapper.builder().build();
    }

    static <T> RedisSerializer<T> typedJsonSerializer(Class<T> type) {
        return new JacksonJsonRedisSerializer<>(cacheJsonMapper(), type);
    }

    static <T> RedisSerializer<List<T>> typedListJsonSerializer(Class<T> elementType) {
        JsonMapper mapper = cacheJsonMapper();
        JavaType listType = mapper.getTypeFactory().constructCollectionType(List.class, elementType);
        return new JacksonJsonRedisSerializer<>(mapper, listType);
    }

    @Bean
    public RedisCacheManager cacheManager(RedisConnectionFactory connectionFactory) {
        RedisCacheConfiguration baseConfig = RedisCacheConfiguration.defaultCacheConfig()
                .entryTtl(STATIC_TTL)
                .disableCachingNullValues();

        Map<String, RedisCacheConfiguration> perCache = Map.of(
                STATIONS_CACHE, baseConfig.entryTtl(STATIC_TTL)
                        .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                                typedListJsonSerializer(StationResponse.class))),
                TRAIN_RUNS_CACHE, baseConfig.entryTtl(STATIC_TTL)
                        .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                                typedJsonSerializer(TrainRunDetailResponse.class))),
                FARES_CACHE, baseConfig.entryTtl(STATIC_TTL)
                        .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                                typedJsonSerializer(FareQuoteResponse.class))),
                TRAIN_SEARCH_CACHE, baseConfig.entryTtl(STATIC_TTL)
                        .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                                typedListJsonSerializer(StaticTrainSearchEntry.class))),
                AVAILABILITY_CACHE, baseConfig.entryTtl(AVAILABILITY_TTL)
                        .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(
                                typedJsonSerializer(Integer.class))));

        return RedisCacheManager.builder(connectionFactory)
                .cacheDefaults(baseConfig)
                .withInitialCacheConfigurations(perCache)
                .transactionAware()
                .build();
    }

    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException ex, Cache cache, Object key) {
                log.warn("Redis cache GET failed for cache={} key={}; falling back to DB: {}",
                        cache.getName(), key, ex.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException ex, Cache cache, Object key, Object value) {
                log.warn("Redis cache PUT failed for cache={} key={}: {}",
                        cache.getName(), key, ex.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException ex, Cache cache, Object key) {
                log.warn("Redis cache EVICT failed for cache={} key={}: {}",
                        cache.getName(), key, ex.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException ex, Cache cache) {
                log.warn("Redis cache CLEAR failed for cache={}: {}",
                        cache.getName(), ex.getMessage());
            }
        };
    }
}
