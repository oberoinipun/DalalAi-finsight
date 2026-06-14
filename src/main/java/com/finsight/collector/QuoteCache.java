package com.finsight.collector;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.config.FinSightProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Caches live quotes in Redis with a short TTL so repeated pipeline runs within the
 * window don't re-hit the market API. Demonstrates the production concern of cost/
 * rate-limit control.
 */
@Component
public class QuoteCache {

    private static final Logger log = LoggerFactory.getLogger(QuoteCache.class);
    private static final String KEY_PREFIX = "finsight:quote:";

    private final RedisTemplate<String, Object> redis;
    private final ObjectMapper objectMapper;
    private final Duration ttl;

    public QuoteCache(RedisTemplate<String, Object> redis,
                      ObjectMapper objectMapper,
                      FinSightProperties properties) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.ttl = Duration.ofSeconds(properties.collector().quoteCacheTtlSeconds());
    }

    public Optional<Quote> get(String symbol) {
        try {
            Object raw = redis.opsForValue().get(KEY_PREFIX + symbol);
            if (raw == null) {
                return Optional.empty();
            }
            // Coerce whatever shape came back (Quote or a generic map) into a Quote.
            return Optional.of(objectMapper.convertValue(raw, Quote.class));
        } catch (Exception e) {
            log.debug("Quote cache miss/parse error for {}: {}", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    public void put(Quote quote) {
        try {
            redis.opsForValue().set(KEY_PREFIX + quote.symbol(), quote, ttl);
        } catch (Exception e) {
            log.debug("Failed to cache quote for {}: {}", quote.symbol(), e.getMessage());
        }
    }
}
