package com.finsight.agent;

import com.finsight.collector.MarketDataClient;
import com.finsight.collector.Quote;
import com.finsight.collector.QuoteCache;
import com.finsight.collector.RedisRateLimiter;
import com.finsight.collector.FinnhubMarketDataClient;
import com.finsight.collector.SimulatorMarketDataClient;
import com.finsight.collector.YahooMarketDataClient;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.MarketSnapshot;
import com.finsight.progress.ProgressPublisher;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.service.WatchlistService;
import io.github.resilience4j.retry.annotation.Retry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Agent 1 — Data Collector.
 *
 * <p>For each watched company it fetches a live quote (served from the Redis cache when
 * fresh, otherwise from the market API under a Redis rate limiter) plus recent news
 * headlines, then persists an immutable {@link MarketSnapshot} for the audit trail.
 */
@Component
public class DataCollectorAgent {

    private static final Logger log = LoggerFactory.getLogger(DataCollectorAgent.class);

    private final MarketDataClient marketDataClient;
    private final QuoteCache quoteCache;
    private final RedisRateLimiter rateLimiter;
    private final MarketSnapshotRepository snapshotRepository;
    private final WatchlistService watchlistService;
    private final ProgressPublisher progress;
    private final String currency;
    private final boolean live;

    public DataCollectorAgent(FinnhubMarketDataClient finnhub,
                              SimulatorMarketDataClient simulator,
                              YahooMarketDataClient yahoo,
                              QuoteCache quoteCache,
                              RedisRateLimiter rateLimiter,
                              MarketSnapshotRepository snapshotRepository,
                              WatchlistService watchlistService,
                              ProgressPublisher progress,
                              FinSightProperties properties) {
        String source = properties.collector().source();
        this.marketDataClient = switch (source) {
            case "yahoo" -> yahoo;
            case "finnhub" -> finnhub;
            default -> simulator;
        };
        this.live = properties.collector().live();
        this.quoteCache = quoteCache;
        this.rateLimiter = rateLimiter;
        this.snapshotRepository = snapshotRepository;
        this.watchlistService = watchlistService;
        this.progress = progress;
        this.currency = properties.market().currencySymbol();
        log.info("DataCollectorAgent initialised with source={}", source.toUpperCase());
    }

    /** Collect and persist a snapshot for every company on the watchlist. */
    public List<MarketSnapshot> collectAll() {
        List<WatchedCompany> watchlist = watchlistService.active();
        log.info("Data Collector: gathering market data for {} companies", watchlist.size());

        List<MarketSnapshot> snapshots = new ArrayList<>();
        for (WatchedCompany company : watchlist) {
            try {
                MarketSnapshot snapshot = collectOne(company);
                snapshots.add(snapshot);
                progress.company("Data Collector", snapshot.getSymbol(),
                        "Collected %s — %s%.2f (%+.2f%%)".formatted(
                                snapshot.getSymbol(), currency, snapshot.getCurrentPrice(), snapshot.getChangePercent()));
            } catch (Exception e) {
                log.error("Failed to collect data for {}: {}", company.symbol(), e.getMessage());
            }
        }
        log.info("Data Collector: persisted {} snapshots", snapshots.size());
        return snapshots;
    }

    @Retry(name = "marketData")
    public MarketSnapshot collectOne(WatchedCompany company) {
        String symbol = company.symbol();

        Quote quote = quoteCache.get(symbol).orElseGet(() -> {
            if (live && !rateLimiter.tryAcquire()) {
                throw new IllegalStateException("Rate limit hit for " + symbol);
            }
            Quote fresh = marketDataClient.fetchQuote(symbol);
            quoteCache.put(fresh);
            return fresh;
        });

        List<String> headlines = marketDataClient.fetchHeadlines(symbol, company.name());

        MarketSnapshot snapshot = MarketSnapshot.builder()
                .symbol(symbol)
                .companyName(company.name())
                .currentPrice(quote.currentPrice())
                .previousClose(quote.previousClose())
                .changePercent(quote.changePercent())
                .dayHigh(quote.dayHigh())
                .dayLow(quote.dayLow())
                .volume(quote.volume())
                .avgVolume(quote.avgVolume())
                .volumeMultiple(Math.round(quote.volumeMultiple() * 100.0) / 100.0)
                .newsHeadlines(headlines)
                .simulated(!live)
                .collectedAt(Instant.now())
                .build();

        return snapshotRepository.save(snapshot);
    }
}
