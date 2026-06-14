package com.finsight.web;

import com.finsight.agent.ConvictionEngine;
import com.finsight.compliance.ComplianceAuditService;
import com.finsight.domain.Alert;
import com.finsight.domain.AuditRecord;
import com.finsight.domain.ConvictionPick;
import com.finsight.domain.PipelineRun;
import com.finsight.domain.Report;
import com.finsight.orchestrator.PipelineOrchestrator;
import com.finsight.repository.AlertRepository;
import com.finsight.repository.PipelineRunRepository;
import com.finsight.repository.ReportRepository;
import com.finsight.service.MarketIntelService;
import com.finsight.service.MarketIntelService.MarketIntel;
import com.finsight.service.PortfolioRiskService;
import com.finsight.service.PortfolioRiskService.RiskReport;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** JSON + file API for the FinSight platform. */
@RestController
@RequestMapping("/api")
@Tag(name = "DalalAI", description = "Pipeline control, alerts and analyst reports")
public class ApiController {

    private final PipelineOrchestrator orchestrator;
    private final PipelineRunRepository runRepository;
    private final AlertRepository alertRepository;
    private final ReportRepository reportRepository;
    private final PortfolioRiskService portfolioRiskService;
    private final ComplianceAuditService auditService;
    private final ConvictionEngine convictionEngine;
    private final MarketIntelService marketIntelService;

    public ApiController(PipelineOrchestrator orchestrator,
                         PipelineRunRepository runRepository,
                         AlertRepository alertRepository,
                         ReportRepository reportRepository,
                         PortfolioRiskService portfolioRiskService,
                         ComplianceAuditService auditService,
                         ConvictionEngine convictionEngine,
                         MarketIntelService marketIntelService) {
        this.orchestrator = orchestrator;
        this.runRepository = runRepository;
        this.alertRepository = alertRepository;
        this.reportRepository = reportRepository;
        this.portfolioRiskService = portfolioRiskService;
        this.auditService = auditService;
        this.convictionEngine = convictionEngine;
        this.marketIntelService = marketIntelService;
    }

    @PostMapping("/pipeline/run")
    @Operation(summary = "Trigger the full 4-agent pipeline once, synchronously")
    public PipelineRun runPipeline() {
        try {
            return orchestrator.run(true);
        } catch (IllegalStateException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @GetMapping("/pipeline/status")
    @Operation(summary = "Whether a run is in progress, plus the most recent run")
    public Map<String, Object> status() {
        return Map.of(
                "running", orchestrator.isRunning(),
                "lastRun", runRepository.findFirstByOrderByStartedAtDesc().orElse(null));
    }

    @GetMapping("/runs")
    @Operation(summary = "Recent pipeline runs")
    public List<PipelineRun> runs() {
        return runRepository.findTop20ByOrderByStartedAtDesc();
    }

    @GetMapping("/alerts")
    @Operation(summary = "Recent alerts")
    public List<Alert> alerts() {
        return alertRepository.findTop50ByOrderByCreatedAtDesc();
    }

    @GetMapping("/reports")
    @Operation(summary = "Recent reports")
    public List<Report> reports() {
        return reportRepository.findTop20ByOrderByGeneratedAtDesc();
    }

    @GetMapping("/portfolio/risk")
    @Operation(summary = "Risk analytics for the model portfolio")
    public ResponseEntity<RiskReport> portfolioRisk() {
        return portfolioRiskService.latest().map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    @GetMapping("/audit")
    @Operation(summary = "Immutable compliance audit trail of AI outputs")
    public List<AuditRecord> audit() {
        return auditService.recent();
    }

    @GetMapping("/picks")
    @Operation(summary = "Current AI conviction picks, ranked")
    public List<ConvictionPick> picks() {
        return convictionEngine.ranked();
    }

    @GetMapping("/market")
    @Operation(summary = "FII/DII smart-money signals, F&O context and global cues (simulated)")
    public MarketIntel market() {
        return marketIntelService.intel();
    }

    @PostMapping("/picks/generate")
    @Operation(summary = "Regenerate AI conviction picks for the whole watchlist")
    public List<ConvictionPick> generatePicks() {
        return convictionEngine.generateAll();
    }

    @GetMapping("/reports/{id}/pdf")
    @Operation(summary = "Download a report PDF")
    public ResponseEntity<Resource> reportPdf(@PathVariable String id) {
        Report report = report(id);
        if (report.getPdfPath() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No PDF for this report");
        }
        Resource resource = new FileSystemResource(Path.of(report.getPdfPath()));
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + Path.of(report.getPdfPath()).getFileName() + "\"")
                .body(resource);
    }

    @GetMapping("/reports/{id}/html")
    @Operation(summary = "View a report as HTML")
    public ResponseEntity<Resource> reportHtml(@PathVariable String id) {
        Report report = report(id);
        if (report.getHtmlPath() == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No HTML for this report");
        }
        Resource resource = new FileSystemResource(Path.of(report.getHtmlPath()));
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(resource);
    }

    private Report report(String id) {
        return reportRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Report not found"));
    }
}
