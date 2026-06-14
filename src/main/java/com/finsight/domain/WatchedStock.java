package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/** A stock the user is currently tracking. The watchlist is now data-driven, not hardcoded. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("watchlist")
public class WatchedStock {

    /** Symbol is the document id, so adds are idempotent. */
    @Id
    private String symbol;
    private String name;
    private String sector;
    private Instant addedAt;
}
