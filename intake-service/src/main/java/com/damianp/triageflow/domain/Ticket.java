package com.damianp.triageflow.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "tickets")
public class Ticket {

    @Id
    private UUID id;

    @Column(name = "request_id", nullable = false)
    private UUID requestId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TicketSource source;

    @Column(nullable = false)
    private String subject;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String body;

    @Column(name = "customer_email")
    private String customerEmail;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TicketStatus status;

    @Enumerated(EnumType.STRING)
    @Column(length = 32)
    private Priority priority;

    @Column(length = 64)
    private String category;

    @Column(length = 32)
    private String engine;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(name = "extracted_fields", columnDefinition = "TEXT")
    private String extractedFields;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "last_error", length = 512)
    private String lastError;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    private long version;

    protected Ticket() {
    }

    public Ticket(TicketSource source, String subject, String body, String customerEmail, Instant now) {
        this.id = UUID.randomUUID();
        this.requestId = UUID.randomUUID();
        this.source = source;
        this.subject = subject;
        this.body = body;
        this.customerEmail = customerEmail;
        this.status = TicketStatus.RECEIVED;
        this.attemptCount = 1;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public void markQueued(Instant now) {
        this.status = TicketStatus.QUEUED;
        this.lastError = null;
        this.updatedAt = now;
    }

    public void markPublishFailed(String error, Instant now) {
        this.status = TicketStatus.FAILED;
        this.lastError = truncate(error);
        this.updatedAt = now;
    }

    public void applyResult(Priority priority, String category, String engine, String summary,
                            String extractedFields, Instant now) {
        this.priority = priority;
        this.category = category;
        this.engine = engine;
        this.summary = summary;
        this.extractedFields = extractedFields;
        this.status = TicketStatus.TRIAGED;
        this.lastError = null;
        this.updatedAt = now;
    }

    public void markFailed(String error, Instant now) {
        this.status = TicketStatus.FAILED;
        this.lastError = truncate(error);
        this.updatedAt = now;
    }

    /**
     * Starts a new triage attempt with a fresh requestId, so late results from the
     * previous attempt are recognised as stale and ignored.
     */
    public void requeue(Instant now) {
        this.requestId = UUID.randomUUID();
        this.attemptCount++;
        this.status = TicketStatus.QUEUED;
        this.lastError = null;
        this.updatedAt = now;
    }

    public boolean isCurrentRequest(UUID candidate) {
        return this.requestId.equals(candidate);
    }

    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 512 ? error : error.substring(0, 512);
    }

    public UUID getId() {
        return id;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public TicketSource getSource() {
        return source;
    }

    public String getSubject() {
        return subject;
    }

    public String getBody() {
        return body;
    }

    public String getCustomerEmail() {
        return customerEmail;
    }

    public TicketStatus getStatus() {
        return status;
    }

    public Priority getPriority() {
        return priority;
    }

    public String getCategory() {
        return category;
    }

    public String getEngine() {
        return engine;
    }

    public String getSummary() {
        return summary;
    }

    public String getExtractedFields() {
        return extractedFields;
    }

    public int getAttemptCount() {
        return attemptCount;
    }

    public String getLastError() {
        return lastError;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public long getVersion() {
        return version;
    }
}
