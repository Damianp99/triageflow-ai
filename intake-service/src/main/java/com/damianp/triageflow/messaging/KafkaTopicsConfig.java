package com.damianp.triageflow.messaging;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
public class KafkaTopicsConfig {

    private final int partitions;

    public KafkaTopicsConfig(@Value("${triageflow.topics.partitions:3}") int partitions) {
        this.partitions = partitions;
    }

    @Bean
    public NewTopic triageRequestsTopic(@Value("${triageflow.topics.requests}") String name) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }

    @Bean
    public NewTopic triageResultsTopic(@Value("${triageflow.topics.results}") String name) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }

    @Bean
    public NewTopic triageRequestsDltTopic(@Value("${triageflow.topics.requests-dlt}") String name) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }

    @Bean
    public NewTopic triageResultsDltTopic(@Value("${triageflow.topics.results-dlt}") String name) {
        return TopicBuilder.name(name).partitions(partitions).replicas(1).build();
    }
}
