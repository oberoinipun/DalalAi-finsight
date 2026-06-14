package com.finsight.service;

import com.finsight.compliance.DisclaimerService;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.Portfolio;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.PortfolioRepository;
import org.springframework.stereotype.Service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Computes portfolio analytics with real financial math from each holding's price history:
 * Sharpe, Sortino, Beta (vs an equal-weight NIFTY proxy of the watchlist), historical
 * VaR(95%), maximum drawdown, sector concentration and average pairwise correlation.
 */
@Service
public class PortfolioRiskService {

    private static final DateTimeFormatter ASOF =
            DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm").withZone(ZoneId.systemDefault());

    private final PortfolioRepository portfolioRepository;
    private final MarketSnapshotRepository snapshotRepository;
    private final DisclaimerService disclaimerService;
    private final WatchlistService watchlistService;
    private final FinSightProperties properties;

    public PortfolioRiskService(PortfolioRepository portfolioRepository,
                                MarketSnapshotRepository snapshotRepository,
                                DisclaimerService disclaimerService,
                                WatchlistService watchlistService,
                                FinSightProperties properties) {
        this.portfolioRepository = portfolioRepository;
        this.snapshotRepository = snapshotRepository;
        this.disclaimerService = disclaimerService;
        this.watchlistService = watchlistService;
        this.properties = properties;
    }

    public Optional<RiskReport> latest() {
        return portfolioRepository.findFirstByOrderByCreatedAtAsc().map(this::analyze);
    }

