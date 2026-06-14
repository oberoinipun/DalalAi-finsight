package com.finsight.collector;

/**
 * A live market quote. Deliberately uses only JSON-friendly primitives so it can be
 * cached in Redis without polymorphic type metadata.
 *
 * @param epochSeconds source timestamp of the quote
 */
public record Quote(
        String symbol,
        double currentPrice,
        double previousClose,
        double changePercent,
        double dayHigh,
        double dayLow,
        long volume,
        long avgVolume,
        long epochSeconds
) {
    public double volumeMultiple() {
        return avgVolume <= 0 ? 1.0 : (double) volume / avgVolume;
    }
}
