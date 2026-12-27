package com.damianp.triageflow.service;

import com.damianp.triageflow.domain.Priority;
import com.damianp.triageflow.domain.Ticket;
import com.damianp.triageflow.domain.TicketStatus;
import com.damianp.triageflow.domain.TriageHistory;
import com.damianp.triageflow.messaging.TriageResultMessage;
import com.damianp.triageflow.observability.TriageMetrics;
import com.damianp.triageflow.repository.TicketRepository;
import com.damianp.triageflow.repository.TriageHistoryRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Locale;
import java.util.Optional;

@Service
public class TriageResultService {

    private static final Logger log = LoggerFactory.getLogger(TriageResultService.class);

    private final TicketRepository tickets;
    private final TriageHistoryRepository history;
    private final ObjectMapper objectMapper;
    private final TriageMetrics metrics;

    public TriageResultService(TicketRepository tickets, TriageHistoryRepository history,
                               ObjectMapper objectMapper, TriageMetrics metrics) {
        this.tickets = tickets;
        this.history = history;
        this.objectMapper = objectMapper;
        this.metrics = metrics;
    }

    @Transactional
    public void apply(TriageResultMessage result) {
        Optional<Ticket> found = tickets.findById(result.ticketId());
        if (found.isEmpty()) {
            // The ticket transaction may not be visible yet, or the id is wrong. Retry, then DLT.
            throw new IllegalStateException("Ticket " + result.ticketId() + " not found for request " + result.requestId());
        }
        Ticket ticket = found.get();
        Instant now = Instant.now();

        if (!ticket.isCurrentRequest(result.requestId())) {
            log.info("Ignoring stale triage result requestId={} ticketId={} currentRequestId={}",
                    result.requestId(), ticket.getId(), ticket.getRequestId());
            history.save(new TriageHistory(ticket.getId(), result.requestId(), ticket.getAttemptCount(), "STALE",
                    result.priority(), result.category(), result.engine(), result.summary(), null,
                    "Result belongs to an older attempt", now));
            metrics.resultStale();
            return;
        }

        boolean failed = result.status() != null && "FAILED".equalsIgnoreCase(result.status());
        if (!failed && ticket.getStatus() == TicketStatus.TRIAGED) {
            log.info("Ignoring duplicate triage result requestId={} ticketId={}", result.requestId(), ticket.getId());
            metrics.resultStale();
            return;
        }

        if (failed) {
            String error = result.error() == null ? "Worker reported a failure" : result.error();
            ticket.markFailed(error, now);
            tickets.save(ticket);
            history.save(new TriageHistory(ticket.getId(), result.requestId(), ticket.getAttemptCount(), "FAILED",
                    null, null, result.engine(), null, null, ticket.getLastError(), now));
            metrics.resultFailed();
            return;
        }

        Priority priority = parsePriority(result.priority());
        String category = result.category() == null ? "GENERAL" : result.category().trim().toUpperCase(Locale.ROOT);
        String fields = result.extractedFields() == null || result.extractedFields().isNull()
                ? null : writeJson(result.extractedFields());
        ticket.applyResult(priority, category, result.engine(), result.summary(), fields, now);
        tickets.save(ticket);
        history.save(new TriageHistory(ticket.getId(), result.requestId(), ticket.getAttemptCount(), "TRIAGED",
                priority.name(), category, result.engine(), result.summary(), fields, null, now));
        metrics.resultApplied(result.engine());
    }

    @Transactional
    public void markDeadLettered(String payload, String reason) {
        metrics.resultDeadLettered();
        TriageResultMessage result;
        try {
            result = objectMapper.readValue(payload, TriageResultMessage.class);
        } catch (Exception ex) {
            log.warn("Dead-lettered triage result is not valid JSON: {}", reason);
            return;
        }
        if (result.ticketId() == null) {
            return;
        }
        tickets.findById(result.ticketId()).ifPresent(ticket -> {
            Instant now = Instant.now();
            if (result.requestId() != null && ticket.isCurrentRequest(result.requestId())
                    && ticket.getStatus() != TicketStatus.TRIAGED) {
                ticket.markFailed("Result dead-lettered: " + reason, now);
                tickets.save(ticket);
            }
            history.save(new TriageHistory(ticket.getId(),
                    result.requestId() == null ? ticket.getRequestId() : result.requestId(),
                    ticket.getAttemptCount(), "DEAD_LETTERED", null, null, result.engine(), null, null,
                    truncate(reason), now));
        });
    }

    private Priority parsePriority(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Triage result is missing priority");
        }
        try {
            return Priority.valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unknown priority '" + value + "'");
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize extracted fields", ex);
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= 512 ? value : value.substring(0, 512);
    }
}
