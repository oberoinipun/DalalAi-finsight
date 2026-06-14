package com.finsight.analyzer;

import com.fasterxml.jackson.annotation.JsonClassDescription;
import com.fasterxml.jackson.annotation.JsonPropertyDescription;

/** Structured conviction call returned by the LLM (or the heuristic fallback). */
@JsonClassDescription("Investment conviction call for a single stock")
public record ConvictionDto(
        @JsonPropertyDescription("Exactly one of: BUY, HOLD, SELL")
        String rating,
        @JsonPropertyDescription("Confidence 0-100 in this call")
        int confidence,
        @JsonPropertyDescription("12-month target price as a number")
        double targetPrice,
        @JsonPropertyDescription("One-sentence rationale citing the key technical/fundamental drivers")
        String rationale
) {}
