package com.finsight.collector;

import com.finsight.catalog.StockCatalog;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Offline market-data source. Generates realistic quotes and headlines so the entire
 * platform runs end-to-end with zero external dependencies (no Finnhub key required).
 * Base prices come from the {@link StockCatalog}, so any stock the user adds works too.
 *
 * <p>It intentionally injects the occasional large move or volume spike so demos
 * actually trigger the Risk Analyzer and Alert agents.
 */
@Component
public class SimulatorMarketDataClient implements MarketDataClient {

    private final StockCatalog catalog;

    public SimulatorMarketDataClient(StockCatalog catalog) {
        this.catalog = catalog;
    }

    private static final List<String> POSITIVE_NEWS = List.of(
            "%s beats quarterly earnings expectations, raises full-year guidance",
            "Analysts upgrade %s to 'Buy' on strong product momentum",
            "%s announces $10B share buyback program",
            "%s expands into new markets, signals robust demand"
    );
    private static final List<String> NEUTRAL_NEWS = List.of(
            "%s to report earnings next week; investors await guidance",
            "%s holds annual shareholder meeting, reaffirms strategy",
            "%s names new regional operations head"
    );
    private static final List<String> NEGATIVE_NEWS = List.of(
            "%s shares slide after regulator opens inquiry",
            "%s misses revenue estimates amid weak demand",
            "Analysts cut %s price target citing margin pressure",
            "%s faces supply-chain disruption, warns on costs"
    );

    /** Plausible anchor price for a symbol. */
    public double basePrice(String symbol) {
        return catalog.basePrice(symbol);
    }

    @Override
    public Quote fetchQuote(String symbol) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double base = catalog.basePrice(symbol);
        double previousClose = round2(base * (1 + rnd.nextDouble(-0.02, 0.02)));

        // ~20% of the time, simulate a notable move so alerts have something to fire on.
        double dailyChangePct = rnd.nextDouble() < 0.20
                ? rnd.nextDouble(-9.0, 9.0)              // notable move
                : rnd.nextDouble(-2.5, 2.5);             // ordinary day
        double currentPrice = round2(previousClose * (1 + dailyChangePct / 100.0));

        double dayHigh = round2(Math.max(currentPrice, previousClose) * (1 + rnd.nextDouble(0, 0.015)));
        double dayLow = round2(Math.min(currentPrice, previousClose) * (1 - rnd.nextDouble(0, 0.015)));

        long avgVolume = 5_000_000L + (long) rnd.nextInt(45_000_000);
        // ~15% chance of a volume spike.
        double volMultiple = rnd.nextDouble() < 0.15 ? rnd.nextDouble(2.0, 4.0) : rnd.nextDouble(0.6, 1.6);
        long volume = (long) (avgVolume * volMultiple);

        return new Quote(symbol, currentPrice, previousClose,
                round2(dailyChangePct), dayHigh, dayLow, volume, avgVolume,
                Instant.now().getEpochSecond());
    }

    @Override
    public List<String> fetchHeadlines(String symbol, String companyName) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        String name = companyName != null ? companyName : symbol;
        List<String> headlines = new ArrayList<>();

        // Bias the headline mix randomly so sentiment varies across the watchlist.
        double roll = rnd.nextDouble();
        List<String> primary = roll < 0.35 ? NEGATIVE_NEWS : roll < 0.7 ? POSITIVE_NEWS : NEUTRAL_NEWS;
        headlines.add(primary.get(rnd.nextInt(primary.size())).formatted(name));
        headlines.add(NEUTRAL_NEWS.get(rnd.nextInt(NEUTRAL_NEWS.size())).formatted(name));
        if (rnd.nextBoolean()) {
            List<String> extra = rnd.nextBoolean() ? POSITIVE_NEWS : NEGATIVE_NEWS;
            headlines.add(extra.get(rnd.nextInt(extra.size())).formatted(name));
        }
        return headlines;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
