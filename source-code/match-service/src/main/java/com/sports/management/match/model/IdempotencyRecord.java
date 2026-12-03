package com.sports.management.match.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;

/**
 * Bang luu khoa chong gui lap (Idempotency-Key) cho cac thao tac tao du lieu quan trong (TH9-TH10).
 */
@Entity
@Table(
        name = "idempotency_records",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_idempotency_key_endpoint_user",
                columnNames = {"idempotency_key", "endpoint", "username"}
        )
)
public class IdempotencyRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "endpoint", nullable = false, length = 120)
    private String endpoint;

    @Column(name = "username", nullable = false, length = 100)
    private String username;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "response_status", nullable = false)
    private int responseStatus;

    @Column(name = "response_body", nullable = false, columnDefinition = "TEXT")
    private String responseBody;

    @Column(name = "resource_id")
    private Long resourceId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public IdempotencyRecord() {
    }

    public IdempotencyRecord(
            String idempotencyKey,
            String endpoint,
            String username,
            String requestHash,
            int responseStatus,
            String responseBody,
            Long resourceId) {
        this.idempotencyKey = idempotencyKey;
        this.endpoint = endpoint;
        this.username = username;
        this.requestHash = requestHash;
        this.responseStatus = responseStatus;
        this.responseBody = responseBody;
        this.resourceId = resourceId;
        this.createdAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public String getIdempotencyKey() { return idempotencyKey; }
    public String getEndpoint() { return endpoint; }
    public String getUsername() { return username; }
    public String getRequestHash() { return requestHash; }
    public int getResponseStatus() { return responseStatus; }
    public String getResponseBody() { return responseBody; }
    public Long getResourceId() { return resourceId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
