package com.finsight.service;

import com.finsight.catalog.StockCatalog;
import com.finsight.domain.FiiDiiFlow;
import com.finsight.report.ChartFactory;
import com.finsight.repository.FiiDiiFlowRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Phase 3 — FII/DII &amp; market-context intelligence.
 *
 * <p><b>Simulated</b> behind a single service (no free FII/DII, F&amp;O OI/PCR, India VIX or global-cue
 * feeds exist). The smart-money signals are <i>computed</i> from stored daily history, so the logic
 * is real even though the inputs are generated; replace the generator with a vendor adapter to go live.
 */
@Service
public class MarketIntelService {

    private static final Logger log = LoggerFactory.getLogger(MarketIntelService.class);
    private static final int SEED_DAYS = 60;
    private static final int STREAK_THRESHOLD = 5;
    public static final String SOURCE = "Simulated feed · pluggable adapter";

    private final FiiDiiFlowRepository repository;
    private final StockCatalog catalog;
    private final ChartFactory chartFactory;

    public MarketIntelService(FiiDiiFlowRepository repository, StockCatalog catalog, ChartFactory chartFactory) {
        this.repository = repository;
        this.catalog = catalog;
        this.chartFactory = chartFactory;
    }

    private List<String> sectors() {
        return catalog.all().stream().map(StockCatalog.Entry::sector).distinct().sorted().toList();
    }

