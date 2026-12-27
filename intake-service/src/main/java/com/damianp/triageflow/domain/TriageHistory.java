package com.damianp.triageflow.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "triage_history")
public class TriageHistory {

    @Id
    private UUID id;

    @Column(name = "ticket_id", nullable = false)
    private UUID ticketId;

    @Column(name = "request_id", nullable = false)
    private UUID requestId;

    @Column(nullable = false)
    private int attempt;

    @Column(nullable = false, length = 32)
    private String outcome;

    @Column(length = 32)
    private String priority;

    @Column(length = 64)
    private String category;

    @Column(length = 32)
    private String engine;

    @Column(columnDefinition = "TEXT")
    private String summary;

    @Column(name = "extracted_fields", columnDefinition = "TEXT")
    private String extractedFields;

    @Column(length = 512)
    private String detail;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected TriageHistory() {
    }

    public TriageHistory(UUID ticketId, UUID requestId, int attempt, String outcome, String priority,
                         String category, String engine, String summary, String extractedFields,
                         String detail, Instant createdAt) {
        this.id = UUID.randomUUID();
        this.ticketId = ticketId;
        this.requestId = requestId;
        this.attempt = attempt;
        this.outcome = outcome;
        this.priority = priority;
        this.category = category;
        this.engine = engine;
        this.summary = summary;
        this.extractedFields = extractedFields;
        this.detail = detail;
        this.createdAt = createdAt;
    }

    public UUID getId() {
        return id;
    }

    public UUID getTicketId() {
        return ticketId;
    }

    public UUID getRequestId() {
        return requestId;
    }

    public int getAttempt() {
        return attempt;
    }

    public String getOutcome() {
        return outcome;
    }

    public String getPriority() {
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

    public String getDetail() {
        return detail;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }
}
