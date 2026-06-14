package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/**
 * A threshold breach raised by the Alert agent and persisted for the audit log.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("alerts")
public class Alert {

    @Id
    private String id;

    @Indexed
    private String symbol;
    private String companyName;

    private AlertType type;
    private RiskLevel severity;

    private String message;
    /** The configured threshold that was crossed. */
    private double threshold;
    /** The observed value that crossed it. */
    private double actualValue;

    private String runId;

    /** Which channels actually delivered (e.g. ["slack", "email"]). */
    private List<String> channelsDelivered;
    private boolean delivered;

    @Indexed
    private Instant createdAt;
}
