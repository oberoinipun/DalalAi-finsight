package com.finsight.agent;

import com.finsight.config.FinSightProperties;
import com.finsight.domain.Alert;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.Report;
import com.finsight.domain.RiskAnalysis;
import com.finsight.report.ChartFactory;
import com.finsight.report.ReportView;
import com.finsight.repository.ReportRepository;
import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Entities;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Agent 3 — Report Generator.
 *
 * <p>Joins the snapshots, AI analyses and alerts from a pipeline run into an
 * analyst-grade brief: charts (JFreeChart) are embedded as data URIs into a Thymeleaf
 * HTML document, which is then rendered to PDF. Both artifacts are written to disk and
 * a {@link Report} metadata record is persisted.
 */
@Component
public class ReportGeneratorAgent {

    private static final Logger log = LoggerFactory.getLogger(ReportGeneratorAgent.class);
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter HUMAN =
            DateTimeFormatter.ofPattern("EEEE, dd MMM yyyy 'at' HH:mm", Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private final ITemplateEngine templateEngine;
    private final ChartFactory chartFactory;
    private final ReportRepository reportRepository;
    private final Path outputDir;
    private final String currency;

    public ReportGeneratorAgent(ITemplateEngine templateEngine,
                                ChartFactory chartFactory,
                                ReportRepository reportRepository,
                                FinSightProperties properties) {
        this.templateEngine = templateEngine;
        this.chartFactory = chartFactory;
        this.reportRepository = reportRepository;
        this.outputDir = Path.of(properties.reports().outputDir());
        this.currency = properties.market().currencySymbol();
    }

    public Report generate(String runId,
                           List<MarketSnapshot> snapshots,
                           List<RiskAnalysis> analyses,
                           List<Alert> alerts) {
        Instant now = Instant.now();
        ReportView view = buildView(now, snapshots, analyses, alerts);

        Context ctx = new Context();
        ctx.setVariable("report", view);
        String html = templateEngine.process("report", ctx);
        String xhtml = toXhtml(html);

        String baseName = "finsight-report-" + STAMP.format(now);
        Path htmlPath = write(baseName + ".html", xhtml.getBytes(StandardCharsets.UTF_8));
        Path pdfPath = renderPdf(xhtml, baseName + ".pdf");

        RiskAnalysis top = analyses.stream()
                .max(Comparator.comparingInt(RiskAnalysis::getRiskScore))
                .orElse(null);

        Report report = Report.builder()
                .runId(runId)
                .title(view.title())
                .periodLabel(view.periodLabel())
                .companyCount(view.companyCount())
                .alertCount(view.alertCount())
                .averageRiskScore(view.averageRiskScore())
                .topRiskSymbol(top != null ? top.getSymbol() : null)
                .htmlPath(htmlPath.toAbsolutePath().toString())
                .pdfPath(pdfPath != null ? pdfPath.toAbsolutePath().toString() : null)
                .generatedAt(now)
                .build();
        report = reportRepository.save(report);
        log.info("Report Generator: wrote {} (pdf={})", htmlPath, pdfPath);
        return report;
    }

    private ReportView buildView(Instant now,
                                 List<MarketSnapshot> snapshots,
                                 List<RiskAnalysis> analyses,
                                 List<Alert> alerts) {
        Map<String, MarketSnapshot> bySymbol = snapshots.stream()
                .collect(Collectors.toMap(MarketSnapshot::getSymbol, Function.identity(), (a, b) -> a));

        List<ReportView.Row> rows = analyses.stream()
                .sorted(Comparator.comparingInt(RiskAnalysis::getRiskScore).reversed())
                .map(a -> {
                    MarketSnapshot s = bySymbol.get(a.getSymbol());
                    return new ReportView.Row(
                            a.getSymbol(),
                            a.getCompanyName(),
                            s != null ? s.getCurrentPrice() : 0,
                            s != null ? s.getChangePercent() : 0,
                            s != null ? s.getVolumeMultiple() : 0,
                            a.getRiskScore(),
                            a.getRiskLevel().name(),
                            a.getSentiment(),
                            a.getRecommendation(),
                            a.getSignals());
                })
                .toList();

        List<ReportView.AlertRow> alertRows = alerts.stream()
                .map(al -> new ReportView.AlertRow(
                        al.getSymbol(), al.getType().name(),
                        al.getSeverity().name(), al.getMessage()))
                .toList();

        int avg = analyses.isEmpty() ? 0 :
                (int) Math.round(analyses.stream().mapToInt(RiskAnalysis::getRiskScore).average().orElse(0));
        RiskAnalysis top = analyses.stream().max(Comparator.comparingInt(RiskAnalysis::getRiskScore)).orElse(null);
        String analysisMode = analyses.stream()
                .filter(a -> !a.isMock())
                .map(a -> "AI · " + a.getModel())
                .findFirst()
                .orElse("Heuristic engine");

        return new ReportView(
                "DalalAI Daily Risk Brief",
                "Daily Brief — " + LocalDate.now(),
                HUMAN.format(now),
                analysisMode,
                currency,
                snapshots.size(),
                alerts.size(),
                avg,
                top != null ? top.getSymbol() : "—",
                top != null ? top.getRiskScore() : 0,
                rows.isEmpty() ? null : chartFactory.riskScoreChart(analyses),
                snapshots.isEmpty() ? null : chartFactory.priceChangeChart(snapshots),
                rows,
                alertRows);
    }

    private String toXhtml(String html) {
        Document doc = Jsoup.parse(html);
        doc.outputSettings()
                .syntax(Document.OutputSettings.Syntax.xml)
                .escapeMode(Entities.EscapeMode.xhtml)
                .charset(StandardCharsets.UTF_8)
                .prettyPrint(false);
        return doc.html();
    }

    private Path renderPdf(String xhtml, String fileName) {
        try {
            Files.createDirectories(outputDir);
            Path pdfPath = outputDir.resolve(fileName);
            try (OutputStream os = Files.newOutputStream(pdfPath)) {
                PdfRendererBuilder builder = new PdfRendererBuilder();
                builder.useFastMode();
                builder.withHtmlContent(xhtml, null);
                builder.toStream(os);
                builder.run();
            }
            return pdfPath;
        } catch (Exception e) {
            log.error("PDF rendering failed; HTML report still available: {}", e.getMessage());
            return null;
        }
    }

    private Path write(String fileName, byte[] content) {
        try {
            Files.createDirectories(outputDir);
            Path path = outputDir.resolve(fileName);
            Files.write(path, content);
            return path;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to write report file " + fileName, e);
        }
    }
}
