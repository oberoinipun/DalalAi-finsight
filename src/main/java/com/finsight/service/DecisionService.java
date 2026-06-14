package com.finsight.service;

import com.finsight.analyzer.Fundamentals;
import com.finsight.analyzer.Fundamentals.FundamentalSnapshot;
import com.finsight.analyzer.TechnicalIndicators;
import com.finsight.analyzer.TechnicalIndicators.TechnicalSnapshot;
import com.finsight.catalog.StockCatalog;
import com.finsight.config.FinSightProperties;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.RiskAnalysis;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.RiskAnalysisRepository;
import com.finsight.service.MarketIntelService.SectorSignal;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * The "DalalAI Verdict" — fuses technicals, AI risk, valuation, sector FII/DII flow and
 * (simulated) bulk deals into one explained Buy/Accumulate/Hold/Avoid call, so a user can
 * actually decide. This synthesis-with-reasons is what sets DalalAI apart from data-only tools.
 */
@Service
public class DecisionService {

    private static final List<String> INSTITUTIONS = List.of(
            "SBI Mutual Fund", "ICICI Prudential MF", "Nippon India MF", "HDFC MF", "Morgan Stanley",
            "Goldman Sachs (FPI)", "Vanguard", "Government of Singapore", "LIC", "Axis Mutual Fund");

    private final StockCatalog catalog;
    private final MarketSnapshotRepository snapshotRepository;
    private final RiskAnalysisRepository riskRepository;
    private final TechnicalIndicators indicators;
    private final Fundamentals fundamentals;
    private final MarketIntelService marketIntelService;
    private final String currency;

    public DecisionService(StockCatalog catalog,
                           MarketSnapshotRepository snapshotRepository,
                           RiskAnalysisRepository riskRepository,
                           TechnicalIndicators indicators,
                           Fundamentals fundamentals,
                           MarketIntelService marketIntelService,
                           FinSightProperties properties) {
        this.catalog = catalog;
        this.snapshotRepository = snapshotRepository;
        this.riskRepository = riskRepository;
        this.indicators = indicators;
        this.fundamentals = fundamentals;
        this.marketIntelService = marketIntelService;
        this.currency = properties.market().currencySymbol();
    }

    public record Factor(String label, String sign, String detail) {  // sign: POS | NEG | NEU
        public String icon() { return "POS".equals(sign) ? "▲" : "NEG".equals(sign) ? "▼" : "•"; }
        public String cssClass() { return "POS".equals(sign) ? "pos" : "NEG".equals(sign) ? "neg" : "neu"; }
    }

    public record BulkDeal(String date, String party, String action, String qty, double price) {
        public String cssClass() { return "BUY".equals(action) ? "pos" : "neg"; }
    }

    public record DecisionView(String verdict, String verdictClass, int confidence, String takeaway,
                               List<Factor> factors, String sectorFlowText, String sectorFlowClass,
                               List<BulkDeal> bulkDeals, boolean hasData) {}

