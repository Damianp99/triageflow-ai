package com.damianp.triageflow.messaging;

import com.damianp.triageflow.domain.Ticket;
import com.damianp.triageflow.domain.TriageHistory;
import com.damianp.triageflow.observability.TriageMetrics;
import com.damianp.triageflow.repository.TicketRepository;
import com.damianp.triageflow.repository.TriageHistoryRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Component
public class PublishOutcomeRecorder {

    private final TicketRepository tickets;
    private final TriageHistoryRepository history;
    private final TriageMetrics metrics;

    public PublishOutcomeRecorder(TicketRepository tickets, TriageHistoryRepository history, TriageMetrics metrics) {
        this.tickets = tickets;
        this.history = history;
        this.metrics = metrics;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPublished(UUID ticketId, UUID requestId) {
        metrics.requestPublished();
        tickets.findById(ticketId).ifPresent(ticket -> {
            if (ticket.isCurrentRequest(requestId)) {
                history.save(new TriageHistory(ticket.getId(), requestId, ticket.getAttemptCount(), "QUEUED",
                        null, null, null, null, null, null, Instant.now()));
            }
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordPublishFailure(UUID ticketId, UUID requestId, String error) {
        metrics.publishFailed();
        tickets.findById(ticketId).ifPresent(ticket -> {
            if (!ticket.isCurrentRequest(requestId)) {
                return;
            }
            Instant now = Instant.now();
            ticket.markPublishFailed("Kafka publish failed: " + error, now);
            tickets.save(ticket);
            history.save(new TriageHistory(ticket.getId(), requestId, ticket.getAttemptCount(), "PUBLISH_FAILED",
                    null, null, null, null, null, ticket.getLastError(), now));
        });
    }
}
