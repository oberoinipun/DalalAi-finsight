package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Audit record for a single autonomous run of the 4-agent pipeline.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("pipeline_runs")
public class PipelineRun {

    @Id
    private String id;

    private PipelineStatus status;

    /** Human-readable trace of each stage, e.g. "Collected 10 snapshots". */
    @Builder.Default
    private List<String> stageLog = new ArrayList<>();

    private int companiesProcessed;
    private int snapshotsCollected;
    private int analysesProduced;
    private int alertsFired;
    private String reportId;
    private String error;

    /** True when this run was started manually from the dashboard/API. */
    private boolean manual;

    @Indexed
    private Instant startedAt;
    private Instant finishedAt;

    public void log(String message) {
        if (stageLog == null) {
            stageLog = new ArrayList<>();
        }
        stageLog.add(message);
    }
}
