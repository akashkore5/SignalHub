package com.khetisetu.event.notifications.deadletter;

import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/**
 * Human side of the dead-letter queue. Behind the X-API-Key filter like the rest of /api/v1;
 * the khetisetu backend can proxy it for the admin console.
 */
@RestController
@RequestMapping("/api/v1/dead-letters")
@RequiredArgsConstructor
public class DeadLetterController {
    private final DeadLetterService service;

    @GetMapping
    public Page<DeadLetterRecord> list(@RequestParam(defaultValue = DeadLetterRecord.PARKED) String status,
                                       @RequestParam(defaultValue = "0") int page,
                                       @RequestParam(defaultValue = "50") int size) {
        return service.list(status, PageRequest.of(page, Math.min(size, 200)));
    }

    @PostMapping("/{id}/replay")
    public ResponseEntity<DeadLetterRecord> replay(@PathVariable String id) {
        return service.replayNow(id).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<DeadLetterRecord> discard(@PathVariable String id) {
        return service.discard(id).map(ResponseEntity::ok).orElse(ResponseEntity.notFound().build());
    }
}
