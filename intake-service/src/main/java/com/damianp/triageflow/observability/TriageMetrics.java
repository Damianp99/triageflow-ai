package com.damianp.triageflow.observability;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.stereotype.Component;

@Component
public class TriageMetrics {

    private final MeterRegistry registry;
    private final Counter ticketsCreated;
    private final Counter requestsPublished;
    private final Counter publishFailures;
    private final Counter resultsApplied;
    private final Counter resultsStale;
    private final Counter resultsFailed;
    private final Counter resultsDeadLettered;
    private final Counter requeues;
    private final Counter idempotentReplays;

    public TriageMetrics(MeterRegistry registry) {
        this.registry = registry;
        this.ticketsCreated = Counter.builder("triageflow.tickets.created")
                .description("Tickets accepted by the intake API")
                .register(registry);
        this.requestsPublished = Counter.builder("triageflow.requests.published")
                .description("Triage requests published to triage.requests")
                .register(registry);
        this.publishFailures = Counter.builder("triageflow.requests.publish.failures")
                .description("Triage requests that could not be published to Kafka")
                .register(registry);
        this.resultsApplied = Counter.builder("triageflow.results.applied")
                .description("Triage results applied to tickets")
                .register(registry);
        this.resultsStale = Counter.builder("triageflow.results.stale")
                .description("Triage results ignored because they belong to an older attempt or a duplicate")
                .register(registry);
        this.resultsFailed = Counter.builder("triageflow.results.failed")
                .description("Triage results reporting a worker failure")
                .register(registry);
        this.resultsDeadLettered = Counter.builder("triageflow.results.dead.lettered")
                .description("Triage results routed to triage.results.dlt")
                .register(registry);
        this.requeues = Counter.builder("triageflow.tickets.requeued")
                .description("Manual requeue requests")
                .register(registry);
        this.idempotentReplays = Counter.builder("triageflow.idempotency.replays")
                .description("Create requests answered from a stored idempotent response")
                .register(registry);
    }

    public void ticketCreated(String source) {
        ticketsCreated.increment();
        registry.counter("triageflow.tickets.created.by.source", "source", source).increment();
    }

    public void requestPublished() {
        requestsPublished.increment();
    }

    public void publishFailed() {
        publishFailures.increment();
    }

    public void resultApplied(String engine) {
        resultsApplied.increment();
        registry.counter("triageflow.results.applied.by.engine", "engine", engine == null ? "unknown" : engine)
                .increment();
    }

    public void resultStale() {
        resultsStale.increment();
    }

    public void resultFailed() {
        resultsFailed.increment();
    }

    public void resultDeadLettered() {
        resultsDeadLettered.increment();
    }

    public void requeued() {
        requeues.increment();
    }

    public void idempotentReplay() {
        idempotentReplays.increment();
    }
}
