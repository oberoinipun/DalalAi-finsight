package com.finsight.analyzer;

import com.finsight.domain.MarketSnapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Pure unit tests for the deterministic risk heuristic (no infrastructure needed). */
class HeuristicAnalyzerTest {

    private final HeuristicAnalyzer analyzer = new HeuristicAnalyzer();

    @Test
    @DisplayName("A severe drop with a volume spike and negative news scores high risk")
    void highRiskScenario() {
        MarketSnapshot s = MarketSnapshot.builder()
                .symbol("TSLA").companyName("Tesla Inc.")
                .currentPrice(220).previousClose(250).changePercent(-8.5)
                .volumeMultiple(3.2)
                .newsHeadlines(List.of("Tesla shares slide after regulator opens inquiry"))
                .collectedAt(Instant.now())
                .build();

        LlmAnalysis result = analyzer.analyze(s);

        assertThat(result.riskScore()).isGreaterThanOrEqualTo(70);
        assertThat(result.sentiment()).isEqualTo("NEGATIVE");
        assertThat(result.signals()).isNotEmpty();
        assertThat(result.recommendation()).isNotBlank();
    }

    @Test
    @DisplayName("A calm day with positive news scores low risk")
    void lowRiskScenario() {
        MarketSnapshot s = MarketSnapshot.builder()
                .symbol("AAPL").companyName("Apple Inc.")
                .currentPrice(196).previousClose(195).changePercent(0.5)
                .volumeMultiple(1.0)
                .newsHeadlines(List.of("Analysts upgrade Apple to 'Buy' on strong product momentum"))
                .collectedAt(Instant.now())
                .build();

        LlmAnalysis result = analyzer.analyze(s);

        assertThat(result.riskScore()).isLessThan(40);
        assertThat(result.sentiment()).isEqualTo("POSITIVE");
    }
}
