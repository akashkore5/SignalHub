package com.khetisetu.event.notifications.deadletter;

import com.khetisetu.event.config.KafkaSslConfig;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.header.Header;
import org.apache.kafka.common.header.Headers;
import org.apache.kafka.common.serialization.ByteArraySerializer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.DefaultKafkaProducerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Closes the loop on notification-dlq. Before this nobody consumed the topic: the alert
 * said "a record is there" and a human had to rpk it back by hand.
 *
 * <p>Every record that lands on the DLQ (from this service or from the khetisetu backend,
 * which shares the topic) is stored in Mongo as the bytes it had on the wire, then:
 * <ul>
 *   <li>a record that can never succeed — it failed to deserialize, or it has already been
 *       replayed {@value #MAX_ATTEMPTS} times — is PARKED for a human (see the
 *       /api/v1/dead-letters endpoints and the KafkaDeadLetterParked alert);</li>
 *   <li>anything else is PENDING and republished to its original topic after a growing
 *       delay (5, 15, 60 minutes), carrying an x-replay-attempt header so the count survives
 *       another trip through the DLQ.</li>
 * </ul>
 * Replays are byte-for-byte, so the original consumer sees exactly what the producer sent.
 * Single instance by design (one SignalHub container); the scheduled replay is not leader-elected.</p>
 */
@Service
@Slf4j
public class DeadLetterService {
    static final int MAX_ATTEMPTS = 3;
    static final String ATTEMPT_HEADER = "x-replay-attempt";
    static final String ID_HEADER = "x-dead-letter-id";
    private static final Duration[] BACKOFF = { Duration.ofMinutes(5), Duration.ofMinutes(15), Duration.ofMinutes(60) };

    private final DeadLetterRepository repository;
    private final KafkaTemplate<byte[], byte[]> replayTemplate;
    private final Counter ingested, replayed, parked;
    private final AtomicLong parkedGauge = new AtomicLong();

