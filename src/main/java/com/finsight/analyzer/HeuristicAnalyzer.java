package com.finsight.analyzer;

import com.finsight.domain.MarketSnapshot;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Deterministic, rule-based risk assessment used when no Anthropic API key is present
 * (so the full pipeline still runs in a demo). It mirrors the shape of the AI output.
 */
@Component
public class HeuristicAnalyzer {

    private static final List<String> NEGATIVE_WORDS = List.of(
            "slide", "miss", "misses", "cut", "inquiry", "disruption", "warns", "weak", "pressure", "probe", "lawsuit");
    private static final List<String> POSITIVE_WORDS = List.of(
            "beats", "upgrade", "buyback", "expands", "robust", "raises", "strong", "record");

    public LlmAnalysis analyze(MarketSnapshot s) {
        List<String> signals = new ArrayList<>();
        int score = 10;

        double absMove = Math.abs(s.getChangePercent());
        if (absMove >= 7) {
            score += 45;
            signals.add("Severe price move of %.2f%%".formatted(s.getChangePercent()));
        } else if (absMove >= 4) {
            score += 28;
            signals.add("Notable price move of %.2f%%".formatted(s.getChangePercent()));
        } else if (absMove >= 2) {
            score += 12;
            signals.add("Moderate price move of %.2f%%".formatted(s.getChangePercent()));
        } else {
            signals.add("Price stable (%.2f%%)".formatted(s.getChangePercent()));
        }

        if (s.getVolumeMultiple() >= 3) {
            score += 25;
            signals.add("Volume spike at %.1fx average".formatted(s.getVolumeMultiple()));
        } else if (s.getVolumeMultiple() >= 2) {
            score += 15;
            signals.add("Elevated volume at %.1fx average".formatted(s.getVolumeMultiple()));
        }

        String sentiment = scoreSentiment(s.getNewsHeadlines());
        switch (sentiment) {
            case "NEGATIVE" -> {
                score += 20;
                signals.add("Negative news sentiment detected");
            }
            case "POSITIVE" -> signals.add("Positive news sentiment");
            default -> signals.add("Neutral news flow");
        }

        if (s.getChangePercent() < 0 && absMove >= 4) {
            signals.add("Downside move combined with " + sentiment.toLowerCase(Locale.ROOT) + " headlines");
        }

        score = Math.min(100, score);
        String recommendation = score >= 70 ? "Escalate — review position and exposure"
                : score >= 40 ? "Monitor closely over the next session"
                : "No action — within normal range";

        String summary = ("%s shows a %.2f%% move on %.1fx average volume with %s news sentiment. "
                + "Composite risk score is %d/100, indicating %s near-term risk.")
                .formatted(s.getCompanyName(), s.getChangePercent(), s.getVolumeMultiple(),
                        sentiment.toLowerCase(Locale.ROOT), score,
                        score >= 70 ? "elevated" : score >= 40 ? "moderate" : "low");

        return new LlmAnalysis(score, signals, summary, recommendation, sentiment);
    }

    private String scoreSentiment(List<String> headlines) {
        if (headlines == null || headlines.isEmpty()) return "NEUTRAL";
        int sentiment = 0;
        for (String h : headlines) {
            String lower = h.toLowerCase(Locale.ROOT);
            for (String w : NEGATIVE_WORDS) if (lower.contains(w)) sentiment--;
            for (String w : POSITIVE_WORDS) if (lower.contains(w)) sentiment++;
        }
        return sentiment < 0 ? "NEGATIVE" : sentiment > 0 ? "POSITIVE" : "NEUTRAL";
    }
}
