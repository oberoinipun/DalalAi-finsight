package com.finsight.analyzer;

import java.time.LocalDate;

/** One OHLC candle with helpers used by candlestick pattern detection. */
public record Candle(LocalDate date, double open, double high, double low, double close) {

    public double body() { return Math.abs(close - open); }

    public double range() { return Math.max(1e-9, high - low); }

    public double upperShadow() { return high - Math.max(open, close); }

    public double lowerShadow() { return Math.min(open, close) - low; }

    public boolean bullish() { return close >= open; }
}
