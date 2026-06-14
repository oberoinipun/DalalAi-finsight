package com.finsight.kafka;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

/**
 * Creates the Kafka topics — only when the event bus is enabled (and a broker is reachable).
 */
@Configuration
@ConditionalOnProperty(prefix = "finsight.kafka", name = "enabled", havingValue = "true")
public class KafkaConfig {

    @Bean
    public NewTopic pipelineEventsTopic() {
        return TopicBuilder.name(FinsightTopics.PIPELINE_EVENTS).partitions(1).replicas(1).build();
    }

    @Bean
    public NewTopic alertsTopic() {
        return TopicBuilder.name(FinsightTopics.ALERTS).partitions(1).replicas(1).build();
    }
}
