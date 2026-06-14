package com.finsight.kafka;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Publishes domain events to the Kafka event bus so agents/consumers communicate asynchronously.
 * A no-op when {@code finsight.kafka.enabled=false} (the default), so the app runs with no broker.
 */
@Component
@SuppressWarnings({"rawtypes", "unchecked"})
public class FinsightEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(FinsightEventPublisher.class);

    private final boolean enabled;
    private final ObjectProvider<KafkaTemplate> templateProvider;
    private final ObjectMapper objectMapper;

    public FinsightEventPublisher(@Value("${finsight.kafka.enabled:false}") boolean enabled,
                                  ObjectProvider<KafkaTemplate> templateProvider,
                                  ObjectMapper objectMapper) {
        this.enabled = enabled;
        this.templateProvider = templateProvider;
        this.objectMapper = objectMapper;
    }

    public void publish(String topic, Object event) {
        if (!enabled) {
            return;
        }
        KafkaTemplate template = templateProvider.getIfAvailable();
        if (template == null) {
            return;
        }
        try {
            template.send(topic, objectMapper.writeValueAsString(event));
        } catch (Exception e) {
            log.warn("Kafka publish to {} failed: {}", topic, e.getMessage());
        }
    }
}
