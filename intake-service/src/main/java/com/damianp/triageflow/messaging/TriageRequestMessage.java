package com.damianp.triageflow.messaging;

import java.time.Instant;
import java.util.UUID;

public record TriageRequestMessage(
        UUID requestId,
        UUID ticketId,
        String source,
        String subject,
        String body,
        String customerEmail,
        int attempt,
        Instant requestedAt
) {
}
