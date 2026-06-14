package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * An append-only compliance audit entry. Every AI-generated output is recorded here with
 * the model, the content shown, and the disclaimer that accompanied it — an immutable
 * regulatory trail. Records are never updated or deleted in code.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("compliance_audit")
public class AuditRecord {

    @Id
    private String id;

    /** e.g. AI_RISK_ANALYSIS, AI_PORTFOLIO_VIEW. */
    private String type;
    private String symbol;
    private String model;
    private String summary;
    private String disclaimer;

    @Indexed
    private Instant createdAt;
}
