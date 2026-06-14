package com.finsight;

import com.finsight.domain.PipelineRun;
import com.finsight.domain.PipelineStatus;
import com.finsight.orchestrator.PipelineOrchestrator;
import com.finsight.repository.MarketSnapshotRepository;
import com.finsight.repository.ReportRepository;
import com.finsight.repository.RiskAnalysisRepository;
import com.redis.testcontainers.RedisContainer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * End-to-end test of the full 4-agent pipeline against real MongoDB and Redis
 * (spun up by Testcontainers). Runs in simulator + heuristic mode (no API keys).
 */
@SpringBootTest
@Testcontainers
class PipelineIntegrationTest {

    @Container
    @ServiceConnection
    static MongoDBContainer mongo = new MongoDBContainer(DockerImageName.parse("mongo:7"));

    @Container
    static RedisContainer redis = new RedisContainer(DockerImageName.parse("redis:7-alpine"));

    @DynamicPropertySource
    static void testProps(DynamicPropertyRegistry registry) {
        registry.add("spring.data.redis.host", redis::getHost);
        registry.add("spring.data.redis.port", () -> redis.getMappedPort(6379));
        // Deterministic, offline test: no startup run (we trigger it explicitly), heuristic analyzer
        // (no network), and no history backfill so snapshot counts are exact.
        registry.add("finsight.pipeline.run-on-startup", () -> "false");
        registry.add("finsight.analyzer.provider", () -> "heuristic");
        registry.add("finsight.collector.provider", () -> "simulator"); // offline: no real Yahoo calls
        registry.add("finsight.seed.history-days", () -> "0");
    }

    @Autowired
    PipelineOrchestrator orchestrator;
    @Autowired
    MarketSnapshotRepository snapshotRepository;
    @Autowired
    RiskAnalysisRepository analysisRepository;
    @Autowired
    ReportRepository reportRepository;

    @Test
    void runsTheFullPipelineEndToEnd() {
        PipelineRun run = orchestrator.run(true);

        assertThat(run.getStatus()).isEqualTo(PipelineStatus.COMPLETED);
        assertThat(run.getSnapshotsCollected()).isEqualTo(10);
        assertThat(run.getAnalysesProduced()).isEqualTo(10);
        assertThat(run.getReportId()).isNotBlank();

        assertThat(snapshotRepository.count()).isEqualTo(10);
        assertThat(analysisRepository.count()).isEqualTo(10);
        assertThat(reportRepository.findById(run.getReportId())).isPresent();
        assertThat(reportRepository.findById(run.getReportId()).orElseThrow().getHtmlPath()).isNotBlank();
    }
}
