package com.finsight.repository;

import com.finsight.domain.RiskAnalysis;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface RiskAnalysisRepository extends MongoRepository<RiskAnalysis, String> {

    Optional<RiskAnalysis> findFirstBySymbolOrderByAnalyzedAtDesc(String symbol);

    List<RiskAnalysis> findTop10BySymbolOrderByAnalyzedAtDesc(String symbol);
}
