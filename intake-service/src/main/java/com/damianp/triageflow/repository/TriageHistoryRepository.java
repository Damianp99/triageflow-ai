package com.damianp.triageflow.repository;

import com.damianp.triageflow.domain.TriageHistory;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface TriageHistoryRepository extends JpaRepository<TriageHistory, UUID> {

    List<TriageHistory> findByTicketIdOrderByCreatedAtAsc(UUID ticketId);

    boolean existsByRequestIdAndOutcome(UUID requestId, String outcome);
}
