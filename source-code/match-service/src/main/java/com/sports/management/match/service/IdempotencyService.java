package com.sports.management.match.service;

import com.sports.management.match.model.IdempotencyRecord;
import com.sports.management.match.model.Match;
import com.sports.management.match.repository.IdempotencyRecordRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;

/**
 * Quan ly chong gui lap (Idempotency-Key) cho POST /api/v1/matches (TH9-TH10).
 * - Cung key + cung payload -> tra lai ket qua cu (REPLAYED), khong tao ban ghi trung.
 * - Cung key + khac payload -> tu choi 409 Conflict de bao ve tinh toan ven nghiep vu.
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);

    private final IdempotencyRecordRepository repository;

    public IdempotencyService(IdempotencyRecordRepository repository) {
        this.repository = repository;
    }

    public String normalizeAndValidateKey(String rawKey) {
        if (rawKey == null || rawKey.isBlank()) {
            return null;
        }
        String key = rawKey.trim();
        if (key.length() > 128 || !key.matches("[A-Za-z0-9._:-]+")) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Invalid Idempotency-Key header format (allowed: A-Z, a-z, 0-9, ., _, :, -; max 128 chars)"
            );
        }
        return key;
    }

    public String hashMatchRequest(Match match) {
        String canonical = String.join("|",
                safe(match.getTournamentId()),
                safe(match.getCompetitionId()),
                safe(match.getRound()),
                safe(match.getParticipant1Id()),
                safe(match.getParticipant2Id()),
                safe(match.getMatchTime()),
                safe(match.getLocation()),
                safe(match.getRefereeUsername()),
                safe(match.getReferee())
        );
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    public Optional<IdempotencyRecord> findReplayOrThrowConflict(
            String key,
            String endpoint,
            String username,
            String requestHash) {
        Optional<IdempotencyRecord> existingOpt =
                repository.findByIdempotencyKeyAndEndpointAndUsername(key, endpoint, username);
        if (existingOpt.isEmpty()) {
            return Optional.empty();
        }
        IdempotencyRecord existing = existingOpt.get();
        if (!Objects.equals(existing.getRequestHash(), requestHash)) {
            log.warn("[IDEMPOTENCY_CONFLICT] key={} endpoint={} user={} reused with different payload",
                    key, endpoint, username);
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Idempotency-Key '" + key + "' đã được sử dụng cho một payload yêu cầu khác"
            );
        }
        log.info("[IDEMPOTENCY_REPLAY] key={} endpoint={} user={} returning cached resourceId={}",
                key, endpoint, username, existing.getResourceId());
        return Optional.of(existing);
    }

    public IdempotencyRecord saveRecord(
            String key,
            String endpoint,
            String username,
            String requestHash,
            int responseStatus,
            String responseBody,
            Long resourceId) {
        try {
            return repository.save(new IdempotencyRecord(
                    key, endpoint, username, requestHash, responseStatus, responseBody, resourceId));
        } catch (DataIntegrityViolationException ex) {
            return repository.findByIdempotencyKeyAndEndpointAndUsername(key, endpoint, username)
                    .orElseThrow(() -> ex);
        }
    }

    private static String safe(Object val) {
        return val == null ? "" : String.valueOf(val).trim();
    }
}
