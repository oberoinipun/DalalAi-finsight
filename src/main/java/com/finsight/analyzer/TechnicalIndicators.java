package com.finsight.analyzer;

import org.springframework.stereotype.Component;

/**
 * Computes standard technical indicators from a chronological close-price series:
 * RSI(14), MACD(12,26,9), SMA(20/50) and 20-day momentum. Pure math, no external data.
 */
@Component
public class TechnicalIndicators {

    public record TechnicalSnapshot(
            double lastPrice,
            double rsi14,
            double macd,
            double macdSignal,
            double macdHistogram,
            double sma20,
            double sma50,
            double momentum20Pct,
            String trend  // "Uptrend" | "Downtrend" | "Sideways"
    ) {}

    public TechnicalSnapshot compute(double[] prices) {
        int n = prices.length;
        double last = n > 0 ? prices[n - 1] : 0;
        double sma20 = sma(prices, 20);
        double sma50 = sma(prices, 50);
        double rsi = rsi(prices, 14);
        double[] macd = macd(prices, 12, 26, 9);
        double momentum = momentum(prices, 20);
        String trend = (sma20 > sma50 && last > sma20) ? "Uptrend"
                : (sma20 < sma50 && last < sma20) ? "Downtrend" : "Sideways";
        return new TechnicalSnapshot(r2(last), r2(rsi), r4(macd[0]), r4(macd[1]), r4(macd[0] - macd[1]),
                r2(sma20), r2(sma50), r2(momentum), trend);
    }

    private static double sma(double[] p, int n) {
        if (p.length == 0) return 0;
        int from = Math.max(0, p.length - n);
        double s = 0; int c = 0;
        for (int i = from; i < p.length; i++) { s += p[i]; c++; }
        return c == 0 ? 0 : s / c;
    }

    private static double rsi(double[] p, int period) {
        if (p.length <= period) return 50;
        double gain = 0, loss = 0;
        for (int i = p.length - period; i < p.length; i++) {
            double d = p[i] - p[i - 1];
            if (d >= 0) gain += d; else loss -= d;
        }
        double avgGain = gain / period, avgLoss = loss / period;
        if (avgLoss == 0) return 100;
        double rs = avgGain / avgLoss;
        return 100 - (100 / (1 + rs));
    }

    /** @return [macdLine, signalLine] using EMA(fast), EMA(slow), EMA(signal). */
    private static double[] macd(double[] p, int fast, int slow, int signal) {
        if (p.length < slow + signal) return new double[]{0, 0};
        double[] emaFast = ema(p, fast);
        double[] emaSlow = ema(p, slow);
        double[] macdLine = new double[p.length];
        for (int i = 0; i < p.length; i++) macdLine[i] = emaFast[i] - emaSlow[i];
        double[] signalLine = ema(macdLine, signal);
        int last = p.length - 1;
        return new double[]{macdLine[last], signalLine[last]};
    }

    private static double[] ema(double[] p, int n) {
        double[] e = new double[p.length];
        double k = 2.0 / (n + 1);
        e[0] = p[0];
        for (int i = 1; i < p.length; i++) e[i] = p[i] * k + e[i - 1] * (1 - k);
        return e;
    }

    private static double momentum(double[] p, int n) {
        if (p.length <= n) return 0;
        double prev = p[p.length - 1 - n];
        return prev == 0 ? 0 : (p[p.length - 1] / prev - 1) * 100;
    }

    private static double r2(double v) { return Math.round(v * 100.0) / 100.0; }
    private static double r4(double v) { return Math.round(v * 10000.0) / 10000.0; }
}
