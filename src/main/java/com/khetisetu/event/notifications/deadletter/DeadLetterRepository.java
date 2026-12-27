package com.khetisetu.event.notifications.deadletter;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.time.Instant;
import java.util.List;

public interface DeadLetterRepository extends MongoRepository<DeadLetterRecord, String> {
    List<DeadLetterRecord> findTop100ByStatusAndNextAttemptAtBeforeOrderByNextAttemptAtAsc(String status, Instant before);
    Page<DeadLetterRecord> findByStatusOrderByCreatedAtDesc(String status, Pageable pageable);
    long countByStatus(String status);
}
