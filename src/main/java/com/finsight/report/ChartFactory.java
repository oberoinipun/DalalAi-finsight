package com.finsight.report;

import com.finsight.analyzer.Candle;
import com.finsight.domain.FiiDiiFlow;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.RiskAnalysis;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.axis.CategoryAxis;
import org.jfree.chart.axis.CategoryLabelPositions;
import org.jfree.chart.axis.DateAxis;
import org.jfree.chart.axis.NumberAxis;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.plot.XYPlot;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.renderer.category.LineAndShapeRenderer;
import org.jfree.chart.renderer.category.StandardBarPainter;
import org.jfree.chart.renderer.xy.CandlestickRenderer;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.xy.DefaultHighLowDataset;
import org.springframework.stereotype.Component;

import javax.imageio.ImageIO;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Base64;
import java.util.Date;
import java.util.List;

/**
 * Renders JFreeChart charts to base64 PNG data URIs so they embed directly in both the
 * HTML dashboard and the PDF report (no temp files, no external image references).
 */
@Component
public class ChartFactory {

    private static final Color BAR_COLOR = new Color(37, 99, 235);   // brand blue

    /** Horizontal bar chart of risk score per company. */
    public String riskScoreChart(List<RiskAnalysis> analyses) {
        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        analyses.stream()
                .sorted((a, b) -> Integer.compare(b.getRiskScore(), a.getRiskScore()))
                .forEach(a -> dataset.addValue(a.getRiskScore(), "Risk", a.getSymbol()));

        JFreeChart chart = org.jfree.chart.ChartFactory.createBarChart(
                "Risk Score by Company", "", "Risk (0-100)", dataset,
                PlotOrientation.HORIZONTAL, false, false, false);
        styleBarChart(chart, BAR_COLOR);
        return toDataUri(chart, 760, 380);
    }

    /** Bar chart of daily change % per company. */
    public String priceChangeChart(List<com.finsight.domain.MarketSnapshot> snapshots) {
        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        snapshots.forEach(s -> dataset.addValue(s.getChangePercent(), "Change", s.getSymbol()));

        JFreeChart chart = org.jfree.chart.ChartFactory.createBarChart(
                "Daily Price Change (%)", "", "Change %", dataset,
                PlotOrientation.VERTICAL, false, false, false);
        styleBarChart(chart, new Color(16, 185, 129));
        CategoryPlot plot = chart.getCategoryPlot();
        plot.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
        return toDataUri(chart, 760, 340);
    }

    private static final DateTimeFormatter TREND_LABEL =
            DateTimeFormatter.ofPattern("dd MMM HH:mm").withZone(ZoneId.systemDefault());

    /** Line chart of a company's closing price over time (oldest → newest). */
    public String priceTrendChart(List<MarketSnapshot> chronological, String currency) {
        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        for (MarketSnapshot s : chronological) {
            dataset.addValue(s.getCurrentPrice(), "Price", TREND_LABEL.format(s.getCollectedAt()));
        }
        JFreeChart chart = org.jfree.chart.ChartFactory.createLineChart(
                "Price Trend (" + currency + ")", "", currency, dataset,
                PlotOrientation.VERTICAL, false, false, false);
        chart.setBackgroundPaint(Color.WHITE);
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(new Color(248, 250, 252));
        plot.setRangeGridlinePaint(new Color(226, 232, 240));
        plot.setOutlineVisible(false);
        plot.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
        LineAndShapeRenderer renderer = new LineAndShapeRenderer(true, true);
        renderer.setSeriesPaint(0, BAR_COLOR);
        renderer.setSeriesStroke(0, new BasicStroke(2.2f));
        plot.setRenderer(renderer);
        return toDataUri(chart, 860, 320);
    }

