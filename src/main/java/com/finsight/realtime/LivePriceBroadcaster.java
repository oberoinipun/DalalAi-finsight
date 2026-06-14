package com.finsight.realtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.finsight.catalog.YahooFinanceClient;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.MarketSnapshot;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.service.WatchlistService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Pushes <b>real</b> last-traded prices to connected dashboards over WebSocket. It does NOT
 * fabricate movement: when the NSE is closed (evenings/weekends) prices stay flat at the last
 * close. During market hours, with a live provider, it refreshes real quotes every 60s.
 */
@Component
public class LivePriceBroadcaster {

    private final LivePriceHandler handler;
    private final WatchlistService watchlistService;
    private final MarketSnapshotRepository snapshotRepository;
    private final YahooFinanceClient yahoo;
    private final ObjectMapper objectMapper;
    private final boolean providerLive;

    /** symbol -> live price fetched during market hours (overrides last snapshot). */
    private final Map<String, Double> livePrices = new ConcurrentHashMap<>();

    public LivePriceBroadcaster(LivePriceHandler handler,
                                WatchlistService watchlistService,
                                MarketSnapshotRepository snapshotRepository,
                                YahooFinanceClient yahoo,
                                ObjectMapper objectMapper,
                                FinSightProperties properties) {
        this.handler = handler;
        this.watchlistService = watchlistService;
        this.snapshotRepository = snapshotRepository;
        this.yahoo = yahoo;
        this.objectMapper = objectMapper;
        this.providerLive = properties.collector().live();
    }

    public record Tick(String symbol, double price, double changePct) {}
    public record Payload(boolean marketOpen, List<Tick> ticks) {}

    /** Refresh real intraday prices — only while the market is open and a live provider is set. */
    @Scheduled(fixedDelay = 60_000)
    public void refresh() {
        if (!providerLive || !MarketHours.isOpen()) {
            return;
        }
        for (WatchedCompany c : watchlistService.active()) {
            yahoo.fetch(c.symbol(), "1d", "5m").ifPresent(y -> livePrices.put(c.symbol(), y.price()));
        }
    }

    @Scheduled(fixedDelay = 3000)
    public void broadcast() {
        if (handler.connections() == 0) {
            return;
        }
        boolean open = MarketHours.isOpen();
        List<Tick> ticks = new ArrayList<>();
        for (WatchedCompany c : watchlistService.active()) {
            MarketSnapshot snap = snapshotRepository.findFirstBySymbolOrderByCollectedAtDesc(c.symbol()).orElse(null);
            if (snap == null) {
                continue;
            }
            double price = livePrices.getOrDefault(c.symbol(), snap.getCurrentPrice());
            double changePct = snap.getPreviousClose() > 0
                    ? Math.round((price / snap.getPreviousClose() - 1) * 10000.0) / 100.0
                    : snap.getChangePercent();
            ticks.add(new Tick(c.symbol(), price, changePct));
        }
        try {
            handler.broadcast(objectMapper.writeValueAsString(new Payload(open, ticks)));
        } catch (Exception ignored) {
            // serialization failure shouldn't break the scheduler
        }
    }
}
