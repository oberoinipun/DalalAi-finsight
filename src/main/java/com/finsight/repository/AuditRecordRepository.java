package com.finsight.repository;

import com.finsight.domain.AuditRecord;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

/**
 * Append-only by convention — the application only ever inserts and reads. No update or
 * delete operations are exposed.
 */
public interface AuditRecordRepository extends MongoRepository<AuditRecord, String> {

    List<AuditRecord> findTop100ByOrderByCreatedAtDesc();
}
