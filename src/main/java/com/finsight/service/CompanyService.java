package com.finsight.service;

import com.finsight.config.FinSightProperties;
import com.finsight.domain.Alert;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.RiskAnalysis;
import com.finsight.report.ChartFactory;
import com.finsight.repository.AlertRepository;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.RiskAnalysisRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Builds the per-company drill-down view (trend chart, history, analyses, alerts). */
@Service
public class CompanyService {

    private final MarketSnapshotRepository snapshotRepository;
    private final RiskAnalysisRepository analysisRepository;
    private final AlertRepository alertRepository;
    private final ChartFactory chartFactory;
    private final WatchlistService watchlistService;
    private final FinSightProperties properties;

    public CompanyService(MarketSnapshotRepository snapshotRepository,
                          RiskAnalysisRepository analysisRepository,
                          AlertRepository alertRepository,
                          ChartFactory chartFactory,
                          WatchlistService watchlistService,
                          FinSightProperties properties) {
        this.snapshotRepository = snapshotRepository;
        this.analysisRepository = analysisRepository;
        this.alertRepository = alertRepository;
        this.chartFactory = chartFactory;
        this.watchlistService = watchlistService;
        this.properties = properties;
    }

    public CompanyView load(String symbol) {
        String sym = symbol.toUpperCase();
        List<MarketSnapshot> snapshots = snapshotRepository.findTop60BySymbolOrderByCollectedAtDesc(sym);
        List<RiskAnalysis> analyses = analysisRepository.findTop10BySymbolOrderByAnalyzedAtDesc(sym);
        List<Alert> alerts = alertRepository.findTop20BySymbolOrderByCreatedAtDesc(sym);

        MarketSnapshot latest = snapshots.isEmpty() ? null : snapshots.get(0);
        RiskAnalysis analysis = analyses.isEmpty() ? null : analyses.get(0);

        String name = watchlistService.active().stream()
                .filter(c -> c.symbol().equalsIgnoreCase(sym))
                .map(FinSightProperties.WatchedCompany::name)
                .findFirst()
                .orElse(latest != null ? latest.getCompanyName() : sym);

        // Oldest → newest for the trend chart.
        List<MarketSnapshot> chronological = new ArrayList<>(snapshots);
        Collections.reverse(chronological);
        String trendChart = chronological.size() >= 2
                ? chartFactory.priceTrendChart(chronological, properties.market().currencySymbol())
                : null;

        return new CompanyView(
                sym, name,
                properties.market().region(),
                properties.market().currencySymbol(),
                latest != null || analysis != null,
                latest, analysis, trendChart,
                snapshots.stream().limit(15).toList(),
                analyses, alerts);
    }

    public record CompanyView(
            String symbol,
            String name,
            String region,
            String currency,
            boolean hasData,
            MarketSnapshot latest,
            RiskAnalysis analysis,
            String trendChart,
            List<MarketSnapshot> history,
            List<RiskAnalysis> analyses,
            List<Alert> alerts
    ) {}
}
