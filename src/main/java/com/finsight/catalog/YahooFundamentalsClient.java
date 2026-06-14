package com.finsight.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.net.CookieManager;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/**
 * Fetches <b>real</b> company fundamentals for NSE stocks from Yahoo Finance's
 * {@code quoteSummary} endpoint (P/E, P/B, EPS, book value, market cap, dividend yield,
 * ROE, debt/equity, revenue growth, profit margin). Unlike the chart endpoint, this one
 * requires Yahoo's cookie + "crumb" handshake, so we run the {@code guce.yahoo.com/consent}
 * → {@code getcrumb} flow once (cookies kept by a {@link CookieManager}) and reuse the crumb,
 * refreshing it automatically on a 401. Results are cached in Redis (fundamentals barely move
 * intraday) to stay well under Yahoo's rate limits.
 */
@Component
public class YahooFundamentalsClient {

    private static final Logger log = LoggerFactory.getLogger(YahooFundamentalsClient.class);
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36";
    private static final String KEY_PREFIX = "finsight:fundamentals:";
    private static final Duration TTL = Duration.ofHours(12);
    private static final String MODULES = "summaryDetail,defaultKeyStatistics,financialData";

    /** Real fundamentals (per-share values in ₹, market cap in ₹ crore, percentages already ×100). */
    public record YahooFundamentals(
            double trailingPe, double forwardPe, double priceToBook, double eps, double bookValue,
            double marketCapCr, double dividendYieldPct, double roePct, double debtToEquity,
            double revenueGrowthPct, double profitMarginPct
    ) {}

    private final HttpClient http = HttpClient.newBuilder()
            .cookieHandler(new CookieManager())
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    private final RedisTemplate<String, Object> redis;
    private final ObjectMapper objectMapper;
    private volatile String crumb;

    public YahooFundamentalsClient(RedisTemplate<String, Object> redis, ObjectMapper objectMapper) {
        this.redis = redis;
        this.objectMapper = objectMapper;
    }

    public Optional<YahooFundamentals> fetch(String symbol) {
        // 1. Redis cache (fundamentals change slowly).
        try {
            Object raw = redis.opsForValue().get(KEY_PREFIX + symbol);
            if (raw != null) {
                return Optional.of(objectMapper.convertValue(raw, YahooFundamentals.class));
            }
        } catch (Exception e) {
            log.debug("Fundamentals cache read failed for {}: {}", symbol, e.getMessage());
        }

        // 2. Live fetch (one crumb-refresh retry on auth failure).
        try {
            JsonNode result = querySummary(symbol);
            if (result == null) {
                crumb = null;                       // force a fresh handshake
                result = querySummary(symbol);
            }
            if (result == null) {
                return Optional.empty();
            }
            YahooFundamentals f = parse(result);
            if (f == null) {
                return Optional.empty();
            }
            try {
                redis.opsForValue().set(KEY_PREFIX + symbol, f, TTL);
            } catch (Exception e) {
                log.debug("Fundamentals cache write failed for {}: {}", symbol, e.getMessage());
            }
            return Optional.of(f);
        } catch (Exception e) {
            log.warn("Yahoo fundamentals fetch failed for {} ({})", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    /** Returns the quoteSummary result node, or null if the crumb is missing/expired (caller retries). */
    private JsonNode querySummary(String symbol) throws Exception {
        if (crumb == null || crumb.isBlank()) {
            refreshCrumb();
        }
        if (crumb == null || crumb.isBlank()) {
            return null;
        }
        String url = "https://query1.finance.yahoo.com/v10/finance/quoteSummary/" + symbol + ".NS"
                + "?modules=" + MODULES + "&crumb=" + java.net.URLEncoder.encode(crumb, java.nio.charset.StandardCharsets.UTF_8);
        HttpResponse<String> resp = http.send(get(url), HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() == 401 || resp.statusCode() == 403) {
            return null;                            // crumb/cookie rejected → caller refreshes
        }
        if (resp.statusCode() != 200) {
            log.debug("quoteSummary {} → HTTP {}", symbol, resp.statusCode());
            return null;
        }
        JsonNode root = objectMapper.readTree(resp.body());
        JsonNode results = root.path("quoteSummary").path("result");
        if (!results.isArray() || results.isEmpty()) {
            return null;
        }
        return results.get(0);
    }

    /** Runs the Yahoo consent + crumb handshake; cookies are retained by the shared CookieManager. */
    private synchronized void refreshCrumb() throws Exception {
        if (crumb != null && !crumb.isBlank()) {
            return;                                 // another thread already refreshed
        }
        http.send(get("https://guce.yahoo.com/consent"), HttpResponse.BodyHandlers.discarding());
        HttpResponse<String> c = http.send(
                get("https://query1.finance.yahoo.com/v1/test/getcrumb"), HttpResponse.BodyHandlers.ofString());
        String body = c.body() == null ? "" : c.body().trim();
        if (c.statusCode() == 200 && !body.isBlank() && !body.contains("{") && body.length() < 32) {
            crumb = body;
            log.info("Obtained Yahoo fundamentals crumb");
        } else {
            log.warn("Yahoo crumb handshake failed (HTTP {})", c.statusCode());
        }
    }

    private static HttpRequest get(String url) {
        return HttpRequest.newBuilder(URI.create(url))
                .header("User-Agent", UA)
                .header("Accept", "*/*")
                .timeout(Duration.ofSeconds(15))
                .GET()
                .build();
    }

    private static YahooFundamentals parse(JsonNode r) {
        JsonNode sd = r.path("summaryDetail");
        JsonNode ks = r.path("defaultKeyStatistics");
        JsonNode fd = r.path("financialData");
        double pe = raw(sd, "trailingPE");
        double eps = raw(ks, "trailingEps");
        double bookValue = raw(ks, "bookValue");
        double marketCap = raw(sd, "marketCap");
        // Require at least one meaningful figure, else treat as "no real data".
        if (pe == 0 && eps == 0 && bookValue == 0 && marketCap == 0) {
            return null;
        }
        return new YahooFundamentals(
                r2(pe),
                r2(raw(sd, "forwardPE")),
                r2(raw(ks, "priceToBook")),
                r2(eps),
                r2(bookValue),
                r0(marketCap / 1e7),                          // rupees → crore
                r2(raw(sd, "dividendYield") * 100.0),         // fraction → %
                r2(raw(fd, "returnOnEquity") * 100.0),        // fraction → %
                r2(raw(fd, "debtToEquity") / 100.0),          // Yahoo reports D/E as a percentage
                r2(raw(fd, "revenueGrowth") * 100.0),         // fraction → %
                r2(raw(fd, "profitMargins") * 100.0));        // fraction → %
    }

    /** Yahoo wraps numbers as {"raw": n, "fmt": "..."}; returns 0 when absent/null. */
    private static double raw(JsonNode parent, String field) {
        JsonNode n = parent.path(field).path("raw");
        return n.isMissingNode() || n.isNull() ? 0.0 : n.asDouble(0.0);
    }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double r0(double v) { return Math.round(v); }
}
