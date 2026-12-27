package com.damianp.triageflow.service;

import com.damianp.triageflow.api.dto.CreateTicketRequest;
import com.damianp.triageflow.api.dto.TicketResponse;
import com.damianp.triageflow.api.dto.TriageHistoryResponse;
import com.damianp.triageflow.domain.IdempotencyRecord;
import com.damianp.triageflow.domain.Priority;
import com.damianp.triageflow.domain.Ticket;
import com.damianp.triageflow.domain.TicketSource;
import com.damianp.triageflow.domain.TicketStatus;
import com.damianp.triageflow.domain.TriageHistory;
import com.damianp.triageflow.exception.IdempotencyConflictException;
import com.damianp.triageflow.exception.InvalidRequestException;
import com.damianp.triageflow.exception.InvalidStateException;
import com.damianp.triageflow.exception.NotFoundException;
import com.damianp.triageflow.messaging.TicketQueued;
import com.damianp.triageflow.observability.TriageMetrics;
import com.damianp.triageflow.repository.IdempotencyRecordRepository;
import com.damianp.triageflow.repository.TicketRepository;
import com.damianp.triageflow.repository.TriageHistoryRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class TicketService {

    public record CreateOutcome(int status, String body, boolean replayed) {
    }

    private final TicketRepository tickets;
    private final TriageHistoryRepository history;
    private final IdempotencyRecordRepository idempotencyRecords;
    private final RequestHasher hasher;
    private final ObjectMapper objectMapper;
    private final ApplicationEventPublisher events;
    private final TriageMetrics metrics;
    private final TransactionTemplate transactionTemplate;

    public TicketService(TicketRepository tickets,
                         TriageHistoryRepository history,
                         IdempotencyRecordRepository idempotencyRecords,
                         RequestHasher hasher,
                         ObjectMapper objectMapper,
                         ApplicationEventPublisher events,
                         TriageMetrics metrics,
                         PlatformTransactionManager transactionManager) {
        this.tickets = tickets;
        this.history = history;
        this.idempotencyRecords = idempotencyRecords;
        this.hasher = hasher;
        this.objectMapper = objectMapper;
        this.events = events;
        this.metrics = metrics;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public CreateOutcome create(String idempotencyKey, CreateTicketRequest request) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw new InvalidRequestException("Idempotency-Key header is required");
        }
        if (idempotencyKey.length() > 128) {
            throw new InvalidRequestException("Idempotency-Key must be at most 128 characters");
        }
        String hash = hasher.hash(request);
        Optional<IdempotencyRecord> existing = idempotencyRecords.findById(idempotencyKey);
        if (existing.isPresent()) {
            return replay(existing.get(), hash);
        }
        try {
            return transactionTemplate.execute(status -> createNew(idempotencyKey, hash, request));
        } catch (DataIntegrityViolationException ex) {
            // A concurrent request with the same key won the insert race. Return its stored response.
            IdempotencyRecord winner = idempotencyRecords.findById(idempotencyKey).orElseThrow(() -> ex);
            return replay(winner, hash);
        }
    }

    private CreateOutcome createNew(String idempotencyKey, String hash, CreateTicketRequest request) {
        Instant now = Instant.now();
        TicketSource source = request.source() == null ? TicketSource.TICKET : request.source();
        Ticket ticket = new Ticket(source, request.subject().trim(), request.body(), request.customerEmail(), now);
        ticket.markQueued(now);
        tickets.save(ticket);
        history.save(new TriageHistory(ticket.getId(), ticket.getRequestId(), ticket.getAttemptCount(), "RECEIVED",
                null, null, null, null, null, null, now));

        TicketResponse response = TicketResponse.from(ticket);
        String body = writeJson(response);
        idempotencyRecords.saveAndFlush(new IdempotencyRecord(idempotencyKey, hash, 202, body, ticket.getId(), now));

        events.publishEvent(new TicketQueued(ticket));
        metrics.ticketCreated(source.name());
        return new CreateOutcome(202, body, false);
    }

    private CreateOutcome replay(IdempotencyRecord record, String hash) {
        if (!record.matches(hash)) {
            throw new IdempotencyConflictException(
                    "Idempotency-Key '" + record.getIdempotencyKey() + "' was already used with a different payload");
        }
        metrics.idempotentReplay();
        return new CreateOutcome(record.getResponseStatus(), record.getResponseBody(), true);
    }

    @Transactional(readOnly = true)
    public TicketResponse get(UUID id) {
        return TicketResponse.from(find(id));
    }

    @Transactional(readOnly = true)
    public Page<Ticket> list(TicketStatus status, String category, Priority priority, Pageable pageable) {
        String normalizedCategory = category == null || category.isBlank() ? null : category.trim().toUpperCase();
        return tickets.search(status, normalizedCategory, priority, pageable);
    }

    @Transactional(readOnly = true)
    public List<TriageHistoryResponse> history(UUID id) {
        find(id);
        return history.findByTicketIdOrderByCreatedAtAsc(id).stream().map(TriageHistoryResponse::from).toList();
    }

    @Transactional
    public TicketResponse requeue(UUID id) {
        Ticket ticket = find(id);
        if (ticket.getStatus() == TicketStatus.RECEIVED) {
            throw new InvalidStateException("Ticket " + id + " has not been queued yet");
        }
        Instant now = Instant.now();
        ticket.requeue(now);
        tickets.save(ticket);
        history.save(new TriageHistory(ticket.getId(), ticket.getRequestId(), ticket.getAttemptCount(), "REQUEUED",
                null, null, null, null, null, null, now));
        events.publishEvent(new TicketQueued(ticket));
        metrics.requeued();
        return TicketResponse.from(ticket);
    }

    private Ticket find(UUID id) {
        return tickets.findById(id).orElseThrow(() -> new NotFoundException("Ticket " + id + " not found"));
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize response", ex);
        }
    }
}
