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
 * Metadata for one generated analyst report (the PDF/HTML lives on disk).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("reports")
public class Report {

    @Id
    private String id;

    private String runId;
    private String title;
    private String periodLabel;

    private int companyCount;
    private int alertCount;
    private double averageRiskScore;
    private String topRiskSymbol;

    /** Filesystem paths to the rendered artifacts. */
    private String htmlPath;
    private String pdfPath;

    @Indexed
    private Instant generatedAt;
}
