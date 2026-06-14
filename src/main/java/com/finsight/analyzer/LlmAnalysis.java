package com.finsight.analyzer;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

import java.util.List;

/**
 * Structured analysis returned by the Risk Analyzer (Claude via Spring AI, or the
 * heuristic fallback). Field descriptions double as the schema Spring AI sends to Claude.
 */
@JsonClassDescription("Financial risk assessment for a single company based on its market snapshot")
public record LlmAnalysis(
        @JsonPropertyDescription("Integer risk score from 0 (calm) to 100 (severe)")
        int riskScore,

        @JsonPropertyDescription("3-5 short, concrete risk/observation signals")
        List<String> signals,

        @JsonPropertyDescription("One concise analyst-grade paragraph summarising the company's risk picture")
        String summary,

        @JsonPropertyDescription("A short actionable recommendation, e.g. 'Monitor closely' or 'No action'")
        String recommendation,

        @JsonPropertyDescription("Overall news sentiment: exactly one of POSITIVE, NEUTRAL, NEGATIVE")
        String sentiment
) {
}
