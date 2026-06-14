package com.finsight.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;

/**
 * A lightweight, Redis-backed per-client rate limiter on {@code /api/**} — the core capability
 * of an API gateway, applied in-process. (A standalone Spring Cloud Gateway would run this as a
 * separate reactive tier; that's a deployment choice, not a code change here.)
 */
@Component
public class ApiRateLimitFilter extends OncePerRequestFilter {

    private static final String KEY_PREFIX = "finsight:apirate:";

    private final StringRedisTemplate redis;
    private final int limitPerMinute;

    public ApiRateLimitFilter(StringRedisTemplate redis,
                              @Value("${finsight.gateway.rate-limit-per-minute:120}") int limitPerMinute) {
        this.redis = redis;
        this.limitPerMinute = limitPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String client = request.getRemoteAddr();
        String key = KEY_PREFIX + client + ":" + (Instant.now().getEpochSecond() / 60);
        Long count;
        try {
            count = redis.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redis.expire(key, Duration.ofMinutes(1));
            }
        } catch (Exception e) {
            chain.doFilter(request, response); // never fail closed on a Redis hiccup
            return;
        }

        if (count != null && count > limitPerMinute) {
            response.setStatus(429);
            response.setContentType("application/json");
            response.setHeader("Retry-After", "60");
            response.getWriter().write("{\"error\":\"rate_limit_exceeded\",\"limitPerMinute\":" + limitPerMinute + "}");
            return;
        }
        response.setHeader("X-RateLimit-Limit", String.valueOf(limitPerMinute));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limitPerMinute - (count == null ? 0 : count))));
        chain.doFilter(request, response);
    }
}
