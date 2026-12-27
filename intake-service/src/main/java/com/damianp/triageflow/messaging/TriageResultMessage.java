package com.damianp.triageflow.messaging;

import com.fasterxml.jackson.databind.JsonNode;

import java.time.Instant;
import java.util.UUID;

public record TriageResultMessage(
        UUID requestId,
        UUID ticketId,
        String status,
        String priority,
        String category,
        String summary,
        JsonNode extractedFields,
        String engine,
        String error,
        Instant processedAt
) {
}
