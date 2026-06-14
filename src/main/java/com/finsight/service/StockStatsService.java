package com.finsight.service;

import com.finsight.analyzer.Fundamentals;
import com.finsight.analyzer.Fundamentals.FundamentalSnapshot;
import com.finsight.analyzer.TechnicalIndicators;
import com.finsight.analyzer.TechnicalIndicators.TechnicalSnapshot;
import com.finsight.catalog.StockCatalog;
import com.finsight.catalog.YahooFinanceClient;
import com.finsight.catalog.YahooFundamentalsClient;
import com.finsight.catalog.YahooFundamentalsClient.YahooFundamentals;
import com.finsight.config.FinSightProperties;
import com.finsight.domain.MarketSnapshot;
import com.finsight.repository.MarketSnapshotRepository;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Builds the full "Key Statistics" panel for a stock — price &amp; ranges, volume/turnover, moving
 * averages and momentum (real, from Yahoo/stored history), plus illustrative valuation, quality,
 * order-book and corporate figures (P/E, P/B, EPS, book/face value, market cap, dividend, delivery).
 */
@Service
public class StockStatsService {

    private final YahooFinanceClient yahoo;
    private final YahooFundamentalsClient yahooFundamentals;
    private final MarketSnapshotRepository snapshotRepository;
    private final TechnicalIndicators indicators;
    private final Fundamentals fundamentals;
    private final StockCatalog catalog;
    private final FinSightProperties properties;

    public StockStatsService(YahooFinanceClient yahoo, YahooFundamentalsClient yahooFundamentals,
                             MarketSnapshotRepository snapshotRepository,
                             TechnicalIndicators indicators, Fundamentals fundamentals,
                             StockCatalog catalog, FinSightProperties properties) {
        this.yahoo = yahoo;
        this.yahooFundamentals = yahooFundamentals;
        this.snapshotRepository = snapshotRepository;
        this.indicators = indicators;
        this.fundamentals = fundamentals;
        this.catalog = catalog;
        this.properties = properties;
    }

    public record KeyStats(
            boolean hasData,
            // price & range (real)
            double lastPrice, double open, double prevClose, double dayHigh, double dayLow,
            double week52High, double week52Low,
            // volume & value (real)
            long volume, long avgVolume, double volumeMultiple, double tradedValueCr, double deliveryPct,
            // moving averages / momentum (real)
            double sma20, double sma50, double sma200, double rsi14, double macdHistogram,
            double momentum20Pct, String trend,
            // valuation & quality (real from Yahoo when fundamentalsReal, else illustrative)
            boolean fundamentalsReal,
            double peRatio, double forwardPe, double pbRatio, double eps, double bookValue,
            double dividendYieldPct, double marketCapCr,
            double roePct, double revenueGrowthPct, double debtToEquity, double profitMarginPct,
            // illustrative — no free server-side feed
            double sectorPe, double faceValue,
            double bestBid, long bidQty, double bestAsk, long askQty
    ) {}

