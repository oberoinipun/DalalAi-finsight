package com.finsight.catalog;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Fetches <b>real</b> NSE market data from Yahoo Finance (no API key) using the public chart
 * endpoint with {@code .NS} symbols. Returns the current quote plus the daily close/volume
 * series, so it powers both live quotes and real historical backfill.
 */
@Component
public class YahooFinanceClient {

    private static final Logger log = LoggerFactory.getLogger(YahooFinanceClient.class);

    private final RestClient restClient;

    public YahooFinanceClient(RestClient.Builder builder) {
        this.restClient = builder
                .baseUrl("https://query1.finance.yahoo.com")
                .defaultHeader("User-Agent", "Mozilla/5.0 (X11; Linux x86_64) DalalAI/1.0")
                .build();
    }

    /** Parsed Yahoo series for one symbol (NSE). Daily close/volume are oldest → newest. */
    public record YahooSeries(
            String symbol, double price, double previousClose,
            double dayHigh, double dayLow, long volume, long avgVolume,
            List<Long> timestamps, List<Double> closes, List<Long> volumes,
            List<Double> opens, List<Double> highs, List<Double> lows,
            double open, double week52High, double week52Low
    ) {}

    /** Search Yahoo for NSE-listed equities by name/symbol (the long tail beyond the curated catalog). */
    public List<StockCatalog.SearchHit> search(String query, int limit) {
        List<StockCatalog.SearchHit> out = new ArrayList<>();
        if (query == null || query.isBlank()) {
            return out;
        }
        try {
            JsonNode root = restClient.get()
                    .uri(b -> b.path("/v1/finance/search")
                            .queryParam("q", query)
                            .queryParam("quotesCount", limit)
                            .queryParam("newsCount", 0)
                            .build())
                    .retrieve()
                    .body(JsonNode.class);
            JsonNode quotes = root == null ? null : root.path("quotes");
            if (quotes != null && quotes.isArray()) {
                for (JsonNode q : quotes) {
                    String sym = q.path("symbol").asText("");
                    if (!sym.endsWith(".NS") || !"EQUITY".equals(q.path("quoteType").asText(""))) {
                        continue;   // NSE equities only
                    }
                    String name = q.has("shortname") ? q.path("shortname").asText()
                            : q.path("longname").asText(sym);
                    String sector = q.path("sector").asText("Other");
                    out.add(new StockCatalog.SearchHit(sym.substring(0, sym.length() - 3), name,
                            sector.isBlank() ? "Other" : sector));
                }
            }
        } catch (Exception e) {
            log.warn("Yahoo search failed for '{}' ({})", query, e.getMessage());
        }
        return out;
    }

    public Optional<YahooSeries> fetch(String symbol, String range, String interval) {
        String yh = URLEncoder.encode(symbol, StandardCharsets.UTF_8) + ".NS";
        try {
            JsonNode root = restClient.get()
                    .uri(b -> b.path("/v8/finance/chart/" + yh)
                            .queryParam("interval", interval)
                            .queryParam("range", range)
                            .build())
                    .retrieve()
                    .body(JsonNode.class);

            JsonNode result = root == null ? null : root.path("chart").path("result");
            if (result == null || !result.isArray() || result.isEmpty()) {
                return Optional.empty();
            }
            JsonNode r = result.get(0);
            JsonNode meta = r.path("meta");
            double price = meta.path("regularMarketPrice").asDouble(0);
            if (price <= 0) {
                return Optional.empty();
            }
            double prevClose = meta.has("chartPreviousClose") ? meta.path("chartPreviousClose").asDouble(price)
                    : meta.path("previousClose").asDouble(price);
            double dayHigh = meta.path("regularMarketDayHigh").asDouble(price);
            double dayLow = meta.path("regularMarketDayLow").asDouble(price);
            long volume = meta.path("regularMarketVolume").asLong(0);
            double open = meta.path("regularMarketOpen").asDouble(prevClose);
            double week52High = meta.path("fiftyTwoWeekHigh").asDouble(dayHigh);
            double week52Low = meta.path("fiftyTwoWeekLow").asDouble(dayLow);

            List<Long> timestamps = new ArrayList<>();
            List<Double> closes = new ArrayList<>();
            List<Long> volumes = new ArrayList<>();
            List<Double> opens = new ArrayList<>();
            List<Double> highs = new ArrayList<>();
            List<Double> lows = new ArrayList<>();
            JsonNode ts = r.path("timestamp");
            JsonNode quote = r.path("indicators").path("quote");
            JsonNode q0 = quote.isArray() && !quote.isEmpty() ? quote.get(0) : null;
            JsonNode closeArr = q0 != null ? q0.path("close") : null;
            JsonNode openArr = q0 != null ? q0.path("open") : null;
            JsonNode highArr = q0 != null ? q0.path("high") : null;
            JsonNode lowArr = q0 != null ? q0.path("low") : null;
            JsonNode volArr = q0 != null ? q0.path("volume") : null;
            if (ts.isArray() && closeArr != null && closeArr.isArray()) {
                for (int i = 0; i < closeArr.size(); i++) {
                    if (closeArr.get(i).isNull()) continue;     // skip holidays/gaps
                    double c = closeArr.get(i).asDouble();
                    timestamps.add(ts.get(i).asLong());
                    closes.add(c);
                    volumes.add(volArr != null && !volArr.get(i).isNull() ? volArr.get(i).asLong() : 0L);
                    opens.add(openArr != null && !openArr.get(i).isNull() ? openArr.get(i).asDouble() : c);
                    highs.add(highArr != null && !highArr.get(i).isNull() ? highArr.get(i).asDouble() : c);
                    lows.add(lowArr != null && !lowArr.get(i).isNull() ? lowArr.get(i).asDouble() : c);
                }
            }

            long avgVolume = volumes.isEmpty() ? Math.max(volume, 1) :
                    (long) volumes.stream().skip(Math.max(0, volumes.size() - 30))
                            .mapToLong(Long::longValue).filter(v -> v > 0).average().orElse(volume);

            // Use the actual prior trading day's close so the daily change% is correct,
            // independent of the requested range (meta.chartPreviousClose is range-relative).
            if (closes.size() >= 2) {
                prevClose = closes.get(closes.size() - 2);
            }

            return Optional.of(new YahooSeries(symbol, round2(price), round2(prevClose),
                    round2(dayHigh), round2(dayLow), volume, avgVolume, timestamps, closes, volumes,
                    opens, highs, lows, round2(open), round2(week52High), round2(week52Low)));
        } catch (Exception e) {
            log.warn("Yahoo fetch failed for {} ({})", symbol, e.getMessage());
            return Optional.empty();
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
