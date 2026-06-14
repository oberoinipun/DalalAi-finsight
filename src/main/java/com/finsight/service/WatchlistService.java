package com.finsight.service;

import com.finsight.catalog.StockCatalog;
import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.WatchedStock;
import com.finsight.repository.WatchlistRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Data-driven watchlist. The set of tracked stocks lives in MongoDB (not hardcoded), so users
 * can search the catalog and add/remove stocks at runtime. Seeded once from the config defaults.
 */
@Service
public class WatchlistService {

    private static final Logger log = LoggerFactory.getLogger(WatchlistService.class);

    private final WatchlistRepository repository;
    private final StockCatalog catalog;
    private final HistoryBackfillService backfill;
    private final FinSightProperties properties;

    public WatchlistService(WatchlistRepository repository,
                            StockCatalog catalog,
                            HistoryBackfillService backfill,
                            FinSightProperties properties) {
        this.repository = repository;
        this.catalog = catalog;
        this.backfill = backfill;
        this.properties = properties;
    }

    /** The stocks currently tracked, as the lightweight {@link WatchedCompany} the agents use. */
    public List<WatchedCompany> active() {
        return repository.findAllByOrderByAddedAtAsc().stream()
                .map(w -> new WatchedCompany(w.getSymbol(), w.getName(), w.getSector()))
                .toList();
    }

    /** Seed the default watchlist from config on first run. */
    public void ensureSeeded() {
        if (repository.count() > 0) {
            return;
        }
        List<WatchedStock> defaults = properties.collector().watchlist().stream()
                .map(c -> WatchedStock.builder()
                        .symbol(c.symbol()).name(c.name()).sector(c.sector()).addedAt(Instant.now())
                        .build())
                .toList();
        repository.saveAll(defaults);
        log.info("WatchlistService: seeded {} default stocks", defaults.size());
    }

    /**
     * Add a stock and backfill its history. Uses the curated catalog when available (best sector +
     * base price); otherwise accepts the name/sector resolved from search (Yahoo's long tail), so any
     * NSE-listed stock — Kaynes, newer/smaller names — can be added.
     */
    public Optional<WatchedCompany> add(String symbol, String name, String sector) {
        if (symbol == null || symbol.isBlank()) {
            return Optional.empty();
        }
        String sym = symbol.toUpperCase();
        WatchedCompany company = catalog.lookup(sym)
                .map(e -> new WatchedCompany(e.symbol(), e.name(), e.sector()))
                .orElseGet(() -> new WatchedCompany(sym,
                        (name == null || name.isBlank()) ? sym : name,
                        (sector == null || sector.isBlank()) ? "Other" : sector));
        repository.save(WatchedStock.builder()
                .symbol(company.symbol()).name(company.name()).sector(company.sector()).addedAt(Instant.now())
                .build());
        backfill.backfillIfSparse(company, properties.seed().historyDays());
        log.info("WatchlistService: added {}", company.symbol());
        return Optional.of(company);
    }

    public void remove(String symbol) {
        repository.deleteById(symbol.toUpperCase());
        log.info("WatchlistService: removed {}", symbol);
    }
}
