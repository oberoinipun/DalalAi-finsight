package com.finsight;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * FinSight — Autonomous Financial Intelligence Platform.
 *
 * <p>A multi-agent system that, on a schedule and without human intervention:
 * <ol>
 *   <li>collects market data, news and filings (Data Collector agent),</li>
 *   <li>detects anomalies and risk signals with Claude AI (Risk Analyzer agent),</li>
 *   <li>produces analyst-grade PDF/HTML reports (Report Generator agent), and</li>
 *   <li>fires Slack/email alerts on threshold breaches (Alert agent).</li>
 * </ol>
 * MongoDB stores the full audit trail; Redis caches live quotes and enforces
 * API rate limits.
 */
@SpringBootApplication
@EnableScheduling
@ConfigurationPropertiesScan
public class FinsightApplication {

    public static void main(String[] args) {
        SpringApplication.run(FinsightApplication.class, args);
    }
}
