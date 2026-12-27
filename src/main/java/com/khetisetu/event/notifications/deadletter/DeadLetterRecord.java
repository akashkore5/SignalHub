package com.khetisetu.event.notifications.deadletter;

import com.khetisetu.event.notifications.model.BaseModel;
import lombok.Data;
import lombok.EqualsAndHashCode;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

import java.time.Instant;

/**
 * One record that fell off a consumer onto notification-dlq. Kept as the raw bytes it had
 * on the wire so a replay is byte-for-byte what the original producer sent.
 */
@Data
@EqualsAndHashCode(callSuper = true)
@Document(collection = "dead_letters")
@CompoundIndex(name = "status_next", def = "{'status': 1, 'nextAttemptAt': 1}")
public class DeadLetterRecord extends BaseModel {
    public static final String PENDING = "PENDING";     // will be replayed at nextAttemptAt
    public static final String REPLAYED = "REPLAYED";   // republished to originalTopic
    public static final String PARKED = "PARKED";       // needs a human: poison or out of attempts
    public static final String DISCARDED = "DISCARDED"; // a human gave up on it

    private String originalTopic;
    private Integer originalPartition;
    private Long originalOffset;
    private String key;
    private byte[] value;
    private String exceptionClass;
    private String exceptionMessage;
    private int attempts;          // replays already tried before this landing
    private String status;
    private Instant nextAttemptAt;
    private Instant replayedAt;
    private String lastError;
    private String parkedReason;
}
