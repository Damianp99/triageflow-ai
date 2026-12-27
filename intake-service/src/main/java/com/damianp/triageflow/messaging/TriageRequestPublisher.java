package com.damianp.triageflow.messaging;

import com.damianp.triageflow.domain.Ticket;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Instant;
import java.util.concurrent.TimeUnit;

@Component
public class TriageRequestPublisher {

    private static final Logger log = LoggerFactory.getLogger(TriageRequestPublisher.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final PublishOutcomeRecorder outcomeRecorder;
    private final String requestsTopic;

    public TriageRequestPublisher(KafkaTemplate<String, String> kafkaTemplate,
                                  ObjectMapper objectMapper,
                                  PublishOutcomeRecorder outcomeRecorder,
                                  @Value("${triageflow.topics.requests}") String requestsTopic) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.outcomeRecorder = outcomeRecorder;
        this.requestsTopic = requestsTopic;
    }

    /**
     * Publishes only after the ticket transaction commits, so the worker never sees
     * a requestId that is not visible in the database yet.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onTicketQueued(TicketQueued event) {
        Ticket ticket = event.ticket();
        TriageRequestMessage message = new TriageRequestMessage(
                ticket.getRequestId(),
                ticket.getId(),
                ticket.getSource().name(),
                ticket.getSubject(),
                ticket.getBody(),
                ticket.getCustomerEmail(),
                ticket.getAttemptCount(),
                Instant.now()
        );
        try {
            String payload = objectMapper.writeValueAsString(message);
            kafkaTemplate.send(requestsTopic, ticket.getId().toString(), payload).get(10, TimeUnit.SECONDS);
            outcomeRecorder.recordPublished(ticket.getId(), ticket.getRequestId());
            log.info("Published triage request requestId={} ticketId={} attempt={}",
                    ticket.getRequestId(), ticket.getId(), ticket.getAttemptCount());
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize triage request", ex);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            log.warn("Failed to publish triage request requestId={} ticketId={}: {}",
                    ticket.getRequestId(), ticket.getId(), ex.getMessage());
            outcomeRecorder.recordPublishFailure(ticket.getId(), ticket.getRequestId(), ex.getMessage());
        }
    }
}
