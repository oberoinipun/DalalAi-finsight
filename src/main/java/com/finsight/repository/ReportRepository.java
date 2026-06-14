package com.finsight.repository;

import com.finsight.domain.Report;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface ReportRepository extends MongoRepository<Report, String> {

    List<Report> findTop20ByOrderByGeneratedAtDesc();

    Optional<Report> findFirstByOrderByGeneratedAtDesc();
}
