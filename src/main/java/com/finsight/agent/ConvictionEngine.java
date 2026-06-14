package com.finsight.agent;

import com.finsight.analyzer.ConvictionDto;
import com.finsight.analyzer.Fundamentals;
import com.finsight.analyzer.Fundamentals.FundamentalSnapshot;
import com.finsight.analyzer.LlmService;
import com.finsight.analyzer.TechnicalIndicators;
import com.finsight.analyzer.TechnicalIndicators.TechnicalSnapshot;
import com.finsight.compliance.ComplianceAuditService;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.ConvictionPick;
import com.finsight.domain.MarketSnapshot;
import com.finsight.progress.ProgressPublisher;
import com.finsight.repository.ConvictionPickRepository;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.RiskAnalysisRepository;
import com.finsight.service.WatchlistService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Phase 2 — AI Conviction Engine.
 *
 * <p>For each watchlist stock it combines real technical indicators (RSI, MACD, SMA, momentum),
 * illustrative fundamentals (P/E, ROE, growth, D/E) and news sentiment, then asks the LLM
 * (Groq/Claude) for a Buy/Hold/Sell call with a confidence score, target price and rationale.
 * Falls back to a transparent rule-based call when no LLM key is set. Every call is audited.
 */
@Component
public class ConvictionEngine {

    private static final Logger log = LoggerFactory.getLogger(ConvictionEngine.class);
    private static final Map<String, Integer> RATING_RANK = Map.of("BUY", 0, "HOLD", 1, "SELL", 2);

    private static final String SYSTEM_PROMPT = """
            You are a senior Indian equity analyst. Given one stock's technical indicators,
            fundamentals and news sentiment, issue a single objective conviction call. Weigh the
            evidence; do not be perma-bullish. Respond ONLY with the requested JSON.
            """;

    private final WatchlistService watchlistService;
    private final MarketSnapshotRepository snapshotRepository;
    private final RiskAnalysisRepository riskRepository;
    private final TechnicalIndicators indicators;
    private final Fundamentals fundamentals;
    private final LlmService llm;
    private final ComplianceAuditService audit;
    private final ConvictionPickRepository pickRepository;
    private final ProgressPublisher progress;
    private final String currency;

    public ConvictionEngine(WatchlistService watchlistService,
                            MarketSnapshotRepository snapshotRepository,
                            RiskAnalysisRepository riskRepository,
                            TechnicalIndicators indicators,
                            Fundamentals fundamentals,
                            LlmService llm,
                            ComplianceAuditService audit,
                            ConvictionPickRepository pickRepository,
                            ProgressPublisher progress,
                            FinSightProperties properties) {
        this.watchlistService = watchlistService;
        this.snapshotRepository = snapshotRepository;
        this.riskRepository = riskRepository;
        this.indicators = indicators;
        this.fundamentals = fundamentals;
        this.llm = llm;
        this.audit = audit;
        this.pickRepository = pickRepository;
        this.progress = progress;
        this.currency = properties.market().currencySymbol();
    }

    /** Regenerate conviction picks for the whole watchlist (latest snapshot replaces the prior set). */
    public List<ConvictionPick> generateAll() {
        List<WatchedCompany> watch = watchlistService.active();
        progress.stage("Conviction Engine", "Generating AI conviction picks…", 5);
        pickRepository.deleteAll();

        for (WatchedCompany c : watch) {
            try {
                generateOne(c);
            } catch (Exception e) {
                log.warn("Conviction failed for {}: {}", c.symbol(), e.getMessage());
            }
        }
        progress.done("Conviction picks updated for " + watch.size() + " stocks");
        return ranked();
    }

    public List<ConvictionPick> ranked() {
        List<ConvictionPick> all = pickRepository.findAllByOrderByConfidenceDesc();
        all.sort(Comparator
                .comparingInt((ConvictionPick p) -> RATING_RANK.getOrDefault(p.getRating(), 1))
                .thenComparing(Comparator.comparingInt(ConvictionPick::getConfidence).reversed()));
        return all;
    }

