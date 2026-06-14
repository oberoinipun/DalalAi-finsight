package com.finsight.catalog;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * A searchable catalog of NSE stocks. Replaces the hardcoded watchlist as the universe of
 * stocks a user can add. (A free, official NSE symbol API doesn't exist, so this is a
 * curated static universe with approximate base prices for the simulated feed; swap in a
 * vendor symbol master here to go live.)
 */
@Component
public class StockCatalog {

    public record Entry(String symbol, String name, String sector, double basePrice) {}

    /** A search result (from the curated catalog or Yahoo's long tail). */
    public record SearchHit(String symbol, String name, String sector) {}

    private static final List<Entry> ENTRIES = List.of(
            // IT
            new Entry("TCS", "Tata Consultancy Services Ltd.", "IT", 3900),
            new Entry("INFY", "Infosys Ltd.", "IT", 1600),
            new Entry("WIPRO", "Wipro Ltd.", "IT", 480),
            new Entry("HCLTECH", "HCL Technologies Ltd.", "IT", 1500),
            new Entry("TECHM", "Tech Mahindra Ltd.", "IT", 1300),
            new Entry("LTIM", "LTIMindtree Ltd.", "IT", 5800),
            // Banking
            new Entry("HDFCBANK", "HDFC Bank Ltd.", "Banking", 1680),
            new Entry("ICICIBANK", "ICICI Bank Ltd.", "Banking", 1180),
            new Entry("SBIN", "State Bank of India", "Banking", 820),
            new Entry("AXISBANK", "Axis Bank Ltd.", "Banking", 1150),
            new Entry("KOTAKBANK", "Kotak Mahindra Bank Ltd.", "Banking", 1750),
            new Entry("INDUSINDBK", "IndusInd Bank Ltd.", "Banking", 1400),
            new Entry("BANKBARODA", "Bank of Baroda", "Banking", 240),
            new Entry("PNB", "Punjab National Bank", "Banking", 110),
            // Energy / Power
            new Entry("RELIANCE", "Reliance Industries Ltd.", "Energy", 2950),
            new Entry("ONGC", "Oil & Natural Gas Corp.", "Energy", 270),
            new Entry("IOC", "Indian Oil Corp.", "Energy", 170),
            new Entry("BPCL", "Bharat Petroleum Corp.", "Energy", 600),
            new Entry("GAIL", "GAIL (India) Ltd.", "Energy", 200),
            new Entry("NTPC", "NTPC Ltd.", "Energy", 360),
            new Entry("POWERGRID", "Power Grid Corp.", "Energy", 320),
            new Entry("COALINDIA", "Coal India Ltd.", "Energy", 480),
            new Entry("TATAPOWER", "Tata Power Co. Ltd.", "Energy", 420),
            // FMCG
            new Entry("HINDUNILVR", "Hindustan Unilever Ltd.", "FMCG", 2450),
            new Entry("ITC", "ITC Ltd.", "FMCG", 470),
            new Entry("NESTLEIND", "Nestle India Ltd.", "FMCG", 2500),
            new Entry("BRITANNIA", "Britannia Industries Ltd.", "FMCG", 5200),
            new Entry("DABUR", "Dabur India Ltd.", "FMCG", 520),
            new Entry("TATACONSUM", "Tata Consumer Products Ltd.", "FMCG", 1100),
            // Auto
            new Entry("MARUTI", "Maruti Suzuki India Ltd.", "Auto", 12500),
            new Entry("TATAMOTORS", "Tata Motors Ltd.", "Auto", 980),
            new Entry("M&M", "Mahindra & Mahindra Ltd.", "Auto", 2800),
            new Entry("BAJAJ-AUTO", "Bajaj Auto Ltd.", "Auto", 9500),
            new Entry("EICHERMOT", "Eicher Motors Ltd.", "Auto", 4800),
            new Entry("HEROMOTOCO", "Hero MotoCorp Ltd.", "Auto", 5200),
            // Pharma / Healthcare
            new Entry("SUNPHARMA", "Sun Pharmaceutical Industries", "Pharma", 1700),
            new Entry("DRREDDY", "Dr. Reddy's Laboratories", "Pharma", 1300),
            new Entry("CIPLA", "Cipla Ltd.", "Pharma", 1500),
            new Entry("DIVISLAB", "Divi's Laboratories Ltd.", "Pharma", 4800),
            new Entry("APOLLOHOSP", "Apollo Hospitals Enterprise", "Pharma", 6500),
            // Metals
            new Entry("TATASTEEL", "Tata Steel Ltd.", "Metals", 150),
            new Entry("JSWSTEEL", "JSW Steel Ltd.", "Metals", 920),
            new Entry("HINDALCO", "Hindalco Industries Ltd.", "Metals", 650),
            new Entry("VEDL", "Vedanta Ltd.", "Metals", 450),
            // Telecom
            new Entry("BHARTIARTL", "Bharti Airtel Ltd.", "Telecom", 1450),
            new Entry("IDEA", "Vodafone Idea Ltd.", "Telecom", 14),
            // Infra / Cement
            new Entry("LT", "Larsen & Toubro Ltd.", "Infrastructure", 3650),
            new Entry("ULTRACEMCO", "UltraTech Cement Ltd.", "Cement", 11000),
            new Entry("GRASIM", "Grasim Industries Ltd.", "Cement", 2500),
            new Entry("AMBUJACEM", "Ambuja Cements Ltd.", "Cement", 620),
            // Finance / NBFC / Insurance
            new Entry("BAJFINANCE", "Bajaj Finance Ltd.", "Finance", 7200),
            new Entry("BAJAJFINSV", "Bajaj Finserv Ltd.", "Finance", 1700),
            new Entry("HDFCLIFE", "HDFC Life Insurance Co.", "Finance", 650),
            new Entry("SBILIFE", "SBI Life Insurance Co.", "Finance", 1500),
            new Entry("JIOFIN", "Jio Financial Services Ltd.", "Finance", 350),
            // Consumer / Other
            new Entry("ASIANPAINT", "Asian Paints Ltd.", "Consumer", 2900),
            new Entry("TITAN", "Titan Company Ltd.", "Consumer", 3500),
            new Entry("DMART", "Avenue Supermarts Ltd.", "Retail", 4500),
            new Entry("ADANIENT", "Adani Enterprises Ltd.", "Conglomerate", 3100),
            new Entry("ADANIPORTS", "Adani Ports & SEZ Ltd.", "Infrastructure", 1400)
    );

