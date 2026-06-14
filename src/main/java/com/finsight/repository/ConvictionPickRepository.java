package com.finsight.repository;

import com.finsight.domain.ConvictionPick;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface ConvictionPickRepository extends MongoRepository<ConvictionPick, String> {

    List<ConvictionPick> findAllByOrderByConfidenceDesc();
}
