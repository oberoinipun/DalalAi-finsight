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
 * The Risk Analyzer agent's verdict for one company, produced by Claude (or the
 * deterministic mock analyzer when no API key is present).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("risk_analyses")
@CompoundIndex(name = "symbol_analyzedAt", def = "{'symbol': 1, 'analyzedAt': -1}")
public class RiskAnalysis {

    @Id
    private String id;

    @Indexed
    private String symbol;
    private String companyName;
    private String snapshotId;

    /** 0 (calm) … 100 (severe). */
    private int riskScore;
    private RiskLevel riskLevel;

    /** Short, human-readable signals, e.g. "Volume 3.1x average". */
    private List<String> signals;

    /** One-paragraph analyst summary. */
    private String summary;
    /** Actionable recommendation, e.g. "Monitor closely". */
    private String recommendation;
    /** Overall market sentiment read from news: POSITIVE / NEUTRAL / NEGATIVE. */
    private String sentiment;

    /** Model that produced this (e.g. claude-sonnet-4-6, or "mock-heuristic-v1"). */
    private String model;
    private boolean mock;

    @Indexed
    private Instant analyzedAt;
}