    private void generateOne(WatchedCompany c) {
        double[] prices = priceSeries(c.symbol());
        if (prices.length < 30) {
            return; // not enough history yet
        }
        TechnicalSnapshot tech = indicators.compute(prices);
        FundamentalSnapshot fund = fundamentals.forStock(c.symbol(), c.sector());
        String sentiment = riskRepository.findFirstBySymbolOrderByAnalyzedAtDesc(c.symbol())
                .map(r -> r.getSentiment() == null ? "NEUTRAL" : r.getSentiment()).orElse("NEUTRAL");

        ConvictionDto dto;
        boolean mock = !llm.isLive();
        String model = llm.modelName();
        if (mock) {
            dto = heuristic(tech, fund, sentiment);
        } else {
            try {
                dto = llm.structured(SYSTEM_PROMPT, prompt(c, tech, fund, sentiment), ConvictionDto.class);
            } catch (Exception e) {
                log.warn("LLM conviction failed for {} ({}); using heuristic", c.symbol(), e.getMessage());
                dto = heuristic(tech, fund, sentiment);
                mock = true;
                model = "heuristic-v1 (fallback)";
            }
        }

        String rating = normalizeRating(dto.rating());
        double current = tech.lastPrice();
        double target = dto.targetPrice() > 0 ? dto.targetPrice() : current;
        double upside = current > 0 ? (target / current - 1) * 100 : 0;
        int confidence = Math.max(0, Math.min(100, dto.confidence()));

        ConvictionPick pick = ConvictionPick.builder()
                .symbol(c.symbol()).name(c.name()).sector(c.sector())
                .rating(rating).confidence(confidence)
                .currentPrice(r2(current)).targetPrice(r2(target)).upsidePct(r2(upside))
                .rationale(dto.rationale())
                .rsi(tech.rsi14()).macdHistogram(tech.macdHistogram()).momentumPct(tech.momentum20Pct())
                .peRatio(fund.peRatio()).roePct(fund.roePct()).trend(tech.trend()).sentiment(sentiment)
                .model(model).mock(mock).generatedAt(Instant.now())
                .build();
        pickRepository.save(pick);
        progress.company("Conviction Engine", c.symbol(),
                "%s %s (conf %d, target %s%.0f)".formatted(rating, c.symbol(), confidence, currency, target));
        audit.record("AI_CONVICTION_PICK", c.symbol(), model,
                "%s · confidence %d · target %s%.2f — %s".formatted(rating, confidence, currency, target, dto.rationale()));
    }

    private String prompt(WatchedCompany c, TechnicalSnapshot t, FundamentalSnapshot f, String sentiment) {
        return """
                Stock: %s (%s), sector %s
                --- Technicals ---
                Price: %s%.2f | SMA20: %.2f | SMA50: %.2f | Trend: %s
                RSI(14): %.1f | MACD histogram: %.4f | 20-day momentum: %.2f%%
                --- Fundamentals (illustrative) ---
                P/E: %.1f vs sector %.1f | ROE: %.1f%% | Revenue growth: %.1f%% | Debt/Equity: %.2f
                --- Sentiment ---
                News sentiment: %s

                Respond with ONLY this JSON (no markdown, no extra text):
                {"rating":"BUY|HOLD|SELL","confidence":<int 0-100>,"targetPrice":<number in INR>,"rationale":"<one sentence>"}
                """.formatted(
                c.name(), c.symbol(), c.sector(),
                currency, t.lastPrice(), t.sma20(), t.sma50(), t.trend(),
                t.rsi14(), t.macdHistogram(), t.momentum20Pct(),
                f.peRatio(), f.sectorPe(), f.roePct(), f.revenueGrowthPct(), f.debtToEquity(),
                sentiment);
    }

    /** Transparent rule-based conviction for offline mode. */
    private ConvictionDto heuristic(TechnicalSnapshot t, FundamentalSnapshot f, String sentiment) {
        int score = 50;
        if (t.rsi14() < 35) score += 14; else if (t.rsi14() > 70) score -= 14;
        score += t.macdHistogram() > 0 ? 10 : -10;
        if (t.momentum20Pct() > 3) score += 8; else if (t.momentum20Pct() < -3) score -= 8;
        if (f.peRatio() < f.sectorPe() * 0.9) score += 8; else if (f.peRatio() > f.sectorPe() * 1.2) score -= 8;
        if (f.roePct() > 18) score += 5;
        score += "POSITIVE".equalsIgnoreCase(sentiment) ? 8 : "NEGATIVE".equalsIgnoreCase(sentiment) ? -8 : 0;
        score += "Uptrend".equals(t.trend()) ? 6 : "Downtrend".equals(t.trend()) ? -6 : 0;

        String rating = score >= 62 ? "BUY" : score <= 42 ? "SELL" : "HOLD";
        int confidence = Math.max(50, Math.min(92, 50 + Math.abs(score - 50)));
        double mult = "BUY".equals(rating) ? 1.0 + Math.min(0.18, 0.06 + (score - 62) / 200.0)
                : "SELL".equals(rating) ? 0.90 : 1.03;
        double target = r2(t.lastPrice() * mult);
        String rationale = "%s: RSI %.0f, %s, P/E %.1f vs sector %.1f, %s news."
                .formatted(rating, t.rsi14(), t.trend().toLowerCase(Locale.ROOT),
                        f.peRatio(), f.sectorPe(), sentiment.toLowerCase(Locale.ROOT));
        return new ConvictionDto(rating, confidence, target, rationale);
    }

    private String normalizeRating(String r) {
        if (r == null) return "HOLD";
        String up = r.trim().toUpperCase(Locale.ROOT);
        return RATING_RANK.containsKey(up) ? up : "HOLD";
    }

    private double[] priceSeries(String symbol) {
        List<MarketSnapshot> snaps = snapshotRepository.findTop120BySymbolOrderByCollectedAtDesc(symbol);
        Collections.reverse(snaps);
        double[] prices = new double[snaps.size()];
        for (int i = 0; i < snaps.size(); i++) prices[i] = snaps.get(i).getCurrentPrice();
        return prices;
    }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }
}
