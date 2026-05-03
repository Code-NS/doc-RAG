package com.rag.platform.config;

import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;

@Configuration
@ConditionalOnProperty(prefix = "rag.async", name = "type", havingValue = "kafka")
public class KafkaConfig {

    @Bean
    public NewTopic ingestTopic(@Autowired AppProperties props) {
        return TopicBuilder.name(props.getAsync().getKafka().getIngestTopic())
                .partitions(3)
                .replicas(1)
                .build();
    }
}
