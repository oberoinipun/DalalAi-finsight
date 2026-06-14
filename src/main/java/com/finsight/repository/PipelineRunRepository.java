package com.finsight.repository;

import com.finsight.domain.PipelineRun;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface PipelineRunRepository extends MongoRepository<PipelineRun, String> {

    List<PipelineRun> findTop20ByOrderByStartedAtDesc();

    Optional<PipelineRun> findFirstByOrderByStartedAtDesc();
}
