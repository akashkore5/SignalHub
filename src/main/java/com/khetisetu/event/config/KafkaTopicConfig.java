package com.khetisetu.event.config;

import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaAdmin;

import java.util.HashMap;
import java.util.Map;

/**
 * Kafka admin configuration to auto-create required topics.
 * Ensures the 'application-logs' topic exists in Aiven Cloud
 * before the LogConsumer attempts to subscribe to it.
 */
@Configuration
public class KafkaTopicConfig {

    @Value("${kafka.bootstrap-servers}")
    private String bootstrapServers;

    @Value("${kafka.sasl-jaas-config:}")
    private String saslJaasConfig;

    @Value("${kafka.sasl-mechanism:SCRAM-SHA-256}")
    private String saslMechanism;

    @Value("${kafka.topic.replicas:2}")
    private int topicReplicas;

    @Value("${kafka.topic.partitions:2}")
    private int topicPartitions;

    private final KafkaSslConfig kafkaSslConfig;

    public KafkaTopicConfig(KafkaSslConfig kafkaSslConfig) {
        this.kafkaSslConfig = kafkaSslConfig;
    }

    @Bean
    public KafkaAdmin kafkaAdmin() {
        Map<String, Object> configs = new HashMap<>();
        configs.put(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        // Full SASL_SSL + SCRAM + Aiven CA from KAFKA_USERNAME/KAFKA_PASSWORD (env-only safe).
        configs.putAll(kafkaSslConfig.securityProps());

        KafkaAdmin admin = new KafkaAdmin(configs);
        admin.setFatalIfBrokerNotAvailable(false);
        admin.setAutoCreate(true);
        return admin;
    }

    @Bean
    public NewTopic applicationLogsTopic() {
        return TopicBuilder.name("application-logs")
                .partitions(topicPartitions)
                .replicas(topicReplicas)
                .build();
    }

    // NOTE: agnexus-queries/agnexus-responses topics are intentionally NOT created.
    // The Aiven plan caps user topics at 5, and the async agnexus Kafka path is
    // unused (agent chat runs synchronously via AgentController REST). Re-add these
    // and set agnexus.kafka.enabled=true when the plan is upgraded.

    @Bean
    public NewTopic notificationsTopic() {
        return TopicBuilder.name("notifications")
                .partitions(topicPartitions)
                .replicas(topicReplicas)
                .build();
    }

    @Bean
    public NewTopic notificationRequestsTopic() {
        return TopicBuilder.name("notification-requests")
                .partitions(topicPartitions)
                .replicas(topicReplicas)
                .build();
    }

    @Bean
    public NewTopic userActivityAnalyticsTopic() {
        return TopicBuilder.name("user-activity-analytics")
                .partitions(topicPartitions)
                .replicas(topicReplicas)
                .build();
    }

    /**
     * Dead-letter topic shared by every consumer in this service (and by the
     * khetisetu backend). It is declared here because the broker runs with
     * auto-create off: before this bean existed, DlqHandler published to a topic
     * nobody had created, the async send failed after the record was already
     * acked, and the notification was gone with one log line.
     */
    @Bean
    public NewTopic notificationDlqTopic() {
        return TopicBuilder.name("notification-dlq")
                .partitions(topicPartitions)
                .replicas(topicReplicas)
                .build();
    }
}
