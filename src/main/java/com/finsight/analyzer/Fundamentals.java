package com.finsight.analyzer;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Random;

/**
 * Illustrative fundamentals. Free fundamental data (P/E, ROE, debt, growth) isn't available
 * without a paid vendor, so these are generated deterministically per symbol around realistic
 * sector baselines — stable across calls. Swap this for a vendor feed to go live.
 */
@Component
public class Fundamentals {

    public record FundamentalSnapshot(
            double peRatio,
            double sectorPe,
            double revenueGrowthPct,
            double debtToEquity,
            double roePct,
            double pbRatio,
            double dividendYieldPct,
            double faceValue,
            double sharesOutstandingCr
    ) {}

    private static final double[] FACE_VALUES = {1, 2, 5, 10};

    // Sector baselines: {sectorPE, baseROE, baseDebtEquity, baseGrowth}
    private static final Map<String, double[]> BASE = Map.ofEntries(
            Map.entry("IT", new double[]{27, 28, 0.1, 12}),
            Map.entry("Banking", new double[]{18, 16, 1.2, 16}),
            Map.entry("Finance", new double[]{24, 18, 2.5, 20}),
            Map.entry("Energy", new double[]{14, 12, 0.6, 8}),
            Map.entry("FMCG", new double[]{45, 40, 0.2, 10}),
            Map.entry("Auto", new double[]{24, 18, 0.5, 14}),
            Map.entry("Pharma", new double[]{30, 18, 0.3, 12}),
            Map.entry("Metals", new double[]{11, 14, 0.7, 6}),
            Map.entry("Telecom", new double[]{60, 8, 1.5, 9}),
            Map.entry("Cement", new double[]{28, 14, 0.4, 11}),
            Map.entry("Infrastructure", new double[]{26, 15, 0.9, 13}),
            Map.entry("Consumer", new double[]{55, 30, 0.3, 12}),
            Map.entry("Retail", new double[]{90, 16, 0.4, 18}),
            Map.entry("Conglomerate", new double[]{40, 14, 1.0, 15})
    );

    public FundamentalSnapshot forStock(String symbol, String sector) {
        double[] b = BASE.getOrDefault(sector, new double[]{25, 15, 0.8, 12});
        Random r = new Random(symbol.hashCode());   // deterministic per symbol
        double sectorPe = b[0];
        double pe = r2(sectorPe * (0.75 + r.nextDouble() * 0.6));        // 0.75x–1.35x of sector
        double roe = r2(b[1] * (0.7 + r.nextDouble() * 0.6));
        double de = r2(b[2] * (0.6 + r.nextDouble() * 0.9));
        double growth = r2(b[3] * (0.4 + r.nextDouble() * 1.2));
        // Extra illustrative fundamentals (new draws keep the above stable).
        double pb = r2(1.0 + r.nextDouble() * 8.0);
        double div = r2(r.nextDouble() * 3.0);
        double face = FACE_VALUES[r.nextInt(FACE_VALUES.length)];
        double sharesCr = r2(20 + r.nextDouble() * 1500);  // shares outstanding, in crore
        return new FundamentalSnapshot(pe, r2(sectorPe), growth, de, roe, pb, div, face, sharesCr);
    }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }
}
