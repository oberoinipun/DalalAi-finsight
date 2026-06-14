package com.finsight.repository;

import com.finsight.domain.FiiDiiFlow;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface FiiDiiFlowRepository extends MongoRepository<FiiDiiFlow, String> {

    List<FiiDiiFlow> findAllByOrderByDateAsc();

    List<FiiDiiFlow> findTop40ByOrderByDateDesc();
}
