package com.sports.management.match.repository;

import com.sports.management.match.model.IdempotencyRecord;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface IdempotencyRecordRepository extends JpaRepository<IdempotencyRecord, Long> {
    Optional<IdempotencyRecord> findByIdempotencyKeyAndEndpointAndUsername(
            String idempotencyKey,
            String endpoint,
            String username
    );
}
