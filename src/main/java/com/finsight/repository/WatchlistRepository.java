package com.finsight.repository;

import com.finsight.domain.WatchedStock;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;

public interface WatchlistRepository extends MongoRepository<WatchedStock, String> {

    List<WatchedStock> findAllByOrderByAddedAtAsc();
}
