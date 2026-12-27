package com.damianp.triageflow.api.dto;

import com.damianp.triageflow.domain.TriageHistory;
import com.fasterxml.jackson.annotation.JsonRawValue;

import java.time.Instant;
import java.util.UUID;

public record TriageHistoryResponse(
        UUID id,
        UUID requestId,
        int attempt,
        String outcome,
        String priority,
        String category,
        String engine,
        String summary,
        @JsonRawValue String extractedFields,
        String detail,
        Instant createdAt
) {

    public static TriageHistoryResponse from(TriageHistory history) {
        return new TriageHistoryResponse(
                history.getId(),
                history.getRequestId(),
                history.getAttempt(),
                history.getOutcome(),
                history.getPriority(),
                history.getCategory(),
                history.getEngine(),
                history.getSummary(),
                history.getExtractedFields(),
                history.getDetail(),
                history.getCreatedAt()
        );
    }
}