    // ── seeding ───────────────────────────────────────────────────────────
    public void ensureSeeded() {
        if (repository.count() > 0) {
            return;
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        List<String> sectors = sectors();

        int fiiSign = rnd.nextBoolean() ? 1 : -1;
        Map<String, Integer> sectorSign = new LinkedHashMap<>();
        for (String s : sectors) sectorSign.put(s, rnd.nextBoolean() ? 1 : -1);

        double nifty = 23800 + rnd.nextDouble(-400, 400);
        List<FiiDiiFlow> flows = new ArrayList<>();
        for (int i = SEED_DAYS; i >= 1; i--) {
            if (rnd.nextDouble() < 0.20) fiiSign = -fiiSign;                  // regime persistence
            double fii = round0(fiiSign * rnd.nextDouble(300, 7000));
            int diiSign = rnd.nextDouble() < 0.70 ? -fiiSign : (rnd.nextBoolean() ? 1 : -1);
            double dii = round0(diiSign * rnd.nextDouble(200, 6000));
            nifty = round2(nifty * (1 + (fiiSign * 0.0015) + rnd.nextDouble(-0.008, 0.008)));

            Map<String, Double> sectorNet = new LinkedHashMap<>();
            for (String s : sectors) {
                if (rnd.nextDouble() < 0.25) sectorSign.merge(s, -2 * sectorSign.get(s), Integer::sum); // flip
                int sign = Integer.signum(sectorSign.get(s)) == 0 ? 1 : Integer.signum(sectorSign.get(s));
                sectorNet.put(s, round0(sign * rnd.nextDouble(40, 1400)));
            }
            flows.add(FiiDiiFlow.builder()
                    .date(LocalDate.now().minusDays(i))
                    .fiiNetCr(fii).diiNetCr(dii).niftyClose(nifty)
                    .sectorFiiNetCr(sectorNet)
                    .build());
        }
        repository.saveAll(flows);
        log.info("MarketIntelService: seeded {} days of FII/DII flows", flows.size());
    }

    // ── aggregate for the page ──────────────────────────────────────────────
    public MarketIntel intel() {
        List<FiiDiiFlow> asc = repository.findAllByOrderByDateAsc();
        if (asc.isEmpty()) {
            ensureSeeded();
            asc = repository.findAllByOrderByDateAsc();
        }
        FiiDiiFlow latest = asc.get(asc.size() - 1);

        SmartMoneySignal signal = smartMoneySignal(asc);
        List<SectorSignal> sectorSignals = sectorSignals(asc);
        MarketContext context = marketContext(latest.getNiftyClose());

        List<FiiDiiFlow> recent = asc.subList(Math.max(0, asc.size() - 30), asc.size());
        String chart = chartFactory.fiiDiiChart(recent);

        return new MarketIntel(SOURCE, LocalDate.now().toString(),
                round0(latest.getFiiNetCr()), round0(latest.getDiiNetCr()),
                signal, sectorSignals, context, chart);
    }

    private SmartMoneySignal smartMoneySignal(List<FiiDiiFlow> asc) {
        double last = asc.get(asc.size() - 1).getFiiNetCr();
        int sign = last >= 0 ? 1 : -1;
        int streak = 0;
        for (int i = asc.size() - 1; i >= 0; i--) {
            if (Integer.signum((int) Math.signum(asc.get(i).getFiiNetCr())) == sign) streak++;
            else break;
        }
        String direction = sign > 0 ? "INFLOW" : "OUTFLOW";
        boolean strong = streak >= STREAK_THRESHOLD;
        String msg = strong
                ? "Smart money %s: FIIs net %s for %d consecutive sessions".formatted(
                        direction, sign > 0 ? "buyers" : "sellers", streak)
                : "FIIs net %s %d session(s) — no sustained signal yet".formatted(sign > 0 ? "buyers" : "sellers", streak);
        return new SmartMoneySignal(direction, streak, strong, msg);
    }

    private List<SectorSignal> sectorSignals(List<FiiDiiFlow> asc) {
        List<SectorSignal> out = new ArrayList<>();
        for (String sector : sectors()) {
            Double lastVal = asc.get(asc.size() - 1).getSectorFiiNetCr().get(sector);
            if (lastVal == null) continue;
            int sign = lastVal >= 0 ? 1 : -1;
            int streak = 0;
            for (int i = asc.size() - 1; i >= 0; i--) {
                Double v = asc.get(i).getSectorFiiNetCr().get(sector);
                if (v == null) break;
                if ((v >= 0 ? 1 : -1) == sign) streak++; else break;
            }
            if (streak >= STREAK_THRESHOLD) {
                out.add(new SectorSignal(sector, sign > 0 ? "BUYING" : "SELLING", streak, round0(lastVal)));
            }
        }
        out.sort(Comparator.comparingInt(SectorSignal::streakDays).reversed());
        return out;
    }

    /** FII flow for a specific sector (any streak length) — used by the per-stock decision engine. */
    public SectorSignal sectorFlow(String sector) {
        if (sector == null) return null;
        List<FiiDiiFlow> asc = repository.findAllByOrderByDateAsc();
        if (asc.isEmpty()) {
            ensureSeeded();
            asc = repository.findAllByOrderByDateAsc();
        }
        if (asc.isEmpty()) return null;
        Double lastVal = asc.get(asc.size() - 1).getSectorFiiNetCr().get(sector);
        if (lastVal == null) return null;
        int sign = lastVal >= 0 ? 1 : -1;
        int streak = 0;
        for (int i = asc.size() - 1; i >= 0; i--) {
            Double v = asc.get(i).getSectorFiiNetCr().get(sector);
            if (v == null) break;
            if ((v >= 0 ? 1 : -1) == sign) streak++; else break;
        }
        return new SectorSignal(sector, sign > 0 ? "BUYING" : "SELLING", streak, round0(lastVal));
    }

    /** Deterministic per-day context (stable within a day). */
    private MarketContext marketContext(double niftyClose) {
        Random r = new Random(LocalDate.now().toEpochDay());
        double vix = round2(11 + r.nextDouble() * 11 + (r.nextDouble() < 0.15 ? r.nextDouble() * 9 : 0));
        String vixLabel = vix < 13 ? "Low / complacent" : vix < 18 ? "Normal" : vix < 25 ? "Elevated fear" : "High fear";
        double pcr = round2(0.7 + r.nextDouble() * 0.7);
        String pcrLabel = pcr > 1.2 ? "Bullish (put-heavy)" : pcr < 0.85 ? "Bearish (call-heavy)" : "Neutral";
        int oiLakh = 80 + r.nextInt(70);
        double maxPain = Math.round(niftyClose / 100.0) * 100;

        List<GlobalCue> cues = new ArrayList<>();
        cues.add(cue("GIFT Nifty", niftyClose + r.nextDouble() * 120 - 50, r, 0.6));
        cues.add(cue("Dow Futures", 43000 + r.nextInt(2000), r, 0.5));
        cues.add(cue("Nasdaq Futures", 20000 + r.nextInt(1500), r, 0.7));
        cues.add(cue("Brent Crude ($)", 72 + r.nextDouble() * 16, r, 1.2));
        cues.add(cue("Dollar Index", 102 + r.nextDouble() * 6, r, 0.4));
        cues.add(cue("US 10Y (%)", 4.0 + r.nextDouble() * 0.8, r, 1.0));

        double gift = cues.get(0).changePct();
        String preMarket = gift > 0.3 ? "Positive — gap-up likely" : gift < -0.3 ? "Negative — gap-down likely" : "Flat / range-bound";

        return new MarketContext(vix, vixLabel, pcr, pcrLabel, oiLakh, maxPain, preMarket, cues);
    }

    private GlobalCue cue(String name, double value, Random r, double vol) {
        double chg = round2((r.nextDouble() - 0.5) * 2 * vol);
        return new GlobalCue(name, round2(value), chg, chg >= 0 ? "UP" : "DOWN");
    }

    private static double round0(double v) { return Math.round(v); }
    private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }

    // ── view models ─────────────────────────────────────────────────────────
    public record MarketIntel(String source, String asOf, double fiiLatestCr, double diiLatestCr,
                              SmartMoneySignal signal, List<SectorSignal> sectorSignals,
                              MarketContext context, String flowChart) {}

    public record SmartMoneySignal(String direction, int streakDays, boolean strong, String message) {
        public String cssClass() { return !strong ? "neutral" : "INFLOW".equals(direction) ? "inflow" : "outflow"; }
    }

    public record SectorSignal(String sector, String direction, int streakDays, double latestNetCr) {
        public String cssClass() { return "BUYING".equals(direction) ? "inflow" : "outflow"; }
    }

    public record MarketContext(double indiaVix, String vixLabel, double pcr, String pcrLabel,
                                int totalOiLakh, double maxPain, String preMarket, List<GlobalCue> cues) {}

    public record GlobalCue(String name, double value, double changePct, String direction) {
        public String cssClass() { return "UP".equals(direction) ? "pos" : "neg"; }
    }
}
