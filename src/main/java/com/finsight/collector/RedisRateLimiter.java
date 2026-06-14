package com.finsight.collector;

import com.finsight.config.FinSightProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

/**
 * A simple fixed-window rate limiter backed by Redis. Protects the free-tier market API
 * by capping outbound calls per minute across the whole application (works even if the
 * app is scaled horizontally, since the counter lives in Redis).
 */
@Component
public class RedisRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RedisRateLimiter.class);
    private static final String KEY_PREFIX = "finsight:ratelimit:marketdata:";

    private final StringRedisTemplate redis;
    private final int limitPerMinute;

    public RedisRateLimiter(StringRedisTemplate redis, FinSightProperties properties) {
        this.redis = redis;
        this.limitPerMinute = properties.collector().rateLimitPerMinute();
    }

    /**
     * @return true if a call is permitted in the current minute window.
     */
    public boolean tryAcquire() {
        String key = KEY_PREFIX + (Instant.now().getEpochSecond() / 60);
        Long count = redis.opsForValue().increment(key);
        if (count != null && count == 1L) {
            // First hit in this window — set it to expire so the key self-cleans.
            redis.expire(key, Duration.ofMinutes(1));
        }
        boolean allowed = count != null && count <= limitPerMinute;
        if (!allowed) {
            log.warn("Market-data rate limit reached ({} / {} this minute)", count, limitPerMinute);
        }
        return allowed;
    }
}
