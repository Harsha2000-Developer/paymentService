package com.ecommerce.paymentservice.config;

import com.ecommerce.paymentservice.events.Topics;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

/**
 * Creates the topics this service uses on startup when {@code app.kafka.create-topics} is true.
 *
 * <p>Local development and tests only. In AWS, Terraform owns every topic.
 */
@Configuration(proxyBeanMethods = false)
@ConditionalOnBooleanProperty("app.kafka.create-topics")
public class KafkaTopicConfig {

    /**
     * Published, consumed and dead-letter topics.
     *
     * @param properties application settings
     * @param service this service's name
     * @return the topic definitions
     */
    @Bean
    KafkaAdmin.NewTopics paymentTopics(AppProperties properties, @Value("${spring.application.name}") String service) {
        int partitions = properties.kafka().partitions();
        short replicas = properties.kafka().replicationFactor();
        return new KafkaAdmin.NewTopics(
                topic(Topics.PAYMENTS, partitions, replicas),
                topic(Topics.PAYMENT_COMMANDS, partitions, replicas),
                topic(Topics.deadLetter(Topics.PAYMENT_COMMANDS, service), 1, replicas));
    }

    private static NewTopic topic(String name, int partitions, short replicas) {
        return TopicBuilder.name(name).partitions(partitions).replicas(replicas).build();
    }
}