    public RiskReport analyze(Portfolio portfolio) {
        FinSightProperties.Risk cfg = properties.risk();
        String currency = properties.market().currencySymbol();
        String now = ASOF.format(java.time.Instant.now());

        // Sector lookup + per-symbol return series across the whole watchlist (for the NIFTY proxy).
        Map<String, String> sectorOf = new LinkedHashMap<>();
        Map<String, double[]> returnsBySymbol = new LinkedHashMap<>();
        Map<String, Double> lastPrice = new LinkedHashMap<>();
        int minLen = Integer.MAX_VALUE;
        for (WatchedCompany c : watchlistService.active()) {
            sectorOf.put(c.symbol(), c.sector());
            double[] prices = priceSeries(c.symbol());
            if (prices.length >= 2) {
                double[] rets = returns(prices);
                returnsBySymbol.put(c.symbol(), rets);
                lastPrice.put(c.symbol(), prices[prices.length - 1]);
                minLen = Math.min(minLen, rets.length);
            }
        }
        if (minLen == Integer.MAX_VALUE) {
            minLen = 0;
        }

        // Holding rows + sector aggregation.
        List<HoldingRow> rows = new ArrayList<>();
        double totalValue = 0, totalInvested = 0;
        Map<String, Double> sectorValue = new LinkedHashMap<>();
        for (Portfolio.Holding h : portfolio.getHoldings()) {
            double price = lastPrice.getOrDefault(h.getSymbol(), h.getAvgCost());
            double value = price * h.getQuantity();
            double invested = h.getAvgCost() * h.getQuantity();
            totalValue += value;
            totalInvested += invested;
            String sector = sectorOf.getOrDefault(h.getSymbol(), "Other");
            sectorValue.merge(sector, value, Double::sum);
            rows.add(new HoldingRow(h.getSymbol(), nameOf(h.getSymbol()), sector,
                    h.getQuantity(), r2(h.getAvgCost()), r2(price), r2(value), 0,
                    r2(value - invested), pct(value - invested, invested)));
        }
        // Fill weight % now that totalValue is known.
        List<HoldingRow> withWeights = new ArrayList<>();
        for (HoldingRow r : rows) {
            withWeights.add(new HoldingRow(r.symbol(), r.name(), r.sector(), r.quantity(),
                    r.avgCost(), r.lastPrice(), r.value(), pct(r.value(), totalValue),
                    r.pnl(), r.pnlPct()));
        }

        // Build aligned portfolio & market return series.
        boolean hasSeries = minLen >= 5;
        double[] portfolioRet = new double[Math.max(minLen, 0)];
        double[] niftyRet = new double[Math.max(minLen, 0)];
        List<double[]> holdingAligned = new ArrayList<>();
        if (hasSeries) {
            double weightSum = 0;
            Map<String, Double> weight = new LinkedHashMap<>();
            for (Portfolio.Holding h : portfolio.getHoldings()) {
                if (returnsBySymbol.containsKey(h.getSymbol())) {
                    double w = lastPrice.get(h.getSymbol()) * h.getQuantity();
                    weight.put(h.getSymbol(), w);
                    weightSum += w;
                }
            }
            for (Map.Entry<String, Double> e : weight.entrySet()) {
                double[] aligned = tail(returnsBySymbol.get(e.getKey()), minLen);
                holdingAligned.add(aligned);
                double w = e.getValue() / weightSum;
                for (int t = 0; t < minLen; t++) {
                    portfolioRet[t] += w * aligned[t];
                }
            }
            // NIFTY proxy = equal-weight average of all watchlist symbols.
            List<double[]> all = new ArrayList<>();
            for (double[] r : returnsBySymbol.values()) {
                all.add(tail(r, minLen));
            }
            for (int t = 0; t < minLen; t++) {
                double sum = 0;
                for (double[] r : all) sum += r[t];
                niftyRet[t] = sum / all.size();
            }
        }

        // Metrics.
        double rfDaily = cfg.riskFreeRate() / cfg.tradingDays();
        double sqrtN = Math.sqrt(cfg.tradingDays());
        double meanP = hasSeries ? mean(portfolioRet) : 0;
        double stdP = hasSeries ? std(portfolioRet) : 0;
        double sharpe = stdP > 0 ? (meanP - rfDaily) / stdP * sqrtN : 0;
        double sortino = hasSeries ? sortino(portfolioRet, rfDaily, sqrtN) : 0;
        double beta = hasSeries && variance(niftyRet) > 0 ? covariance(portfolioRet, niftyRet) / variance(niftyRet) : 0;
        double annualVolPct = stdP * sqrtN * 100;
        double varPct = hasSeries ? -percentile(portfolioRet, 1 - cfg.varConfidence()) * 100 : 0;
        double varAmount = varPct / 100 * totalValue;
        double maxDdPct = hasSeries ? maxDrawdown(portfolioRet) * 100 : 0;
        double avgCorr = avgPairwiseCorrelation(holdingAligned);

        // Sector slices.
        List<SectorSlice> sectors = new ArrayList<>();
        String topSector = "—";
        double topSectorPct = 0;
        for (Map.Entry<String, Double> e : sectorValue.entrySet()) {
            double p = pct(e.getValue(), totalValue);
            sectors.add(new SectorSlice(e.getKey(), r2(e.getValue()), p));
            if (p > topSectorPct) { topSectorPct = p; topSector = e.getKey(); }
        }
        sectors.sort((a, b) -> Double.compare(b.value(), a.value()));

        // Warnings.
        List<String> warnings = new ArrayList<>();
        if (topSectorPct > cfg.sectorConcentrationWarn()) {
            warnings.add("High sector concentration: %.0f%% in %s (limit %.0f%%)"
                    .formatted(topSectorPct, topSector, cfg.sectorConcentrationWarn()));
        }
        if (avgCorr > cfg.correlationWarn()) {
            warnings.add("Holdings are highly correlated (avg ρ = %.2f) — limited diversification".formatted(avgCorr));
        }
        if (beta > 1.2) {
            warnings.add("Portfolio is more volatile than the market (β = %.2f)".formatted(beta));
        }
        if (maxDdPct > 25) {
            warnings.add("Large historical drawdown of %.1f%%".formatted(maxDdPct));
        }
        if (!hasSeries) {
            warnings.add("Limited price history — risk metrics will sharpen as more data accrues.");
        }

        return new RiskReport(
                portfolio.getName(), currency, now,
                r2(totalValue), r2(totalInvested), r2(totalValue - totalInvested), pct(totalValue - totalInvested, totalInvested),
                r2(sharpe), r2(sortino), r2(beta), r2(annualVolPct),
                r2(varAmount), r2(varPct), r2(maxDdPct), topSector, r2(topSectorPct), r2(avgCorr),
                hasSeries ? minLen : 0,
                withWeights, sectors, warnings, disclaimerService.text());
    }

