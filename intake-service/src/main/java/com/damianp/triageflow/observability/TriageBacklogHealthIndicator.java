package com.damianp.triageflow.observability;

import com.damianp.triageflow.domain.TicketStatus;
import com.damianp.triageflow.repository.TicketRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;

@Component("triageBacklog")
public class TriageBacklogHealthIndicator implements HealthIndicator {

    private final TicketRepository tickets;
    private final long pendingThreshold;

    public TriageBacklogHealthIndicator(TicketRepository tickets,
                                        @Value("${triageflow.backlog.pending-threshold:500}") long pendingThreshold) {
        this.tickets = tickets;
        this.pendingThreshold = pendingThreshold;
    }

    @Override
    public Health health() {
        try {
            long pending = tickets.countByStatus(TicketStatus.QUEUED);
            long failed = tickets.countByStatus(TicketStatus.FAILED);
            long stalePending = tickets.countByStatusAndUpdatedAtBefore(
                    TicketStatus.QUEUED, Instant.now().minus(Duration.ofMinutes(10)));
            Health.Builder builder = pending > pendingThreshold ? Health.down() : Health.up();
            return builder
                    .withDetail("pending", pending)
                    .withDetail("pendingOlderThan10Minutes", stalePending)
                    .withDetail("failed", failed)
                    .withDetail("pendingThreshold", pendingThreshold)
                    .build();
        } catch (RuntimeException ex) {
            return Health.down(ex).build();
        }
    }
}
