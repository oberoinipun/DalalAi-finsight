package com.finsight.collector;

import com.finsight.catalog.YahooFinanceClient;
import com.finsight.catalog.YahooFinanceClient.YahooSeries;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Real NSE market data via Yahoo Finance. Falls back to the simulator per-symbol if a fetch
 * fails (network/blocked/unknown symbol), so the pipeline never hard-fails.
 *
 * <p>Note: price, change, day range and volume are <b>real</b>. News headlines aren't available
 * free, so those remain simulated — sentiment is therefore illustrative, prices are not.
 */
@Component
public class YahooMarketDataClient implements MarketDataClient {

    private final YahooFinanceClient yahoo;
    private final SimulatorMarketDataClient simulator;

    public YahooMarketDataClient(YahooFinanceClient yahoo, SimulatorMarketDataClient simulator) {
        this.yahoo = yahoo;
        this.simulator = simulator;
    }

    @Override
    public Quote fetchQuote(String symbol) {
        Optional<YahooSeries> s = yahoo.fetch(symbol, "1mo", "1d");
        if (s.isEmpty()) {
            return simulator.fetchQuote(symbol);
        }
        YahooSeries y = s.get();
        double changePercent = y.previousClose() > 0
                ? Math.round((y.price() / y.previousClose() - 1) * 10000.0) / 100.0 : 0;
        return new Quote(symbol, y.price(), y.previousClose(), changePercent,
                y.dayHigh(), y.dayLow(), y.volume(), y.avgVolume(), Instant.now().getEpochSecond());
    }

    @Override
    public List<String> fetchHeadlines(String symbol, String companyName) {
        // No free real news feed — reuse the simulator's contextual (synthetic) headlines.
        return simulator.fetchHeadlines(symbol, companyName);
    }
}
