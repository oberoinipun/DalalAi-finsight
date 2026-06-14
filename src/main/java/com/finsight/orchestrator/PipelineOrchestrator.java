package com.finsight.orchestrator;

import com.finsight.agent.AlertAgent;
import com.finsight.agent.DataCollectorAgent;
import com.finsight.agent.ReportGeneratorAgent;
import com.finsight.agent.RiskAnalyzerAgent;
import com.finsight.config.FinSightProperties;
import com.finsight.domain.Alert;
import com.finsight.domain.MarketSnapshot;
import com.finsight.domain.PipelineRun;
import com.finsight.domain.PipelineStatus;
import com.finsight.domain.Report;
import com.finsight.domain.RiskAnalysis;
import com.finsight.kafka.FinsightEventPublisher;
import com.finsight.kafka.FinsightTopics;
import com.finsight.progress.ProgressPublisher;
import com.finsight.repository.PipelineRunRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The conductor of the 4-agent pipeline. Runs autonomously on a cron schedule and can
 * also be triggered manually from the dashboard/API. Every run is persisted as a
 * {@link PipelineRun} with a stage-by-stage trace for the audit trail.
 */
@Service
public class PipelineOrchestrator {

    private static final Logger log = LoggerFactory.getLogger(PipelineOrchestrator.class);

    private final DataCollectorAgent dataCollector;
    private final RiskAnalyzerAgent riskAnalyzer;
    private final AlertAgent alertAgent;
    private final ReportGeneratorAgent reportGenerator;
    private final PipelineRunRepository runRepository;
    private final ProgressPublisher progress;
    private final FinsightEventPublisher events;
    private final boolean runOnStartup;

    /** Guards against overlapping runs (scheduled + manual at the same time). */
    private final AtomicBoolean running = new AtomicBoolean(false);

    public PipelineOrchestrator(DataCollectorAgent dataCollector,
                                RiskAnalyzerAgent riskAnalyzer,
                                AlertAgent alertAgent,
                                ReportGeneratorAgent reportGenerator,
                                PipelineRunRepository runRepository,
                                ProgressPublisher progress,
                                FinsightEventPublisher events,
                                FinSightProperties properties) {
        this.dataCollector = dataCollector;
        this.riskAnalyzer = riskAnalyzer;
        this.alertAgent = alertAgent;
        this.reportGenerator = reportGenerator;
        this.runRepository = runRepository;
        this.progress = progress;
        this.events = events;
        this.runOnStartup = properties.pipeline().runOnStartup();
    }

    /** Autonomous run on the configured cron schedule. */
    @Scheduled(cron = "${finsight.pipeline.schedule-cron}")
    public void scheduledRun() {
        log.info("Scheduled pipeline trigger fired");
        run(false);
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        if (runOnStartup) {
            log.info("finsight.pipeline.run-on-startup=true — running pipeline once now");
            run(true);
        }
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Execute the full pipeline once.
     *
     * @param manual true if triggered by a human (dashboard/API) rather than the scheduler
     * @return the persisted run record
     */
    public PipelineRun run(boolean manual) {
        if (!running.compareAndSet(false, true)) {
            log.warn("Pipeline already running — skipping this trigger");
            throw new IllegalStateException("A pipeline run is already in progress");
        }

        PipelineRun pipelineRun = runRepository.save(PipelineRun.builder()
                .status(PipelineStatus.RUNNING)
                .manual(manual)
                .startedAt(Instant.now())
                .build());
        String runId = pipelineRun.getId();
        log.info("=== Pipeline run {} started ({}) ===", runId, manual ? "manual" : "scheduled");

        try {
            // Stage 1 — Data Collector
            progress.stage("Data Collector", "Gathering market data & news…", 5);
            List<MarketSnapshot> snapshots = dataCollector.collectAll();
            pipelineRun.setSnapshotsCollected(snapshots.size());
            pipelineRun.setCompaniesProcessed(snapshots.size());
            pipelineRun.log("Collected " + snapshots.size() + " market snapshots");

            // Stage 2 — Risk Analyzer
            progress.stage("Risk Analyzer", "Assessing risk with AI…", 35);
            List<RiskAnalysis> analyses = riskAnalyzer.analyzeAll(snapshots);
            pipelineRun.setAnalysesProduced(analyses.size());
            pipelineRun.log("Produced " + analyses.size() + " risk analyses");

            // Stage 3 — Alerts
            progress.stage("Alert Agent", "Evaluating thresholds…", 78);
            List<Alert> alerts = alertAgent.evaluate(runId, snapshots, analyses);
            pipelineRun.setAlertsFired(alerts.size());
            pipelineRun.log("Raised " + alerts.size() + " alerts");

            // Stage 4 — Report
            progress.stage("Report Generator", "Building analyst report…", 90);
            Report report = reportGenerator.generate(runId, snapshots, analyses, alerts);
            pipelineRun.setReportId(report.getId());
            pipelineRun.log("Generated report " + report.getId());

            pipelineRun.setStatus(PipelineStatus.COMPLETED);
            progress.done("Run complete · " + snapshots.size() + " analyzed · " + alerts.size() + " alerts");
            events.publish(FinsightTopics.PIPELINE_EVENTS, java.util.Map.of(
                    "runId", runId, "status", "COMPLETED",
                    "companies", snapshots.size(), "analyses", analyses.size(), "alerts", alerts.size()));
            log.info("=== Pipeline run {} completed ===", runId);
        } catch (Exception e) {
            pipelineRun.setStatus(PipelineStatus.FAILED);
            pipelineRun.setError(e.getMessage());
            pipelineRun.log("FAILED: " + e.getMessage());
            progress.error(e.getMessage());
            log.error("Pipeline run {} failed", runId, e);
        } finally {
            pipelineRun.setFinishedAt(Instant.now());
            runRepository.save(pipelineRun);
            running.set(false);
        }
        return pipelineRun;
    }
}