    public DecisionView decide(String symbol, String name) {
        String sector = catalog.lookup(symbol).map(StockCatalog.Entry::sector).orElse("Other");
        double[] prices = priceSeries(symbol);
        if (prices.length < 5) {
            return new DecisionView("—", "neu", 0, "Not enough data to form a verdict yet.",
                    List.of(), null, "neu", List.of(), false);
        }
        TechnicalSnapshot t = indicators.compute(prices);
        RiskAnalysis risk = riskRepository.findFirstBySymbolOrderByAnalyzedAtDesc(symbol).orElse(null);
        FundamentalSnapshot f = fundamentals.forStock(symbol, sector);
        SectorSignal flow = marketIntelService.sectorFlow(sector);
        List<BulkDeal> deals = bulkDeals(symbol, t.lastPrice());

        List<Factor> factors = new ArrayList<>();
        int score = 0;

        // Trend
        if ("Uptrend".equals(t.trend())) { score++; factors.add(new Factor("Trend", "POS", "Price is above its 20 & 50-day averages — an uptrend.")); }
        else if ("Downtrend".equals(t.trend())) { score--; factors.add(new Factor("Trend", "NEG", "Price is below its moving averages — a downtrend.")); }
        else factors.add(new Factor("Trend", "NEU", "Sideways / range-bound."));

        // RSI
        if (t.rsi14() < 35) { score++; factors.add(new Factor("RSI %.0f".formatted(t.rsi14()), "POS", "Oversold — often due for a bounce.")); }
        else if (t.rsi14() > 70) { score--; factors.add(new Factor("RSI %.0f".formatted(t.rsi14()), "NEG", "Overbought — limited near-term upside.")); }
        else factors.add(new Factor("RSI %.0f".formatted(t.rsi14()), "NEU", "Momentum is neutral."));

        // MACD
        if (t.macdHistogram() > 0) { score++; factors.add(new Factor("MACD", "POS", "Bullish — MACD above its signal line.")); }
        else if (t.macdHistogram() < 0) { score--; factors.add(new Factor("MACD", "NEG", "Bearish — MACD below its signal line.")); }

        // Momentum
        if (t.momentum20Pct() > 3) { score++; factors.add(new Factor("Momentum", "POS", "Up %.1f%% over 20 sessions.".formatted(t.momentum20Pct()))); }
        else if (t.momentum20Pct() < -3) { score--; factors.add(new Factor("Momentum", "NEG", "Down %.1f%% over 20 sessions.".formatted(t.momentum20Pct()))); }

        // AI risk + sentiment
        if (risk != null) {
            switch (risk.getRiskLevel()) {
                case LOW -> { score++; factors.add(new Factor("AI Risk", "POS", "Low risk (%d/100) — %s.".formatted(risk.getRiskScore(), risk.getRecommendation()))); }
                case HIGH, CRITICAL -> { score--; factors.add(new Factor("AI Risk", "NEG", "Elevated risk (%d/100) — %s.".formatted(risk.getRiskScore(), risk.getRecommendation()))); }
                default -> factors.add(new Factor("AI Risk", "NEU", "Moderate risk (%d/100).".formatted(risk.getRiskScore())));
            }
            String s = risk.getSentiment();
            if ("POSITIVE".equalsIgnoreCase(s)) { score++; factors.add(new Factor("News sentiment", "POS", "Recent news skews positive.")); }
            else if ("NEGATIVE".equalsIgnoreCase(s)) { score--; factors.add(new Factor("News sentiment", "NEG", "Recent news skews negative.")); }
        }

        // Valuation
        if (f.peRatio() < f.sectorPe() * 0.9) { score++; factors.add(new Factor("Valuation", "POS", "P/E %.1f below the %s sector avg %.1f — relatively cheap.".formatted(f.peRatio(), sector, f.sectorPe()))); }
        else if (f.peRatio() > f.sectorPe() * 1.2) { score--; factors.add(new Factor("Valuation", "NEG", "P/E %.1f above the %s sector avg %.1f — relatively expensive.".formatted(f.peRatio(), sector, f.sectorPe()))); }
        else factors.add(new Factor("Valuation", "NEU", "P/E %.1f in line with the %s sector.".formatted(f.peRatio(), sector)));

        // Sector FII/DII flow
        String flowText = null, flowClass = "neu";
        if (flow != null) {
            if ("BUYING".equals(flow.direction()) && flow.streakDays() >= 3) {
                score++; flowClass = "pos";
                factors.add(new Factor("FII sector flow", "POS", "FIIs are net buyers in %s for %d sessions — a tailwind.".formatted(sector, flow.streakDays())));
            } else if ("SELLING".equals(flow.direction()) && flow.streakDays() >= 3) {
                score--; flowClass = "neg";
                factors.add(new Factor("FII sector flow", "NEG", "FIIs are net sellers in %s for %d sessions — a headwind.".formatted(sector, flow.streakDays())));
            } else {
                factors.add(new Factor("FII sector flow", "NEU", "Mixed FII flow in %s.".formatted(sector)));
            }
            flowText = "FIIs net %s in %s · %d-session streak · %s%.0f cr latest".formatted(
                    "BUYING".equals(flow.direction()) ? "buyers" : "sellers", sector, flow.streakDays(),
                    currency, flow.latestNetCr());
        }

        // Bulk / block deals
        if (!deals.isEmpty()) {
            long net = deals.stream().mapToLong(d -> "BUY".equals(d.action()) ? 1 : -1).sum();
            if (net > 0) { score++; factors.add(new Factor("Bulk deals", "POS", "Recent institutional buying (see below).")); }
            else if (net < 0) { score--; factors.add(new Factor("Bulk deals", "NEG", "Recent institutional selling (see below).")); }
        }

        // Verdict
        String verdict, vClass;
        if (score >= 3) { verdict = "BUY"; vClass = "buy"; }
        else if (score >= 1) { verdict = "ACCUMULATE"; vClass = "accumulate"; }
        else if (score >= -1) { verdict = "HOLD"; vClass = "hold"; }
        else { verdict = "AVOID"; vClass = "avoid"; }
        int confidence = Math.min(95, 55 + Math.abs(score) * 7);

        long pos = factors.stream().filter(x -> "POS".equals(x.sign())).count();
        long neg = factors.stream().filter(x -> "NEG".equals(x.sign())).count();
        String who = name != null ? name : symbol;
        String takeaway = "DalalAI leans %s on %s — %d supportive vs %d cautionary signal%s. Here's the breakdown:"
                .formatted(verdict, who, pos, neg, (pos + neg) == 1 ? "" : "s");

        return new DecisionView(verdict, vClass, confidence, takeaway, factors, flowText, flowClass, deals, true);
    }

    /** Illustrative bulk/block deals (no free feed exists; deterministic per symbol). */
    private List<BulkDeal> bulkDeals(String symbol, double price) {
        Random r = new Random(symbol.hashCode() * 31L + 7);
        List<BulkDeal> out = new ArrayList<>();
        if (r.nextDouble() < 0.45) {
            return out; // many stocks have no recent bulk deals
        }
        int count = 1 + r.nextInt(2);
        for (int i = 0; i < count; i++) {
            boolean buy = r.nextBoolean();
            out.add(new BulkDeal(
                    LocalDate.now().minusDays(1 + r.nextInt(6)).toString(),
                    INSTITUTIONS.get(r.nextInt(INSTITUTIONS.size())),
                    buy ? "BUY" : "SELL",
                    "%.1f lakh sh".formatted(0.5 + r.nextDouble() * 25),
                    Math.round(price * (0.97 + r.nextDouble() * 0.06) * 100) / 100.0));
        }
        return out;
    }

    /** One close per calendar day (last snapshot of each day), so multiple same-day runs
     *  don't skew indicators like RSI. */
    private double[] priceSeries(String symbol) {
        List<MarketSnapshot> snaps = snapshotRepository.findTop120BySymbolOrderByCollectedAtDesc(symbol);
        Collections.reverse(snaps); // oldest → newest
        java.util.LinkedHashMap<java.time.LocalDate, Double> byDay = new java.util.LinkedHashMap<>();
        for (MarketSnapshot s : snaps) {
            byDay.put(s.getCollectedAt().atZone(java.time.ZoneId.systemDefault()).toLocalDate(), s.getCurrentPrice());
        }
        return byDay.values().stream().mapToDouble(Double::doubleValue).toArray();
    }
}