    /** Candlestick (OHLC) chart for a symbol's recent sessions. */
    public String candlestickChart(List<Candle> candles, String currency) {
        int n = candles.size();
        Date[] dates = new Date[n];
        double[] high = new double[n], low = new double[n], open = new double[n], close = new double[n], vol = new double[n];
        for (int i = 0; i < n; i++) {
            Candle c = candles.get(i);
            dates[i] = Date.from(c.date().atStartOfDay(ZoneId.systemDefault()).toInstant());
            open[i] = c.open(); high[i] = c.high(); low[i] = c.low(); close[i] = c.close(); vol[i] = 0;
        }
        DefaultHighLowDataset dataset = new DefaultHighLowDataset("Price", dates, high, low, open, close, vol);

        DateAxis xAxis = new DateAxis("");
        NumberAxis yAxis = new NumberAxis(currency);
        yAxis.setAutoRangeIncludesZero(false);
        CandlestickRenderer renderer = new CandlestickRenderer();
        renderer.setAutoWidthMethod(CandlestickRenderer.WIDTHMETHOD_SMALLEST);
        renderer.setUpPaint(new Color(16, 185, 129));
        renderer.setDownPaint(new Color(239, 68, 68));
        renderer.setDrawVolume(false);

        XYPlot plot = new XYPlot(dataset, xAxis, yAxis, renderer);
        plot.setBackgroundPaint(new Color(248, 250, 252));
        plot.setRangeGridlinePaint(new Color(226, 232, 240));
        plot.setDomainGridlinePaint(new Color(226, 232, 240));
        plot.setOutlineVisible(false);

        JFreeChart chart = new JFreeChart(null, JFreeChart.DEFAULT_TITLE_FONT, plot, false);
        chart.setBackgroundPaint(Color.WHITE);
        return toDataUri(chart, 860, 380);
    }

    private static final DateTimeFormatter DAY_LABEL = DateTimeFormatter.ofPattern("dd MMM");

    /** Grouped bars of daily FII vs DII net flow (₹ crore) over time. */
    public String fiiDiiChart(List<FiiDiiFlow> chronological) {
        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        for (FiiDiiFlow f : chronological) {
            String label = f.getDate().format(DAY_LABEL);
            dataset.addValue(f.getFiiNetCr(), "FII", label);
            dataset.addValue(f.getDiiNetCr(), "DII", label);
        }
        JFreeChart chart = org.jfree.chart.ChartFactory.createBarChart(
                "FII vs DII Net Flow (₹ crore)", "", "₹ cr", dataset,
                PlotOrientation.VERTICAL, true, false, false);
        chart.setBackgroundPaint(Color.WHITE);
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(new Color(248, 250, 252));
        plot.setRangeGridlinePaint(new Color(226, 232, 240));
        plot.setOutlineVisible(false);
        BarRenderer renderer = (BarRenderer) plot.getRenderer();
        renderer.setBarPainter(new StandardBarPainter());
        renderer.setShadowVisible(false);
        renderer.setSeriesPaint(0, new Color(37, 99, 235));   // FII blue
        renderer.setSeriesPaint(1, new Color(245, 158, 11));  // DII amber
        renderer.setItemMargin(0.02);
        plot.getDomainAxis().setCategoryLabelPositions(CategoryLabelPositions.UP_45);
        return toDataUri(chart, 860, 340);
    }

    private void styleBarChart(JFreeChart chart, Color color) {
        chart.setBackgroundPaint(Color.WHITE);
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(new Color(248, 250, 252));
        plot.setRangeGridlinePaint(new Color(226, 232, 240));
        plot.setOutlineVisible(false);
        BarRenderer renderer = (BarRenderer) plot.getRenderer();
        renderer.setBarPainter(new StandardBarPainter());
        renderer.setShadowVisible(false);
        renderer.setSeriesPaint(0, color);
        renderer.setMaximumBarWidth(0.08);
        CategoryAxis domainAxis = plot.getDomainAxis();
        domainAxis.setLowerMargin(0.02);
        domainAxis.setUpperMargin(0.02);
    }

    private String toDataUri(JFreeChart chart, int width, int height) {
        try {
            BufferedImage image = chart.createBufferedImage(width, height);
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(image, "png", baos);
            return "data:image/png;base64," + Base64.getEncoder().encodeToString(baos.toByteArray());
        } catch (Exception e) {
            throw new IllegalStateException("Failed to render chart", e);
        }
    }
}
