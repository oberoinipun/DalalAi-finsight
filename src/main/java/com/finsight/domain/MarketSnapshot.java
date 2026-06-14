package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * A point-in-time snapshot of a company's market data, produced by the Data Collector agent.
 * Stored immutably for the audit trail; the Risk Analyzer reads the latest per symbol.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("market_snapshots")
@CompoundIndex(name = "symbol_collectedAt", def = "{'symbol': 1, 'collectedAt': -1}")
public class MarketSnapshot {

    @Id
    private String id;

    @Indexed
    private String symbol;
    private String companyName;

    private double currentPrice;
    private double previousClose;
    private double changePercent;
    private double dayHigh;
    private double dayLow;

    private long volume;
    private long avgVolume;
    /** volume / avgVolume — convenience for the rules engine and reports. */
    private double volumeMultiple;

    /** Recent news headlines gathered for sentiment/context. */
    private List<String> newsHeadlines;

    /** True when produced by the offline simulator (no Finnhub key). */
    private boolean simulated;

    @Indexed
    private Instant collectedAt;
}
