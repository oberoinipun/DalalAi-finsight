package com.finsight.repository;

import com.finsight.domain.Portfolio;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.Optional;

public interface PortfolioRepository extends MongoRepository<Portfolio, String> {

    Optional<Portfolio> findFirstByOrderByCreatedAtAsc();
}
