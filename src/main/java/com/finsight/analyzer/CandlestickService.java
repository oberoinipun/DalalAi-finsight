package com.finsight.analyzer;

import com.finsight.catalog.YahooFinanceClient;
import com.finsight.config.FinSightProperties;
import com.finsight.domain.MarketSnapshot;
import com.finsight.report.ChartFactory;
import com.finsight.repository.MarketSnapshotRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Builds OHLC candles for a stock (real Yahoo data, falling back to stored snapshots), renders a
 * candlestick chart, and detects classic candlestick patterns with plain-English explanations of
 * what they depict for that share. Patterns are computed from real data — only the explanations are
 * canned.
 */
@Service
public class CandlestickService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd MMM").withZone(ZoneId.systemDefault());

    private final YahooFinanceClient yahoo;
    private final MarketSnapshotRepository snapshotRepository;
    private final ChartFactory chartFactory;
    private final FinSightProperties properties;

    public CandlestickService(YahooFinanceClient yahoo,
                              MarketSnapshotRepository snapshotRepository,
                              ChartFactory chartFactory,
                              FinSightProperties properties) {
        this.yahoo = yahoo;
        this.snapshotRepository = snapshotRepository;
        this.chartFactory = chartFactory;
        this.properties = properties;
    }

    public record PatternHit(String name, String bias, String date, String explanation) {
        public String cssClass() { return bias.toLowerCase(); }   // bullish | bearish | neutral
    }

    public record CandleAnalysis(String chart, String trend, String overall, List<PatternHit> patterns,
                                 boolean hasData) {}

    public CandleAnalysis analyze(String symbol, String companyName) {
        List<Candle> candles = buildCandles(symbol);
        if (candles.size() < 5) {
            return new CandleAnalysis(null, "—", "Not enough price history to detect candlestick patterns yet.",
                    List.of(), false);
        }
        List<Candle> recent = candles.subList(Math.max(0, candles.size() - 45), candles.size());
        String chart = chartFactory.candlestickChart(recent, properties.market().currencySymbol());

        String trend = trend(candles);
        List<PatternHit> hits = detect(candles, trend);
        String overall = summary(symbol, companyName, candles, trend, hits);
        return new CandleAnalysis(chart, trend, overall, hits, true);
    }

    // ── candle construction ─────────────────────────────────────────────────
    private List<Candle> buildCandles(String symbol) {
        if ("yahoo".equals(properties.collector().source())) {
            var s = yahoo.fetch(symbol, "3mo", "1d");
            if (s.isPresent() && s.get().closes().size() >= 5) {
                var y = s.get();
                List<Candle> out = new ArrayList<>();
                for (int i = 0; i < y.closes().size(); i++) {
                    out.add(new Candle(
                            Instant.ofEpochSecond(y.timestamps().get(i)).atZone(ZoneId.systemDefault()).toLocalDate(),
                            y.opens().get(i), y.highs().get(i), y.lows().get(i), y.closes().get(i)));
                }
                return out;
            }
        }
        // Fallback: derive candles from stored snapshots (open ≈ previous close).
        List<MarketSnapshot> snaps = snapshotRepository.findTop60BySymbolOrderByCollectedAtDesc(symbol);
        Collections.reverse(snaps);
        List<Candle> out = new ArrayList<>();
        for (MarketSnapshot s : snaps) {
            out.add(new Candle(s.getCollectedAt().atZone(ZoneId.systemDefault()).toLocalDate(),
                    s.getPreviousClose(), s.getDayHigh(), s.getDayLow(), s.getCurrentPrice()));
        }
        return out;
    }

    // ── trend (10-day SMA vs last close) ────────────────────────────────────
    private String trend(List<Candle> c) {
        int n = c.size();
        if (n < 10) return "Sideways";
        double sma = c.subList(n - 10, n).stream().mapToDouble(Candle::close).average().orElse(0);
        double last = c.get(n - 1).close();
        if (last > sma * 1.01) return "Uptrend";
        if (last < sma * 0.99) return "Downtrend";
        return "Sideways";
    }

    private boolean up(String trend) { return "Uptrend".equals(trend); }
    private boolean down(String trend) { return "Downtrend".equals(trend); }

    // ── pattern detection over the last few sessions ────────────────────────
    private List<PatternHit> detect(List<Candle> c, String trend) {
        List<PatternHit> hits = new ArrayList<>();
        int n = c.size();
        // Scan the last 4 candles (most recent first) for notable patterns.
        for (int i = n - 1; i >= Math.max(1, n - 4); i--) {
            Candle cur = c.get(i), prev = c.get(i - 1);
            String d = DAY.format(cur.date().atStartOfDay(ZoneId.systemDefault()).toInstant());
            boolean small = cur.body() <= 0.1 * cur.range();
            double bodyToRange = cur.body() / cur.range();

            // 3-candle stars (only at the latest position to avoid noise)
            if (i == n - 1 && i >= 2) {
                Candle c2 = c.get(i - 2);
                if (!c2.bullish() && c2.body() > c2.range() * 0.5 && prev.body() < prev.range() * 0.4
                        && cur.bullish() && cur.close() > (c2.open() + c2.close()) / 2) {
                    hits.add(new PatternHit("Morning Star", "BULLISH", d,
                            "A three-candle bullish reversal: heavy selling, then indecision, then strong buying — buyers may be taking control after a decline."));
                    continue;
                }
                if (c2.bullish() && c2.body() > c2.range() * 0.5 && prev.body() < prev.range() * 0.4
                        && !cur.bullish() && cur.close() < (c2.open() + c2.close()) / 2) {
                    hits.add(new PatternHit("Evening Star", "BEARISH", d,
                            "A three-candle bearish reversal: strong buying, then indecision, then heavy selling — the up-move may be running out of steam."));
                    continue;
                }
            }

            // Engulfing
            if (!prev.bullish() && cur.bullish() && cur.open() <= prev.close() && cur.close() >= prev.open() && cur.body() > prev.body()) {
                hits.add(new PatternHit("Bullish Engulfing", "BULLISH", d,
                        "Today's green candle fully engulfs yesterday's red one — a strong sign buyers have overwhelmed sellers."));
                continue;
            }
            if (prev.bullish() && !cur.bullish() && cur.open() >= prev.close() && cur.close() <= prev.open() && cur.body() > prev.body()) {
                hits.add(new PatternHit("Bearish Engulfing", "BEARISH", d,
                        "Today's red candle fully engulfs yesterday's green one — sellers have taken control; caution on longs."));
                continue;
            }

            // Marubozu (strong momentum)
            if (bodyToRange >= 0.9) {
                if (cur.bullish()) hits.add(new PatternHit("Bullish Marubozu", "BULLISH", d,
                        "A full-bodied green candle with almost no wicks — decisive buying pressure all session."));
                else hits.add(new PatternHit("Bearish Marubozu", "BEARISH", d,
                        "A full-bodied red candle with almost no wicks — relentless selling all session."));
                continue;
            }

            // Hammer / Hanging Man (long lower shadow)
            if (cur.lowerShadow() >= 2 * cur.body() && cur.upperShadow() <= cur.body() && cur.body() > 0) {
                if (down(trend)) hits.add(new PatternHit("Hammer", "BULLISH", d,
                        "A long lower wick after a decline — sellers pushed it down but buyers slammed it back up; a potential bottom."));
                else if (up(trend)) hits.add(new PatternHit("Hanging Man", "BEARISH", d,
                        "A long lower wick after a rally — a warning that selling pressure is creeping in near the top."));
                continue;
            }

            // Shooting Star / Inverted Hammer (long upper shadow)
            if (cur.upperShadow() >= 2 * cur.body() && cur.lowerShadow() <= cur.body() && cur.body() > 0) {
                if (up(trend)) hits.add(new PatternHit("Shooting Star", "BEARISH", d,
                        "A long upper wick after a rally — buyers pushed up but were rejected; a potential top."));
                else if (down(trend)) hits.add(new PatternHit("Inverted Hammer", "BULLISH", d,
                        "A long upper wick after a decline — buyers are testing higher; a possible reversal signal."));
                continue;
            }

            // Doji / Spinning Top (indecision)
            if (small) {
                hits.add(new PatternHit("Doji", "NEUTRAL", d,
                        "Open and close are nearly equal — indecision between buyers and sellers; often precedes a reversal at trend extremes."));
                continue;
            }
            if (bodyToRange <= 0.3 && cur.upperShadow() >= cur.body() && cur.lowerShadow() >= cur.body()) {
                hits.add(new PatternHit("Spinning Top", "NEUTRAL", d,
                        "A small body with wicks on both sides — a balance of power and loss of momentum."));
            }
        }
        return hits.size() > 4 ? hits.subList(0, 4) : hits;
    }

    private String summary(String symbol, String name, List<Candle> c, String trend, List<PatternHit> hits) {
        long bull = hits.stream().filter(h -> "BULLISH".equals(h.bias())).count();
        long bear = hits.stream().filter(h -> "BEARISH".equals(h.bias())).count();
        String lean = bull > bear ? "bullish" : bear > bull ? "bearish" : "neutral / indecisive";
        String who = name != null ? name : symbol;
        String trendPhrase = switch (trend) {
            case "Uptrend" -> "an uptrend";
            case "Downtrend" -> "a downtrend";
            default -> "a sideways range";
        };
        if (hits.isEmpty()) {
            return "No classic candlestick pattern in %s's last few sessions — it's in %s."
                    .formatted(who, trendPhrase);
        }
        return "%s is in %s, and its recent candles lean %s — based on the %s below."
                .formatted(who, trendPhrase, lean, hits.size() == 1 ? "pattern" : "patterns");
    }
}
