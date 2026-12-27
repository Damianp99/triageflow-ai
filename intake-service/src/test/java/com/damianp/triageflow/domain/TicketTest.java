package com.damianp.triageflow.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class TicketTest {

    private static final Instant NOW = Instant.parse("2026-12-27T13:00:00Z");

    @Test
    void newTicketStartsReceivedWithFirstAttempt() {
        Ticket ticket = new Ticket(TicketSource.TICKET, "Subject", "Body", null, NOW);

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.RECEIVED);
        assertThat(ticket.getAttemptCount()).isEqualTo(1);
        assertThat(ticket.getRequestId()).isNotNull();
    }

    @Test
    void applyResultStoresTriageOutcome() {
        Ticket ticket = new Ticket(TicketSource.DOCUMENT, "Invoice", "Please refund", "a@example.com", NOW);
        ticket.markQueued(NOW);

        ticket.applyResult(Priority.HIGH, "BILLING", "rules", "Refund request", "{\"orderId\":\"A-1\"}", NOW);

        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.TRIAGED);
        assertThat(ticket.getPriority()).isEqualTo(Priority.HIGH);
        assertThat(ticket.getCategory()).isEqualTo("BILLING");
        assertThat(ticket.getEngine()).isEqualTo("rules");
        assertThat(ticket.getExtractedFields()).contains("A-1");
    }

    @Test
    void requeueAssignsNewRequestIdAndIncrementsAttempt() {
        Ticket ticket = new Ticket(TicketSource.TICKET, "Subject", "Body", null, NOW);
        ticket.markQueued(NOW);
        ticket.markFailed("worker error", NOW);
        UUID firstRequest = ticket.getRequestId();

        ticket.requeue(NOW.plusSeconds(60));

        assertThat(ticket.getRequestId()).isNotEqualTo(firstRequest);
        assertThat(ticket.getAttemptCount()).isEqualTo(2);
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.QUEUED);
        assertThat(ticket.getLastError()).isNull();
        assertThat(ticket.isCurrentRequest(firstRequest)).isFalse();
        assertThat(ticket.isCurrentRequest(ticket.getRequestId())).isTrue();
    }

    @Test
    void longErrorsAreTruncatedToColumnLength() {
        Ticket ticket = new Ticket(TicketSource.TICKET, "Subject", "Body", null, NOW);

        ticket.markFailed("x".repeat(900), NOW);

        assertThat(ticket.getLastError()).hasSize(512);
        assertThat(ticket.getStatus()).isEqualTo(TicketStatus.FAILED);
    }
}
