package com.finsight.compliance;

import com.finsight.domain.AuditRecord;
import com.finsight.repository.AuditRecordRepository;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;

/**
 * Writes immutable audit entries for every AI-generated output (regulatory trail).
 * Only inserts and reads — never updates or deletes.
 */
@Service
public class ComplianceAuditService {

    private final AuditRecordRepository repository;
    private final DisclaimerService disclaimerService;

    public ComplianceAuditService(AuditRecordRepository repository, DisclaimerService disclaimerService) {
        this.repository = repository;
        this.disclaimerService = disclaimerService;
    }

    public void record(String type, String symbol, String model, String summary) {
        repository.save(AuditRecord.builder()
                .type(type)
                .symbol(symbol)
                .model(model)
                .summary(summary)
                .disclaimer(disclaimerService.text())
                .createdAt(Instant.now())
                .build());
    }

    public List<AuditRecord> recent() {
        return repository.findTop100ByOrderByCreatedAtDesc();
    }
}
