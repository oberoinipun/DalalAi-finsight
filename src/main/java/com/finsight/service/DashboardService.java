package com.finsight.service;

import com.finsight.config.FinSightProperties;
import com.finsight.config.FinSightProperties.WatchedCompany;
import com.finsight.domain.Alert;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.PipelineRun;
import com.finsight.domain.Report;
import com.finsight.domain.RiskAnalysis;
import com.finsight.repository.AlertRepository;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.PipelineRunRepository;
import com.finsight.repository.ReportRepository;
import com.finsight.repository.RiskAnalysisRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Aggregates the data shown on the dashboard from the various repositories. */
@Service
public class DashboardService {

    private final MarketSnapshotRepository snapshotRepository;
    private final RiskAnalysisRepository analysisRepository;
    private final AlertRepository alertRepository;
    private final ReportRepository reportRepository;
    private final PipelineRunRepository runRepository;
    private final WatchlistService watchlistService;
    private final FinSightProperties properties;

    public DashboardService(MarketSnapshotRepository snapshotRepository,
                            RiskAnalysisRepository analysisRepository,
                            AlertRepository alertRepository,
                            ReportRepository reportRepository,
                            PipelineRunRepository runRepository,
                            WatchlistService watchlistService,
                            FinSightProperties properties) {
        this.snapshotRepository = snapshotRepository;
        this.analysisRepository = analysisRepository;
        this.alertRepository = alertRepository;
        this.reportRepository = reportRepository;
        this.runRepository = runRepository;
        this.watchlistService = watchlistService;
        this.properties = properties;
    }

    public DashboardData load() {
        List<WatchedCompany> watchlist = watchlistService.active();
        List<Row> rows = new ArrayList<>();
        for (WatchedCompany c : watchlist) {
            Optional<RiskAnalysis> analysis = analysisRepository.findFirstBySymbolOrderByAnalyzedAtDesc(c.symbol());
            Optional<MarketSnapshot> snapshot = snapshotRepository.findFirstBySymbolOrderByCollectedAtDesc(c.symbol());
            if (analysis.isEmpty() && snapshot.isEmpty()) {
                rows.add(new Row(c.symbol(), c.name(), 0, 0, 0, -1, "—", "—", "Awaiting first run"));
                continue;
            }
            RiskAnalysis a = analysis.orElse(null);
            MarketSnapshot s = snapshot.orElse(null);
            rows.add(new Row(
                    c.symbol(),
                    c.name(),
                    s != null ? s.getCurrentPrice() : 0,
                    s != null ? s.getChangePercent() : 0,
                    s != null ? s.getVolumeMultiple() : 0,
                    a != null ? a.getRiskScore() : -1,
                    a != null ? a.getRiskLevel().name() : "—",
                    a != null ? a.getSentiment() : "—",
                    a != null ? a.getRecommendation() : "—"));
        }

        rows.sort((x, y) -> Integer.compare(y.riskScore(), x.riskScore()));

        List<Alert> recentAlerts = alertRepository.findTop50ByOrderByCreatedAtDesc();
        List<Report> recentReports = reportRepository.findTop20ByOrderByGeneratedAtDesc();
        List<PipelineRun> recentRuns = runRepository.findTop20ByOrderByStartedAtDesc();
        PipelineRun lastRun = runRepository.findFirstByOrderByStartedAtDesc().orElse(null);

        int analyzed = (int) rows.stream().filter(r -> r.riskScore() >= 0).count();
        int avgRisk = analyzed == 0 ? 0 :
                (int) Math.round(rows.stream().filter(r -> r.riskScore() >= 0)
                        .mapToInt(Row::riskScore).average().orElse(0));

        // Distributions across analyzed companies, precomputed (label/count/percent/colour).
        int total = watchlist.size();
        List<Bar> riskDist = new ArrayList<>();
        riskDist.add(bar("LOW", rows, r -> r.riskLevel().equals("LOW"), total, "#22c55e"));
        riskDist.add(bar("MEDIUM", rows, r -> r.riskLevel().equals("MEDIUM"), total, "#eab308"));
        riskDist.add(bar("HIGH", rows, r -> r.riskLevel().equals("HIGH"), total, "#f97316"));
        riskDist.add(bar("CRITICAL", rows, r -> r.riskLevel().equals("CRITICAL"), total, "#ef4444"));

        List<Bar> sentimentDist = new ArrayList<>();
        sentimentDist.add(bar("POSITIVE", rows, r -> "POSITIVE".equalsIgnoreCase(r.sentiment()), total, "#22c55e"));
        sentimentDist.add(bar("NEUTRAL", rows, r -> "NEUTRAL".equalsIgnoreCase(r.sentiment()), total, "#94a3b8"));
        sentimentDist.add(bar("NEGATIVE", rows, r -> "NEGATIVE".equalsIgnoreCase(r.sentiment()), total, "#ef4444"));

        FinSightProperties.Market market = properties.market();
        return new DashboardData(
                market.region(),
                market.currencySymbol(),
                market.indexName(),
                watchlist.size(),
                avgRisk,
                recentAlerts.size(),
                switch (properties.collector().source()) {
                    case "yahoo" -> "Live · Yahoo (NSE)";
                    case "finnhub" -> "Live · Finnhub";
                    default -> "Simulated feed";
                },
                lastRun,
                rows,
                riskDist,
                sentimentDist,
                recentAlerts.stream().limit(15).toList(),
                recentReports.stream().limit(10).toList(),
                recentRuns);
    }

    private Bar bar(String label, List<Row> rows, java.util.function.Predicate<Row> match, int total, String color) {
        long count = rows.stream().filter(Row::analyzed).filter(match).count();
        int percent = total > 0 ? (int) (count * 100 / total) : 0;
        return new Bar(label, count, percent, color);
    }

    public record Bar(String label, long count, int percent, String color) {}

    public record DashboardData(
            String region,
            String currency,
            String indexName,
            int companyCount,
            int avgRisk,
            int totalAlerts,
            String mode,
            PipelineRun lastRun,
            List<Row> rows,
            List<Bar> riskDistribution,
            List<Bar> sentimentDistribution,
            List<Alert> recentAlerts,
            List<Report> recentReports,
            List<PipelineRun> recentRuns
    ) {}

    public record Row(
            String symbol,
            String name,
            double price,
            double changePercent,
            double volumeMultiple,
            int riskScore,
            String riskLevel,
            String sentiment,
            String recommendation
    ) {
        public String changeClass() {
            return changePercent >= 0 ? "pos" : "neg";
        }

        public String riskClass() {
            return riskLevel.toLowerCase();
        }

        public boolean analyzed() {
            return riskScore >= 0;
        }
    }
}
