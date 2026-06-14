package com.finsight.repository;

import com.finsight.domain.Alert;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface AlertRepository extends MongoRepository<Alert, String> {

    List<Alert> findByRunIdOrderByCreatedAtDesc(String runId);

    List<Alert> findTop50ByOrderByCreatedAtDesc();

    List<Alert> findTop20BySymbolOrderByCreatedAtDesc(String symbol);
}