    private final Map<String, Entry> bySymbol = ENTRIES.stream()
            .collect(Collectors.toMap(Entry::symbol, Function.identity()));

    /** Free-text search over symbol and name (case-insensitive). */
    public List<Entry> search(String query, int limit) {
        if (query == null || query.isBlank()) {
            return ENTRIES.stream().limit(limit).toList();
        }
        String q = query.toLowerCase(Locale.ROOT).trim();
        return ENTRIES.stream()
                .filter(e -> e.symbol().toLowerCase(Locale.ROOT).contains(q)
                        || e.name().toLowerCase(Locale.ROOT).contains(q))
                .sorted((a, b) -> {
                    boolean aStarts = a.symbol().toLowerCase(Locale.ROOT).startsWith(q);
                    boolean bStarts = b.symbol().toLowerCase(Locale.ROOT).startsWith(q);
                    return aStarts == bStarts ? a.symbol().compareTo(b.symbol()) : (aStarts ? -1 : 1);
                })
                .limit(limit)
                .toList();
    }

    public Optional<Entry> lookup(String symbol) {
        return Optional.ofNullable(bySymbol.get(symbol == null ? null : symbol.toUpperCase(Locale.ROOT)));
    }

    /** Base price for the simulated feed; deterministic fallback for anything off-catalog. */
    public double basePrice(String symbol) {
        Entry e = bySymbol.get(symbol == null ? "" : symbol.toUpperCase(Locale.ROOT));
        if (e != null) return e.basePrice();
        return 100 + Math.abs(symbol == null ? 0 : symbol.hashCode() % 5000);
    }

    public List<Entry> all() {
        return ENTRIES;
    }
}
