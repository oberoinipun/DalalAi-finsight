package com.finsight.repository;

import com.finsight.domain.MarketSnapshot;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface MarketSnapshotRepository extends MongoRepository<MarketSnapshot, String> {

    Optional<MarketSnapshot> findFirstBySymbolOrderByCollectedAtDesc(String symbol);

    /** Most recent snapshots for a symbol, newest first — used for trend charts. */
    List<MarketSnapshot> findTop60BySymbolOrderByCollectedAtDesc(String symbol);

    /** Longer window for risk-metric return series. */
    List<MarketSnapshot> findTop120BySymbolOrderByCollectedAtDesc(String symbol);
}
