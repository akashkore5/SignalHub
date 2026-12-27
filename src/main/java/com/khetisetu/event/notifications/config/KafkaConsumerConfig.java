// src/main/java/com/khetisetu/event/notifications/config/KafkaConsumerConfig.java
package com.khetisetu.event.notifications.config;

import com.khetisetu.event.logs.dto.LogEvent;
import com.khetisetu.event.notifications.dto.NotificationEvent;
import com.khetisetu.event.notifications.dto.NotificationRequestEvent;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.annotation.EnableKafka;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.core.ConsumerFactory;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.listener.ContainerProperties;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.core.KafkaOperations;
import org.springframework.kafka.core.MicrometerConsumerListener;
import org.springframework.kafka.support.serializer.DeserializationException;
import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.ObjectProvider;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.kafka.support.serializer.ErrorHandlingDeserializer;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.util.backoff.FixedBackOff;

import org.apache.kafka.common.serialization.Deserializer;

import java.util.HashMap;
import java.util.Map;

// src/main/java/com/khetisetu/event/notifications/config/KafkaConsumerConfig.java
@EnableKafka
@Configuration
public class KafkaConsumerConfig {

    @Value("${kafka.bootstrap-servers:localhost:9092}")
    private String bootstrapServers;

    @Value("${kafka.sasl-jaas-config:}")
    private String saslJaasConfig;

    @Value("${kafka.sasl-mechanism:SCRAM-SHA-256}")
    private String saslMechanism;

        private final com.khetisetu.event.config.KafkaSslConfig kafkaSslConfig;
    private KafkaOperations<Object, Object> dlq;
    private final MeterRegistry meterRegistry; // null when no registry (tests without actuator)

    public KafkaConsumerConfig(com.khetisetu.event.config.KafkaSslConfig kafkaSslConfig,
                               ObjectProvider<MeterRegistry> meterRegistry) {
        this.kafkaSslConfig = kafkaSslConfig;
        this.meterRegistry = meterRegistry.getIfAvailable();
    }

