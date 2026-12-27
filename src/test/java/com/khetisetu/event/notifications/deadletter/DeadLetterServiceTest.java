package com.khetisetu.event.notifications.deadletter;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class DeadLetterServiceTest {
    private final Instant now = Instant.parse("2026-12-27T12:00:00Z");

    @Test
    void poisonRecordsArePerkedNotReplayed() {
        var d = DeadLetterService.decide("org.springframework.kafka.support.serializer.DeserializationException", 0, now);
        assertThat(d.status()).isEqualTo(DeadLetterRecord.PARKED);
        assertThat(d.nextAttemptAt()).isNull();
        assertThat(d.reason()).contains("deserialized");
    }

    @Test
    void transientFailuresBackOffFiveFifteenSixtyMinutes() {
        assertThat(DeadLetterService.decide("java.net.SocketTimeoutException", 0, now).nextAttemptAt()).isEqualTo(now.plus(Duration.ofMinutes(5)));
        assertThat(DeadLetterService.decide("java.net.SocketTimeoutException", 1, now).nextAttemptAt()).isEqualTo(now.plus(Duration.ofMinutes(15)));
        var third = DeadLetterService.decide("java.net.SocketTimeoutException", 2, now);
        assertThat(third.status()).isEqualTo(DeadLetterRecord.PENDING);
        assertThat(third.nextAttemptAt()).isEqualTo(now.plus(Duration.ofMinutes(60)));
    }

    @Test
    void exhaustedRecordsArePerked() {
        var d = DeadLetterService.decide("java.net.SocketTimeoutException", DeadLetterService.MAX_ATTEMPTS, now);
        assertThat(d.status()).isEqualTo(DeadLetterRecord.PARKED);
        assertThat(d.reason()).contains("3 replays");
    }
}
