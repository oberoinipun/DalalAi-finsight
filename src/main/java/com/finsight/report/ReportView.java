package com.finsight.report;

import java.util.List;

/** Immutable view model passed to the Thymeleaf report template. */
public record ReportView(
        String title,
        String periodLabel,
        String generatedAt,
        String analysisMode,
        String currency,
        int companyCount,
        int alertCount,
        int averageRiskScore,
        String topRiskSymbol,
        int topRiskScore,
        String riskChart,
        String changeChart,
        List<Row> rows,
        List<AlertRow> alerts
) {

    /** One company row in the report table. */
    public record Row(
            String symbol,
            String name,
            double price,
            double changePercent,
            double volumeMultiple,
            int riskScore,
            String riskLevel,
            String sentiment,
            String recommendation,
            List<String> signals
    ) {
        public String changeClass() {
            return changePercent >= 0 ? "pos" : "neg";
        }

        public String riskClass() {
            return riskLevel.toLowerCase();
        }
    }

    public record AlertRow(String symbol, String type, String severity, String message) {
        public String severityClass() {
            return severity.toLowerCase();
        }
    }
}
