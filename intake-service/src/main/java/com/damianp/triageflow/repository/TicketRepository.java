package com.damianp.triageflow.repository;

import com.damianp.triageflow.domain.Priority;
import com.damianp.triageflow.domain.Ticket;
import com.damianp.triageflow.domain.TicketStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface TicketRepository extends JpaRepository<Ticket, UUID> {

    Optional<Ticket> findByRequestId(UUID requestId);

    @Query("""
            select t from Ticket t
            where (:status is null or t.status = :status)
              and (:category is null or t.category = :category)
              and (:priority is null or t.priority = :priority)
            """)
    Page<Ticket> search(@Param("status") TicketStatus status,
                        @Param("category") String category,
                        @Param("priority") Priority priority,
                        Pageable pageable);

    long countByStatus(TicketStatus status);

    long countByStatusAndUpdatedAtBefore(TicketStatus status, Instant threshold);
}
