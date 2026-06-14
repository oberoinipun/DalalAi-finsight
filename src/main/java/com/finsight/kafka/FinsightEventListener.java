package com.finsight.kafka;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * Consumes events off the Kafka bus. Only active when the bus is enabled, so no broker
 * connection is attempted in the default (disabled) configuration.
 */
@Component
@ConditionalOnProperty(prefix = "finsight.kafka", name = "enabled", havingValue = "true")
public class FinsightEventListener {

    private static final Logger log = LoggerFactory.getLogger(FinsightEventListener.class);

    @KafkaListener(topics = {FinsightTopics.PIPELINE_EVENTS, FinsightTopics.ALERTS}, groupId = "finsight")
    public void onEvent(String message) {
        log.info("[kafka] consumed event: {}", message);
    }
}
