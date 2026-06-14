package com.finsight.service;

import com.finsight.catalog.StockCatalog;
import com.finsight.catalog.YahooFinanceClient;
import com.finsight.catalog.YahooFinanceClient.YahooSeries;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.MarketSnapshot;
import com.finsight.repository.MarketSnapshotRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Backfills daily price history so trend charts and risk metrics are meaningful immediately.
 * Uses <b>real</b> Yahoo history when the provider is "yahoo"; otherwise a realistic synthetic
 * series. Used by the startup seed and when a user adds a stock.
 */
@Service
public class HistoryBackfillService {

    private static final Logger log = LoggerFactory.getLogger(HistoryBackfillService.class);

    private final MarketSnapshotRepository snapshotRepository;
    private final StockCatalog catalog;
    private final YahooFinanceClient yahoo;
    private final FinSightProperties properties;

    public HistoryBackfillService(MarketSnapshotRepository snapshotRepository,
                                  StockCatalog catalog,
                                  YahooFinanceClient yahoo,
                                  FinSightProperties properties) {
        this.snapshotRepository = snapshotRepository;
        this.catalog = catalog;
        this.yahoo = yahoo;
        this.properties = properties;
    }

    public void backfillIfSparse(WatchedCompany company, int days) {
        if (days <= 0) {
            return;
        }
        if (snapshotRepository.findTop60BySymbolOrderByCollectedAtDesc(company.symbol()).size() >= days / 3) {
            return;
        }
        List<MarketSnapshot> series = "yahoo".equals(properties.collector().source())
                ? realSeries(company).orElseGet(() -> syntheticSeries(company, days))
                : syntheticSeries(company, days);
        snapshotRepository.saveAll(series);
    }

    /** Real daily history from Yahoo (3 months). */
    private java.util.Optional<List<MarketSnapshot>> realSeries(WatchedCompany c) {
        return yahoo.fetch(c.symbol(), "3mo", "1d").map(y -> {
            List<MarketSnapshot> out = new ArrayList<>();
            List<Double> closes = y.closes();
            List<Long> ts = y.timestamps();
            List<Long> vols = y.volumes();
            for (int i = 0; i < closes.size(); i++) {
                double close = closes.get(i);
                double prev = i > 0 ? closes.get(i - 1) : close;
                long vol = i < vols.size() ? vols.get(i) : y.avgVolume();
                out.add(MarketSnapshot.builder()
                        .symbol(c.symbol()).companyName(c.name())
                        .currentPrice(round2(close)).previousClose(round2(prev))
                        .changePercent(prev > 0 ? round2((close / prev - 1) * 100) : 0)
                        .dayHigh(round2(Math.max(close, prev) * 1.004)).dayLow(round2(Math.min(close, prev) * 0.996))
                        .volume(vol).avgVolume(y.avgVolume())
                        .volumeMultiple(y.avgVolume() > 0 ? round2((double) vol / y.avgVolume()) : 1.0)
                        .newsHeadlines(List.of()).simulated(false)
                        .collectedAt(Instant.ofEpochSecond(ts.get(i)))
                        .build());
            }
            log.info("HistoryBackfill: {} — {} real days from Yahoo", c.symbol(), out.size());
            return out;
        }).filter(l -> !l.isEmpty());
    }

    private List<MarketSnapshot> syntheticSeries(WatchedCompany company, int days) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double anchor = catalog.basePrice(company.symbol());
        double price = anchor * rnd.nextDouble(0.88, 1.04);
        double drift = Math.pow(anchor / price, 1.0 / days) - 1.0;
        long avgVolume = 5_000_000L + rnd.nextInt(45_000_000);
        double dailyVol = rnd.nextDouble(0.014, 0.018);

        List<MarketSnapshot> series = new ArrayList<>();
        Instant base = Instant.now().truncatedTo(ChronoUnit.DAYS);
        double prevClose = price;
        for (int i = days; i >= 1; i--) {
            double shock = (rnd.nextDouble(-1, 1) + rnd.nextDouble(-1, 1) + rnd.nextDouble(-1, 1)) / 3.0;
            double dailyReturn = drift + shock * dailyVol * 3.0;
            double current = round2(prevClose * (1 + dailyReturn));
            double volMultiple = rnd.nextDouble(0.6, 1.8);
            series.add(MarketSnapshot.builder()
                    .symbol(company.symbol()).companyName(company.name())
                    .currentPrice(current).previousClose(round2(prevClose))
                    .changePercent(round2(dailyReturn * 100))
                    .dayHigh(round2(Math.max(current, prevClose) * 1.005)).dayLow(round2(Math.min(current, prevClose) * 0.995))
                    .volume((long) (avgVolume * volMultiple)).avgVolume(avgVolume).volumeMultiple(round2(volMultiple))
                    .newsHeadlines(List.of()).simulated(true)
                    .collectedAt(base.minus(i, ChronoUnit.DAYS))
                    .build());
            prevClose = current;
        }
        return series;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
