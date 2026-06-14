package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** An AI conviction call for a stock (the Phase-2 "Top picks" output). */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("conviction_picks")
public class ConvictionPick {

    @Id
    private String id;

    private String symbol;
    private String name;
    private String sector;

    /** BUY | HOLD | SELL. */
    private String rating;
    private int confidence;          // 0-100
    private double currentPrice;
    private double targetPrice;
    private double upsidePct;
    private String rationale;

    // Inputs surfaced for transparency on the UI.
    private double rsi;
    private double macdHistogram;
    private double momentumPct;
    private double peRatio;
    private double roePct;
    private String trend;
    private String sentiment;

    private String model;
    private boolean mock;
    private Instant generatedAt;
}
