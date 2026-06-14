package com.finsight.collector;

import com.fasterxml.jackson.databind.JsonNode;
import com.finsight.config.FinSightProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Live market data from Finnhub's free tier.
 *
 * <p>Finnhub's free {@code /quote} endpoint returns prices but not volume, so volume
 * is filled in from the simulator. Any API failure degrades gracefully to the
 * simulator so the pipeline never hard-fails on a flaky network or rate limit.
 */
@Component
public class FinnhubMarketDataClient implements MarketDataClient {

    private static final Logger log = LoggerFactory.getLogger(FinnhubMarketDataClient.class);

    private final RestClient restClient;
    private final FinSightProperties.Collector config;
    private final SimulatorMarketDataClient simulator;

    public FinnhubMarketDataClient(RestClient.Builder builder,
                                   FinSightProperties properties,
                                   SimulatorMarketDataClient simulator) {
        this.config = properties.collector();
        this.simulator = simulator;
        this.restClient = builder.baseUrl(config.finnhubBaseUrl()).build();
    }

    @Override
    public Quote fetchQuote(String symbol) {
        try {
            JsonNode q = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/quote")
                            .queryParam("symbol", symbol)
                            .queryParam("token", config.finnhubApiKey())
                            .build())
                    .retrieve()
                    .body(JsonNode.class);

            if (q == null || !q.hasNonNull("c") || q.get("c").asDouble() == 0.0) {
                log.warn("Finnhub returned no usable quote for {}; using simulator", symbol);
                return simulator.fetchQuote(symbol);
            }

            // Volume is not on the free quote endpoint — borrow realistic volume from the simulator.
            Quote sim = simulator.fetchQuote(symbol);
            long ts = q.hasNonNull("t") ? q.get("t").asLong() : Instant.now().getEpochSecond();
            return new Quote(
                    symbol,
                    q.get("c").asDouble(),
                    q.get("pc").asDouble(),
                    q.hasNonNull("dp") ? round2(q.get("dp").asDouble()) : 0.0,
                    q.hasNonNull("h") ? q.get("h").asDouble() : q.get("c").asDouble(),
                    q.hasNonNull("l") ? q.get("l").asDouble() : q.get("c").asDouble(),
                    sim.volume(),
                    sim.avgVolume(),
                    ts);
        } catch (Exception e) {
            log.warn("Finnhub quote call failed for {} ({}); using simulator", symbol, e.getMessage());
            return simulator.fetchQuote(symbol);
        }
    }

    @Override
    public List<String> fetchHeadlines(String symbol, String companyName) {
        try {
            LocalDate to = LocalDate.now();
            LocalDate from = to.minusDays(7);
            JsonNode news = restClient.get()
                    .uri(uriBuilder -> uriBuilder.path("/company-news")
                            .queryParam("symbol", symbol)
                            .queryParam("from", from)
                            .queryParam("to", to)
                            .queryParam("token", config.finnhubApiKey())
                            .build())
                    .retrieve()
                    .body(JsonNode.class);

            if (news == null || !news.isArray() || news.isEmpty()) {
                return simulator.fetchHeadlines(symbol, companyName);
            }
            List<String> headlines = new ArrayList<>();
            for (JsonNode item : news) {
                if (item.hasNonNull("headline")) {
                    headlines.add(item.get("headline").asText());
                }
                if (headlines.size() >= 5) break;
            }
            return headlines.isEmpty() ? simulator.fetchHeadlines(symbol, companyName) : headlines;
        } catch (Exception e) {
            log.warn("Finnhub news call failed for {} ({}); using simulator", symbol, e.getMessage());
            return simulator.fetchHeadlines(symbol, companyName);
        }
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }
}
