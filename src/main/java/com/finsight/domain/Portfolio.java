package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;
import java.util.List;

/** A user portfolio of holdings, used by the risk engine. */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("portfolios")
public class Portfolio {

    @Id
    private String id;
    private String name;
    private List<Holding> holdings;
    private Instant createdAt;

    /** One position. {@code avgCost} is the average buy price per share. */
    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Holding {
        private String symbol;
        private int quantity;
        private double avgCost;
    }
}
