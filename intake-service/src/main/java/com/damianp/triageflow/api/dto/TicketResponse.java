package com.damianp.triageflow.api.dto;

import com.damianp.triageflow.domain.Priority;
import com.damianp.triageflow.domain.Ticket;
import com.damianp.triageflow.domain.TicketSource;
import com.damianp.triageflow.domain.TicketStatus;
import com.fasterxml.jackson.annotation.JsonRawValue;

import java.time.Instant;
import java.util.UUID;

public record TicketResponse(
        UUID id,
        UUID requestId,
        TicketSource source,
        String subject,
        String body,
        String customerEmail,
        TicketStatus status,
        Priority priority,
        String category,
        String engine,
        String summary,
        @JsonRawValue String extractedFields,
        int attemptCount,
        String lastError,
        Instant createdAt,
        Instant updatedAt
) {

    public static TicketResponse from(Ticket ticket) {
        return new TicketResponse(
                ticket.getId(),
                ticket.getRequestId(),
                ticket.getSource(),
                ticket.getSubject(),
                ticket.getBody(),
                ticket.getCustomerEmail(),
                ticket.getStatus(),
                ticket.getPriority(),
                ticket.getCategory(),
                ticket.getEngine(),
                ticket.getSummary(),
                ticket.getExtractedFields(),
                ticket.getAttemptCount(),
                ticket.getLastError(),
                ticket.getCreatedAt(),
                ticket.getUpdatedAt()
        );
    }
}
