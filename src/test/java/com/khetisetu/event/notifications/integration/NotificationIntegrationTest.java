package com.khetisetu.event.notifications.integration;

import static org.awaitility.Awaitility.await;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.khetisetu.event.notifications.service.NotificationProcessingService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.MockBeans;
import org.springframework.context.annotation.Bean;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import com.khetisetu.event.notifications.dto.NotificationRequestEvent;
import com.khetisetu.event.notifications.model.Notification;
import com.khetisetu.event.notifications.provider.NotificationProvider;
import com.khetisetu.event.notifications.repository.NotificationRepository;

@SpringBootTest
@EmbeddedKafka(partitions = 1, topics = { "notification-requests", "notification-dlq" })
@ActiveProfiles("test")
@MockBeans({
        @MockBean(name = "pushNotificationProvider", classes = NotificationProvider.class),
        @MockBean(name = "emailNotificationProvider", classes = NotificationProvider.class),
        @MockBean(com.google.firebase.FirebaseApp.class)
})
class NotificationIntegrationTest {

    @Autowired
    private KafkaTemplate<String, Object> kafkaTemplate;

    @Autowired
    private org.springframework.kafka.test.EmbeddedKafkaBroker embeddedKafka;

    @Autowired
    private com.khetisetu.event.notifications.deadletter.DeadLetterRepository deadLetters;

    private KafkaTemplate<String, String> rawTemplate;

    @org.junit.jupiter.api.BeforeEach
    void rawProducer() {
        var props = org.springframework.kafka.test.utils.KafkaTestUtils.producerProps(embeddedKafka);
        rawTemplate = new KafkaTemplate<>(new org.springframework.kafka.core.DefaultKafkaProducerFactory<>(props,
                new org.apache.kafka.common.serialization.StringSerializer(),
                new org.apache.kafka.common.serialization.StringSerializer()));
    }

    @Autowired
    private NotificationRepository notificationRepository;

    private static de.flapdoodle.embed.mongo.transitions.RunningMongodProcess mongodProcess;

    @DynamicPropertySource
    static void setMongoProperties(DynamicPropertyRegistry registry) {
        mongodProcess = de.flapdoodle.embed.mongo.transitions.Mongod.instance()
                .start(de.flapdoodle.embed.mongo.distribution.Version.Main.V6_0)
                .current();
        int port = mongodProcess.getServerAddress().getPort();
        registry.add("spring.data.mongodb.port", () -> port);
        registry.add("spring.data.mongodb.host", () -> "localhost");
        registry.add("spring.data.mongodb.uri", () -> "mongodb://localhost:" + port + "/test");
        // LogsMongoConfig's second Mongo connection has no :default and this test
        // loads the full context, so it needs this too (same instance, separate db).
        registry.add("spring.data.mongodb.logs.uri", () -> "mongodb://localhost:" + port + "/test_logs");
        registry.add("spring.data.mongodb.logs.database", () -> "test_logs");
    }

    @AfterAll
    static void stopMongo() {
        if (mongodProcess != null) {
            mongodProcess.stop();
        }
    }

    @Test
    void endToEndFlow_ShouldProcessEventAndStoreInMongo() {
        // Arrange
        String userId = "user_" + UUID.randomUUID();
        NotificationRequestEvent event = NotificationRequestEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .userId(userId)
                .recipient(userId)
                .type("PUSH")
                .templateName("test_template")
                .params(new HashMap<>())
                .build();

        // Act
        kafkaTemplate.send("notification-requests", event);

        // Assert
        await().atMost(Duration.ofSeconds(10)).untilAsserted(() -> {
            List<Notification> notifications = notificationRepository.findByRecipient(userId);
            assertNotNull(notifications);
            assertEquals(1, notifications.size());
            assertEquals("test_template", notifications.get(0).getTemplateName());
        });
    }

    @org.springframework.boot.test.context.TestConfiguration
    static class KafkaTestConfig {
        @Autowired
        private org.springframework.boot.autoconfigure.kafka.KafkaProperties properties;

        @Bean
        public org.springframework.kafka.core.ProducerFactory<String, Object> producerFactory() {
            Map<String, Object> configProps = new HashMap<>(properties.buildProducerProperties(null));
            configProps.put(org.apache.kafka.clients.producer.ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG,
                    org.apache.kafka.common.serialization.StringSerializer.class);
            configProps.put(org.apache.kafka.clients.producer.ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG,
                    org.springframework.kafka.support.serializer.JsonSerializer.class);
            return new org.springframework.kafka.core.DefaultKafkaProducerFactory<>(configProps);
        }

        @Bean
        public KafkaTemplate<String, Object> kafkaTemplate() {
            return new KafkaTemplate<>(producerFactory());
        }
    }

    /**
     * A record that cannot even be deserialized must end up on notification-dlq,
     * not vanish. Before Dec 2026 the DLQ topic did not exist on the broker, the
     * send was fire-and-forget and the record was acked anyway.
     */
    @org.junit.jupiter.api.Test
    void unreadableRequestIsDeadLettered() throws Exception {
        var consumerProps = org.springframework.kafka.test.utils.KafkaTestUtils.consumerProps(
                "dlq-assert-" + java.util.UUID.randomUUID(), "true", embeddedKafka);
        consumerProps.put(org.apache.kafka.clients.consumer.ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (var consumer = new org.apache.kafka.clients.consumer.KafkaConsumer<byte[], byte[]>(consumerProps,
                new org.apache.kafka.common.serialization.ByteArrayDeserializer(),
                new org.apache.kafka.common.serialization.ByteArrayDeserializer())) {
            embeddedKafka.consumeFromAnEmbeddedTopic(consumer, "notification-dlq");

            rawTemplate.send("notification-requests", "not json at all").get(10, java.util.concurrent.TimeUnit.SECONDS);

            var records = org.springframework.kafka.test.utils.KafkaTestUtils.getRecords(consumer,
                    java.time.Duration.ofSeconds(30));
            org.assertj.core.api.Assertions.assertThat(records.count()).isGreaterThanOrEqualTo(1);
            var dead = records.iterator().next();
            org.assertj.core.api.Assertions.assertThat(new String(dead.value())).isEqualTo("not json at all");
            // Spring's recoverer stamps where it came from and why
            org.assertj.core.api.Assertions.assertThat(dead.headers().lastHeader("kafka_dlt-original-topic")).isNotNull();
        }
        // and the dead-letter ingester parks it (unreadable = never replayable) for a human
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(30)).untilAsserted(() -> {
            var parked = deadLetters.findByStatusOrderByCreatedAtDesc(
                    com.khetisetu.event.notifications.deadletter.DeadLetterRecord.PARKED,
                    org.springframework.data.domain.PageRequest.of(0, 10)).getContent();
            org.assertj.core.api.Assertions.assertThat(parked).isNotEmpty();
            org.assertj.core.api.Assertions.assertThat(parked.get(0).getOriginalTopic()).isEqualTo("notification-requests");
            org.assertj.core.api.Assertions.assertThat(new String(parked.get(0).getValue())).isEqualTo("not json at all");
            org.assertj.core.api.Assertions.assertThat(parked.get(0).getParkedReason()).contains("deserialized");
        });
    }
}
