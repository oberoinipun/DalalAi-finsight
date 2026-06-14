package com.finsight.web;

import com.finsight.catalog.StockCatalog;
import com.finsight.catalog.StockCatalog.SearchHit;
import com.finsight.catalog.YahooFinanceClient;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.service.WatchlistService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Stock search + dynamic watchlist management. */
@RestController
@Tag(name = "Watchlist", description = "Search stocks and manage the tracked watchlist")
public class WatchlistController {

    private final StockCatalog catalog;
    private final YahooFinanceClient yahoo;
    private final WatchlistService watchlistService;

    public WatchlistController(StockCatalog catalog, YahooFinanceClient yahoo, WatchlistService watchlistService) {
        this.catalog = catalog;
        this.yahoo = yahoo;
        this.watchlistService = watchlistService;
    }

    @GetMapping("/api/stocks/search")
    @Operation(summary = "Search NSE stocks — curated catalog first, then Yahoo's full universe")
    public List<SearchHit> search(@RequestParam(name = "q", required = false) String q) {
        List<SearchHit> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // Curated catalog first (has good sectors + base prices).
        for (StockCatalog.Entry e : catalog.search(q, 8)) {
            if (seen.add(e.symbol())) out.add(new SearchHit(e.symbol(), e.name(), e.sector()));
        }
        // Then anything else listed on NSE (e.g. Kaynes, newer/smaller names).
        for (SearchHit h : yahoo.search(q, 10)) {
            if (seen.add(h.symbol())) out.add(h);
        }
        return out.size() > 12 ? out.subList(0, 12) : out;
    }

    @GetMapping("/api/watchlist")
    @Operation(summary = "List the currently tracked stocks")
    public List<WatchedCompany> watchlist() {
        return watchlistService.active();
    }

    @PostMapping("/api/watchlist/{symbol}")
    @Operation(summary = "Add a stock to the watchlist (backfills its history)")
    public WatchedCompany add(@PathVariable String symbol,
                              @RequestParam(required = false) String name,
                              @RequestParam(required = false) String sector) {
        return watchlistService.add(symbol, name, sector)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown symbol: " + symbol));
    }

    @DeleteMapping("/api/watchlist/{symbol}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Remove a stock from the watchlist")
    public void remove(@PathVariable String symbol) {
        watchlistService.remove(symbol);
    }
}
