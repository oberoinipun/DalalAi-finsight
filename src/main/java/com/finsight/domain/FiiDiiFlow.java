package com.finsight.domain;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.Indexed;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.LocalDate;
import java.util.Map;

/**
 * One trading day's institutional flow: FII and DII net buy/sell (in ₹ crore), the day's
 * NIFTY proxy close, and net FII flow split by sector — the basis of the smart-money signals.
 *
 * <p>Values are <b>simulated</b> (no free FII/DII feed exists); swap the provider for a vendor feed.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Document("fii_dii_flows")
public class FiiDiiFlow {

    @Id
    private String id;

    @Indexed(unique = true)
    private LocalDate date;

    /** Net foreign institutional flow for the day, ₹ crore (positive = net buyers). */
    private double fiiNetCr;
    /** Net domestic institutional flow for the day, ₹ crore. */
    private double diiNetCr;
    private double niftyClose;

    /** Net FII flow per sector for the day, ₹ crore. */
    private Map<String, Double> sectorFiiNetCr;
}
