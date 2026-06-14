package com.finsight.domain;

/** The kind of threshold breach that produced an alert. */
public enum AlertType {
    PRICE_MOVE,        // large absolute daily price change
    VOLUME_SPIKE,      // volume well above its average
    HIGH_RISK_SCORE    // AI risk score crossed the threshold
}