    public DeadLetterService(DeadLetterRepository repository, KafkaSslConfig kafkaSslConfig,
                             @Value("${kafka.bootstrap-servers:localhost:9092}") String bootstrapServers,
                             MeterRegistry meterRegistry) {
        this.repository = repository;
        // Not a Spring bean on purpose: a second KafkaTemplate bean makes Boot's auto-configured
        // one back off (same lesson as the DLQ template in KafkaConsumerConfig).
        Map<String, Object> props = new HashMap<>();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        props.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000);
        props.put(ProducerConfig.MAX_BLOCK_MS_CONFIG, 10_000);
        props.putAll(kafkaSslConfig.securityProps());
        this.replayTemplate = new KafkaTemplate<>(new DefaultKafkaProducerFactory<>(props, new ByteArraySerializer(), new ByteArraySerializer()));
        this.ingested = meterRegistry.counter("deadletter.ingested");
        this.replayed = meterRegistry.counter("deadletter.replayed");
        this.parked = meterRegistry.counter("deadletter.parked");
        Gauge.builder("deadletter.parked.current", parkedGauge, AtomicLong::get)
                .description("Dead-lettered records waiting for a human").register(meterRegistry);
    }

    // ---- ingest -------------------------------------------------------------------------

    @KafkaListener(topics = "notification-dlq", groupId = "dlq-ingest", containerFactory = "deadLetterFactory")
    public void ingest(ConsumerRecord<byte[], byte[]> record) {
        Headers h = record.headers();
        int attempts = intHeader(h, ATTEMPT_HEADER).orElse(0);
        String exception = stringHeader(h, "kafka_dlt-exception-fqcn").orElse("");
        String message = stringHeader(h, "kafka_dlt-exception-message").orElse("");

        DeadLetterRecord dl = new DeadLetterRecord();
        dl.createdAt = Instant.now(); // no @EnableMongoAuditing in this service
        dl.setOriginalTopic(stringHeader(h, "kafka_dlt-original-topic").orElse("unknown"));
        dl.setOriginalPartition(intHeader(h, "kafka_dlt-original-partition").orElse(null));
        dl.setOriginalOffset(longHeader(h, "kafka_dlt-original-offset").orElse(null));
        dl.setKey(record.key() == null ? null : new String(record.key(), StandardCharsets.UTF_8));
        dl.setValue(record.value());
        dl.setExceptionClass(exception);
        dl.setExceptionMessage(message.length() > 1000 ? message.substring(0, 1000) : message);
        dl.setAttempts(attempts);

        Decision d = decide(exception, attempts, Instant.now());
        dl.setStatus(d.status());
        dl.setNextAttemptAt(d.nextAttemptAt());
        dl.setParkedReason(d.reason());
        repository.save(dl);
        ingested.increment();
        if (DeadLetterRecord.PARKED.equals(d.status())) {
            parked.increment();
            refreshParkedGauge();
            log.error("Dead letter PARKED ({}): {} {}-{}@{} key={} id={}", d.reason(), dl.getOriginalTopic(),
                    dl.getOriginalPartition(), dl.getOriginalOffset(), dl.getKey(), dl.getId());
        } else {
            log.warn("Dead letter queued for replay #{} at {}: {} key={} id={}", attempts + 1, d.nextAttemptAt(),
                    dl.getOriginalTopic(), dl.getKey(), dl.getId());
        }
    }

    /** Pure decision so it can be unit-tested: park poison and exhausted records, back off the rest. */
    static Decision decide(String exceptionClass, int attempts, Instant now) {
        if (exceptionClass != null && (exceptionClass.endsWith("DeserializationException")
                || exceptionClass.endsWith("SerializationException") || exceptionClass.contains("Json"))) {
            return new Decision(DeadLetterRecord.PARKED, null, "cannot be deserialized; replaying would fail the same way");
        }
        if (attempts >= MAX_ATTEMPTS) {
            return new Decision(DeadLetterRecord.PARKED, null, "failed " + attempts + " replays");
        }
        return new Decision(DeadLetterRecord.PENDING, now.plus(BACKOFF[Math.min(attempts, BACKOFF.length - 1)]), null);
    }

    record Decision(String status, Instant nextAttemptAt, String reason) {}

    // ---- replay -------------------------------------------------------------------------

    @Scheduled(fixedDelayString = "${deadletter.replay.interval-ms:60000}", initialDelayString = "${deadletter.replay.initial-delay-ms:60000}")
    public void replayDue() {
        List<DeadLetterRecord> due = repository.findTop100ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(
                DeadLetterRecord.PENDING, Instant.now());
        for (DeadLetterRecord dl : due) {
            replay(dl);
        }
    }

    private void replay(DeadLetterRecord dl) {
        ProducerRecord<byte[], byte[]> out = new ProducerRecord<>(dl.getOriginalTopic(),
                dl.getKey() == null ? null : dl.getKey().getBytes(StandardCharsets.UTF_8), dl.getValue());
        out.headers().add(ATTEMPT_HEADER, Integer.toString(dl.getAttempts() + 1).getBytes(StandardCharsets.UTF_8));
        out.headers().add(ID_HEADER, dl.getId().getBytes(StandardCharsets.UTF_8));
        try {
            replayTemplate.send(out).get(30, TimeUnit.SECONDS);
            dl.setStatus(DeadLetterRecord.REPLAYED);
            dl.setReplayedAt(Instant.now());
            dl.setLastError(null);
            replayed.increment();
            log.info("Dead letter replayed to {} (attempt {}): id={}", dl.getOriginalTopic(), dl.getAttempts() + 1, dl.getId());
        } catch (Exception e) {
            dl.setLastError(e.getMessage());
            dl.setNextAttemptAt(Instant.now().plus(Duration.ofMinutes(5)));
            log.warn("Dead letter replay failed, will retry at {}: id={} {}", dl.getNextAttemptAt(), dl.getId(), e.getMessage());
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
        }
        repository.save(dl);
    }

    // ---- admin --------------------------------------------------------------------------

    public Page<DeadLetterRecord> list(String status, Pageable pageable) {
        return repository.findByStatusOrderByCreatedAtDesc(status, pageable);
    }

    /** A human decided a parked (or pending) record should go now. */
    public Optional<DeadLetterRecord> replayNow(String id) {
        return repository.findById(id).map(dl -> {
            dl.setStatus(DeadLetterRecord.PENDING);
            dl.setNextAttemptAt(Instant.now());
            replay(dl);
            refreshParkedGauge();
            return dl;
        });
    }

    public Optional<DeadLetterRecord> discard(String id) {
        return repository.findById(id).map(dl -> {
            dl.setStatus(DeadLetterRecord.DISCARDED);
            repository.save(dl);
            refreshParkedGauge();
            return dl;
        });
    }

    @Scheduled(fixedDelayString = "${deadletter.gauge.interval-ms:60000}")
    public void refreshParkedGauge() {
        parkedGauge.set(repository.countByStatus(DeadLetterRecord.PARKED));
    }

    // ---- header helpers -------------------------------------------------------------------

    private static Optional<String> stringHeader(Headers h, String name) {
        Header header = h.lastHeader(name);
        return header == null || header.value() == null ? Optional.empty() : Optional.of(new String(header.value(), StandardCharsets.UTF_8));
    }

    /** Spring writes the dlt partition as 4 bytes and our own counter as a decimal string; accept both. */
    private static Optional<Integer> intHeader(Headers h, String name) {
        Header header = h.lastHeader(name);
        if (header == null || header.value() == null) return Optional.empty();
        byte[] v = header.value();
        if (v.length == 4) return Optional.of(ByteBuffer.wrap(v).getInt());
        try { return Optional.of(Integer.parseInt(new String(v, StandardCharsets.UTF_8).trim())); } catch (NumberFormatException e) { return Optional.empty(); }
    }

    private static Optional<Long> longHeader(Headers h, String name) {
        Header header = h.lastHeader(name);
        if (header == null || header.value() == null) return Optional.empty();
        byte[] v = header.value();
        if (v.length == 8) return Optional.of(ByteBuffer.wrap(v).getLong());
        try { return Optional.of(Long.parseLong(new String(v, StandardCharsets.UTF_8).trim())); } catch (NumberFormatException e) { return Optional.empty(); }
    }
}