    // ── data helpers ──────────────────────────────────────────────────────
    private double[] priceSeries(String symbol) {
        List<MarketSnapshot> snaps = snapshotRepository.findTop120BySymbolOrderByCollectedAtDesc(symbol);
        Collections.reverse(snaps); // oldest → newest
        double[] prices = new double[snaps.size()];
        for (int i = 0; i < snaps.size(); i++) prices[i] = snaps.get(i).getCurrentPrice();
        return prices;
    }

    private String nameOf(String symbol) {
        return watchlistService.active().stream()
                .filter(c -> c.symbol().equals(symbol)).map(WatchedCompany::name).findFirst().orElse(symbol);
    }

    // ── math helpers ──────────────────────────────────────────────────────
    private static double[] returns(double[] prices) {
        double[] r = new double[prices.length - 1];
        for (int i = 1; i < prices.length; i++) r[i - 1] = prices[i] / prices[i - 1] - 1.0;
        return r;
    }

    private static double[] tail(double[] a, int n) {
        return Arrays.copyOfRange(a, a.length - n, a.length);
    }

    private static double mean(double[] a) {
        double s = 0; for (double v : a) s += v; return a.length == 0 ? 0 : s / a.length;
    }

    private static double variance(double[] a) {
        if (a.length < 2) return 0;
        double m = mean(a), s = 0;
        for (double v : a) s += (v - m) * (v - m);
        return s / (a.length - 1);
    }

    private static double std(double[] a) {
        return Math.sqrt(variance(a));
    }

    private static double covariance(double[] x, double[] y) {
        if (x.length < 2) return 0;
        double mx = mean(x), my = mean(y), s = 0;
        for (int i = 0; i < x.length; i++) s += (x[i] - mx) * (y[i] - my);
        return s / (x.length - 1);
    }

    private static double correlation(double[] x, double[] y) {
        double sx = std(x), sy = std(y);
        return (sx > 0 && sy > 0) ? covariance(x, y) / (sx * sy) : 0;
    }

    private static double sortino(double[] r, double rfDaily, double sqrtN) {
        double downSq = 0; int n = 0;
        for (double v : r) { double d = Math.min(0, v - rfDaily); downSq += d * d; n++; }
        double dd = n == 0 ? 0 : Math.sqrt(downSq / n);
        return dd > 0 ? (mean(r) - rfDaily) / dd * sqrtN : 0;
    }

    private static double percentile(double[] a, double q) {
        if (a.length == 0) return 0;
        double[] sorted = a.clone();
        Arrays.sort(sorted);
        int idx = (int) Math.floor(q * (sorted.length - 1));
        return sorted[Math.max(0, Math.min(sorted.length - 1, idx))];
    }

    private static double maxDrawdown(double[] r) {
        double cum = 1.0, peak = 1.0, maxDd = 0;
        for (double v : r) {
            cum *= (1 + v);
            peak = Math.max(peak, cum);
            maxDd = Math.max(maxDd, (peak - cum) / peak);
        }
        return maxDd;
    }

    private static double avgPairwiseCorrelation(List<double[]> series) {
        if (series.size() < 2) return 0;
        double sum = 0; int pairs = 0;
        for (int i = 0; i < series.size(); i++)
            for (int j = i + 1; j < series.size(); j++) { sum += correlation(series.get(i), series.get(j)); pairs++; }
        return pairs == 0 ? 0 : sum / pairs;
    }

    private static double pct(double part, double whole) {
        return whole == 0 ? 0 : r2(part / whole * 100);
    }

    private static double r2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    // ── view model ────────────────────────────────────────────────────────
    public record RiskReport(
            String portfolioName, String currency, String asOf,
            double totalValue, double totalInvested, double totalPnl, double totalPnlPct,
            double sharpe, double sortino, double beta, double annualVolPct,
            double var95Amount, double var95Pct, double maxDrawdownPct,
            String topSector, double topSectorPct, double avgCorrelation,
            int dataPoints,
            List<HoldingRow> holdings, List<SectorSlice> sectors,
            List<String> warnings, String disclaimer
    ) {}

    public record HoldingRow(
            String symbol, String name, String sector, int quantity,
            double avgCost, double lastPrice, double value, double weightPct,
            double pnl, double pnlPct
    ) {
        public String pnlClass() { return pnl >= 0 ? "pos" : "neg"; }
    }

    public record SectorSlice(String sector, double value, double pct) {}
}