    /**
     * Template used only by the dead-letter recoverer. Not a Spring bean on
     * purpose: a second KafkaTemplate bean makes Boot's auto-configured
     * KafkaTemplate&lt;String,Object&gt; back off and every service that injects it
     * fails to start. A record that failed to deserialize arrives as its
     * original bytes, one that failed in the listener as the deserialized
     * object, so serializers are chosen by value type.
     */
    private KafkaOperations<Object, Object> dlqTemplate() {
        if (dlq != null) return dlq;
        Map<String, Object> props = new HashMap<>();
        props.put(org.apache.kafka.clients.producer.ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(org.apache.kafka.clients.producer.ProducerConfig.ACKS_CONFIG, "all");
        props.put(org.apache.kafka.clients.producer.ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000);
        props.put(org.apache.kafka.clients.producer.ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000);
        props.putAll(kafkaSslConfig.securityProps());
        var bytesOrJson = new org.springframework.kafka.support.serializer.DelegatingByTypeSerializer(Map.of(
                byte[].class, new org.apache.kafka.common.serialization.ByteArraySerializer(),
                Object.class, new JsonSerializer<>()), true);
        var bytesOrString = new org.springframework.kafka.support.serializer.DelegatingByTypeSerializer(Map.of(
                byte[].class, new org.apache.kafka.common.serialization.ByteArraySerializer(),
                Object.class, new StringSerializer()), true);
        var factory = new org.springframework.kafka.core.DefaultKafkaProducerFactory<Object, Object>(props, bytesOrString, bytesOrJson);
        if (meterRegistry != null) {
            // kafka_producer_topic_record_send_total{topic="notification-dlq"} for Prometheus
            factory.addListener(new org.springframework.kafka.core.MicrometerProducerListener<>(meterRegistry));
        }
        dlq = new org.springframework.kafka.core.KafkaTemplate<>(factory);
        return dlq;
    }

    /** Consumer factory with Micrometer client metrics (records-lag-max etc.) when a registry exists. */
    private <T> DefaultKafkaConsumerFactory<String, T> consumerFactory(String groupId, Deserializer<T> valueDeserializer) {
        var factory = new DefaultKafkaConsumerFactory<>(baseProps(groupId), new StringDeserializer(), valueDeserializer);
        if (meterRegistry != null) {
            factory.addListener(new MicrometerConsumerListener<>(meterRegistry));
        }
        return factory;
    }

    /**
     * Retry a failing record three times a second apart, then publish it to
     * notification-dlq and move on. Replaces both the old "log and drop" handler
     * and DlqHandler: the recoverer waits for the dead-letter send to be
     * acknowledged (default 30 s), so a DLQ that cannot be written keeps the
     * record on the source partition instead of losing it. A record that cannot
     * be deserialized is sent straight to the DLQ as its original bytes.
     */
    private DefaultErrorHandler deadLetterAfterRetries(String what) {
        var log = LoggerFactory.getLogger(KafkaConsumerConfig.class);
        var publish = new DeadLetterPublishingRecoverer(dlqTemplate(),
                (record, ex) -> new TopicPartition("notification-dlq", -1));
        var handler = new DefaultErrorHandler((record, ex) -> {
            log.error("Dead-lettering {} at {}-{}@{}: {}", what, record.topic(), record.partition(), record.offset(),
                    ex.getMessage());
            publish.accept(record, ex);
        }, new FixedBackOff(1000L, 3));
        handler.addNotRetryableExceptions(DeserializationException.class);
        // These containers ack MANUAL_IMMEDIATE, and the error handler only commits a
        // recovered record's offset when told to. Without this the dead-lettered record
        // stayed uncommitted (seen live: delivery-group p2 offset "-", lag 1 after the
        // first DLQ) and a restart would consume and dead-letter it again.
        handler.setCommitRecovered(true);
        return handler;
    }

    /**
     * Wraps a value deserializer so that an undeserializable record becomes a
     * recoverable, record-level error instead of a fatal one.
     *
     * Without this, deserialization happens inside the consumer's poll loop —
     * BEFORE any CommonErrorHandler can see the record — so a single malformed
     * message throws out of poll(), the container retries the same offset, and
     * the partition is blocked permanently. No error handler can rescue it,
     * because the error handler is never reached.
     *
     * This is not hypothetical: a plain-text smoke-test message at offset 0 of
     * notifications/p2 blocked that partition indefinitely, silently stranding
     * every real notification queued behind it.
     */
    private static <T> Deserializer<T> safeJson(Class<T> type) {
        return new ErrorHandlingDeserializer<>(new JsonDeserializer<>(type, false));
    }

    /**
     * Logs and skips a record that could not be processed, rather than retrying
     * it forever. Pairs with {@link #safeJson}: that surfaces the bad record,
     * this one lets the container move past it and commit.
     */
    private static DefaultErrorHandler skipAfterRetries(String what) {
        return new DefaultErrorHandler(
                (record, ex) -> LoggerFactory.getLogger(KafkaConsumerConfig.class)
                        .error("Dropping unprocessable {} at {}-{}@{} after retries: {}",
                                what, record.topic(), record.partition(), record.offset(), record.value(), ex),
                new FixedBackOff(1000L, 3));
    }

    // DIRECT: NotificationEvent
    @Bean
    public ConsumerFactory<String, NotificationEvent> directConsumerFactory() {
        return consumerFactory("notification-event-group", safeJson(NotificationEvent.class));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, NotificationEvent> directFactory() {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, NotificationEvent>();
        factory.setConsumerFactory(directConsumerFactory());
        factory.setConcurrency(3);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        factory.setCommonErrorHandler(deadLetterAfterRetries("notification event"));
        return factory;
    }

    // RULE-BASED: NotificationRequestEvent
    @Bean
    public ConsumerFactory<String, NotificationRequestEvent> ruleConsumerFactory() {
        return consumerFactory("delivery-group", safeJson(NotificationRequestEvent.class));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, NotificationRequestEvent> ruleFactory() {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, NotificationRequestEvent>();
        factory.setConsumerFactory(ruleConsumerFactory());
        factory.setConcurrency(6);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        factory.setCommonErrorHandler(deadLetterAfterRetries("notification request"));
        return factory;
    }

    // ANALYTICS: Any Object
    @Bean
    public ConsumerFactory<String, Object> analyticsConsumerFactory() {
        Map<String, Object> props = baseProps("analytics-group");
        props.put(JsonDeserializer.TRUSTED_PACKAGES, "*");
        props.put(JsonDeserializer.USE_TYPE_INFO_HEADERS, false);
        var factory = new DefaultKafkaConsumerFactory<String, Object>(props, new StringDeserializer(), safeJson(Object.class));
        if (meterRegistry != null) {
            factory.addListener(new MicrometerConsumerListener<>(meterRegistry));
        }
        return factory;
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, Object> analyticsFactory() {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, Object>();
        factory.setConsumerFactory(analyticsConsumerFactory());
        factory.setConcurrency(2);
        factory.setCommonErrorHandler(skipAfterRetries("analytics event"));
        return factory;
    }

    // LOG EVENTS: LogEvent from main backend
    @Bean
    public ConsumerFactory<String, LogEvent> logConsumerFactory() {
        return consumerFactory("log-consumer-group", safeJson(LogEvent.class));
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, LogEvent> logFactory() {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, LogEvent>();
        factory.setConsumerFactory(logConsumerFactory());
        factory.setConcurrency(2);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.MANUAL_IMMEDIATE);
        factory.setCommonErrorHandler(deadLetterAfterRetries("log event"));
        return factory;
    }

    // AGNEXUS: raw String messages from agnexus-queries
    @Bean
    public ConsumerFactory<String, String> agnexusConsumerFactory() {
        Map<String, Object> props = baseProps("agnexus-group");
        return new DefaultKafkaConsumerFactory<>(
                props,
                new StringDeserializer(),
                new StringDeserializer()
        );
    }

    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, String> agnexusFactory() {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, String>();
        factory.setConsumerFactory(agnexusConsumerFactory());
        return factory;
    }

    // DEAD LETTERS: raw bytes, so nothing here can fail to deserialize. Errors (a Mongo write
    // failing) are logged and skipped after retries, never sent back to the DLQ.
    @Bean
    public ConcurrentKafkaListenerContainerFactory<byte[], byte[]> deadLetterFactory() {
        Map<String, Object> props = baseProps("dlq-ingest");
        var consumerFactory = new DefaultKafkaConsumerFactory<byte[], byte[]>(props,
                new org.apache.kafka.common.serialization.ByteArrayDeserializer(),
                new org.apache.kafka.common.serialization.ByteArrayDeserializer());
        if (meterRegistry != null) {
            consumerFactory.addListener(new MicrometerConsumerListener<>(meterRegistry));
        }
        var factory = new ConcurrentKafkaListenerContainerFactory<byte[], byte[]>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(1);
        factory.getContainerProperties().setAckMode(ContainerProperties.AckMode.RECORD);
        factory.setCommonErrorHandler(skipAfterRetries("dead letter"));
        return factory;
    }

    private Map<String, Object> baseProps(String groupId) {
        Map<String, Object> props = new HashMap<>();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, groupId);
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, JsonDeserializer.class);
        props.put(JsonDeserializer.TRUSTED_PACKAGES, "*");
        props.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        // Full SASL_SSL + SCRAM + Aiven CA, built from KAFKA_USERNAME/KAFKA_PASSWORD.
        // Works even without application.properties (env-only deploys like Render).
        props.putAll(kafkaSslConfig.securityProps());

        props.put(ConsumerConfig.ALLOW_AUTO_CREATE_TOPICS_CONFIG, true);
        return props;
    }
}