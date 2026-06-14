package com.finsight.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

/**
 * Strongly-typed binding for all {@code finsight.*} settings in application.yml.
 */
@ConfigurationProperties(prefix = "finsight")
public record FinSightProperties(
        Market market,
        Collector collector,
        Analyzer analyzer,
        Alerts alerts,
        Reports reports,
        Pipeline pipeline,
        Seed seed,
        Risk risk,
        PortfolioConfig portfolio
) {

    public record Market(String region, String currencySymbol, String indexName) {}

    public record Seed(int historyDays) {}

    public record Risk(
            double riskFreeRate,
            int tradingDays,
            double varConfidence,
            double sectorConcentrationWarn,
            double correlationWarn
    ) {}

    public record PortfolioConfig(String name, List<HoldingConfig> holdings) {}

    public record HoldingConfig(String symbol, int quantity, double avgCost) {}

    public record Collector(
            String provider,
            String finnhubApiKey,
            String finnhubBaseUrl,
            long quoteCacheTtlSeconds,
            int rateLimitPerMinute,
            List<WatchedCompany> watchlist
    ) {
        /** Selected data source: yahoo (real) | finnhub | simulator. Defaults to yahoo. */
        public String source() {
            return provider == null || provider.isBlank() ? "yahoo" : provider.toLowerCase().trim();
        }

        public boolean live() {
            return !"simulator".equals(source());
        }
    }

    public record WatchedCompany(String symbol, String name, String sector) {}

    public record Analyzer(String provider, boolean mockWhenNoKey) {}

    public record Alerts(
            String slackWebhookUrl,
            String emailTo,
            double priceChangePercent,
            int riskScoreThreshold,
            double volumeSpikeMultiple
    ) {
        public boolean slackEnabled() {
            return slackWebhookUrl != null && !slackWebhookUrl.isBlank();
        }

        public boolean emailEnabled() {
            return emailTo != null && !emailTo.isBlank();
        }
    }

    public record Reports(String outputDir) {}

    public record Pipeline(String scheduleCron, boolean runOnStartup) {}
}