    public KeyStats stats(String symbol) {
        String sector = catalog.lookup(symbol).map(StockCatalog.Entry::sector).orElse("Other");
        double[] closes;
        double price, open, prevClose, dayHigh, dayLow, week52High, week52Low;
        long volume, avgVolume;

        var ys = "yahoo".equals(properties.collector().source())
                ? yahoo.fetch(symbol, "1y", "1d") : java.util.Optional.<YahooFinanceClient.YahooSeries>empty();
        if (ys.isPresent() && ys.get().closes().size() >= 5) {
            var y = ys.get();
            closes = y.closes().stream().mapToDouble(Double::doubleValue).toArray();
            price = y.price(); open = y.open(); prevClose = y.previousClose();
            dayHigh = y.dayHigh(); dayLow = y.dayLow();
            week52High = y.week52High(); week52Low = y.week52Low();
            volume = y.volume(); avgVolume = y.avgVolume();
        } else {
            // Fallback to stored snapshots (offline / simulator).
            List<MarketSnapshot> snaps = snapshotRepository.findTop120BySymbolOrderByCollectedAtDesc(symbol);
            if (snaps.isEmpty()) {
                return new KeyStats(false, 0,0,0,0,0,0,0, 0,0,0,0,0, 0,0,0,0,0,0,"—",
                        false, 0,0,0,0,0,0,0, 0,0,0,0, 0,0, 0,0,0,0);
            }
            Collections.reverse(snaps);
            closes = snaps.stream().mapToDouble(MarketSnapshot::getCurrentPrice).toArray();
            MarketSnapshot last = snaps.get(snaps.size() - 1);
            price = last.getCurrentPrice(); open = last.getPreviousClose(); prevClose = last.getPreviousClose();
            dayHigh = last.getDayHigh(); dayLow = last.getDayLow();
            week52High = Arrays.stream(closes).max().orElse(price);
            week52Low = Arrays.stream(closes).min().orElse(price);
            volume = last.getVolume(); avgVolume = last.getAvgVolume();
        }

        TechnicalSnapshot t = indicators.compute(closes);
        FundamentalSnapshot f = fundamentals.forStock(symbol, sector);
        Random r = new Random(symbol.hashCode() * 17L + 3);

        double tradedValueCr = r2(price * volume / 1e7);

        // Real fundamentals from Yahoo quoteSummary; fall back to illustrative if unavailable.
        java.util.Optional<YahooFundamentals> real = yahooFundamentals.fetch(symbol);
        boolean fundamentalsReal = real.isPresent();
        double peRatio, forwardPe, pbRatio, eps, bookValue, dividendYieldPct, marketCapCr,
                roePct, revenueGrowthPct, debtToEquity, profitMarginPct;
        if (real.isPresent()) {
            YahooFundamentals yf = real.get();
            peRatio = yf.trailingPe();
            forwardPe = yf.forwardPe();
            pbRatio = yf.priceToBook();
            eps = yf.eps();
            bookValue = yf.bookValue();
            dividendYieldPct = yf.dividendYieldPct();
            marketCapCr = yf.marketCapCr();
            roePct = yf.roePct();
            revenueGrowthPct = yf.revenueGrowthPct();
            debtToEquity = yf.debtToEquity();
            profitMarginPct = yf.profitMarginPct();
        } else {
            peRatio = f.peRatio();
            forwardPe = 0;
            pbRatio = f.pbRatio();
            eps = f.peRatio() > 0 ? r2(price / f.peRatio()) : 0;
            bookValue = f.pbRatio() > 0 ? r2(price / f.pbRatio()) : 0;
            dividendYieldPct = f.dividendYieldPct();
            marketCapCr = r0(price * f.sharesOutstandingCr());
            roePct = f.roePct();
            revenueGrowthPct = f.revenueGrowthPct();
            debtToEquity = f.debtToEquity();
            profitMarginPct = 0;
        }

        // No free server-side feed for these — kept illustrative and labelled in the UI.
        double sectorPe = f.sectorPe();
        double faceValue = f.faceValue();
        double bestBid = r2(price * 0.999), bestAsk = r2(price * 1.001);
        long bidQty = 500 + r.nextInt(50000), askQty = 500 + r.nextInt(50000);

        return new KeyStats(true,
                r2(price), r2(open), r2(prevClose), r2(dayHigh), r2(dayLow), r2(week52High), r2(week52Low),
                volume, avgVolume, r2(avgVolume > 0 ? (double) volume / avgVolume : 1.0), tradedValueCr, r2(35 + r.nextDouble() * 50),
                sma(closes, 20), sma(closes, 50), sma(closes, 200), t.rsi14(), t.macdHistogram(), t.momentum20Pct(), t.trend(),
                fundamentalsReal,
                peRatio, forwardPe, pbRatio, eps, bookValue, dividendYieldPct, marketCapCr,
                roePct, revenueGrowthPct, debtToEquity, profitMarginPct,
                sectorPe, faceValue,
                bestBid, bidQty, bestAsk, askQty);
    }

    private static double sma(double[] p, int n) {
        if (p.length == 0) return 0;
        int from = Math.max(0, p.length - n);
        double s = 0; int c = 0;
        for (int i = from; i < p.length; i++) { s += p[i]; c++; }
        return c == 0 ? 0 : Math.round(s / c * 100.0) / 100.0;
    }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double r0(double v) { return Math.round(v); }
}
