# Architecture

## Components

- **intake-service** (Java 21, Spring Boot 3.5): REST API, PostgreSQL persistence, Kafka producer for requests, Kafka consumer for results, retry and dead-letter handling, metrics.
- **worker** (Python, FastAPI): Kafka consumer for requests, LLM client with rule engine fallback, Kafka producer for results and dead letters, small HTTP API for health and preview.
- **PostgreSQL**: tickets, triage history, idempotency records.
- **Kafka**: `triage.requests`, `triage.results`, `triage.requests.dlt`, `triage.results.dlt`, plus the retry topics created by Spring Kafka for results.

## Flow

1. A client calls `POST /api/v1/tickets` with an `Idempotency-Key`. The service stores the ticket with status QUEUED, writes a RECEIVED history entry and stores the idempotency record in the same transaction.
2. After the commit, the service publishes a request to `triage.requests`, keyed by ticketId so all attempts of a ticket stay ordered in one partition. If publishing fails, the ticket moves to FAILED with the error, and it can be requeued.
3. The worker consumes the request. Invalid JSON or schema errors go to `triage.requests.dlt` with an `x-dlt-reason` header, and the offset is committed so a poison message never blocks the partition.
4. For a valid request the worker checks its requestId cache. If the request was already processed, it republishes the stored result. Otherwise it calls the LLM when `LLM_API_KEY` is set, and uses the rule engine when the key is missing or the LLM fails.
5. The worker publishes the result to `triage.results`.
6. The intake service consumes the result. If the requestId matches the ticket's current attempt, it stores priority, category, engine, summary and extracted fields, sets TRIAGED and appends a history entry. A result with status FAILED sets the ticket to FAILED.
7. Results that cannot be applied after retries, and malformed results, go to `triage.results.dlt`. The dead-letter handler records the event in the history and marks the ticket FAILED if it is still waiting for that attempt.

## Idempotency

**Intake API.** The `idempotency_records` table uses the key as primary key and stores a SHA-256 hash of the request and the serialized response. A repeated key with the same hash returns the stored response with status 202 and the header `Idempotent-Replayed: true`. A repeated key with a different hash returns 409 as a problem detail. If two identical requests race past the first lookup, the primary key rejects the second insert, its transaction rolls back, and the service reloads the committed record.

**Worker.** The worker keeps a bounded in-memory LRU of results by requestId. Kafka delivers at least once, so a redelivered request republishes the stored result instead of calling the LLM again. The cache is lost on restart; in that case the request is processed again and the intake service treats the second result for an already TRIAGED ticket as a duplicate.

**Results.** Each attempt has its own requestId. A requeue generates a new requestId, so a late result from the previous attempt no longer matches and is stored as STALE in the history without changing the ticket.

## Retry and dead letters

The results consumer uses Spring Kafka `@RetryableTopic` with 4 attempts and exponential backoff (500 ms, multiplier 2, capped at 5 s). Retry topics are named `triage.results.retry-0` and so on. Malformed results raise `InvalidResultException`, which is excluded from retries and goes straight to `triage.results.dlt`. A result for a ticket that does not exist is retried, because it can arrive before the ticket is visible, and ends in the dead-letter topic if it keeps failing.

On the worker side, offsets are committed only after the result or dead-letter record is acknowledged by the broker. If publishing fails, the loop reconnects and the message is delivered again.

## Observability

- `/actuator/health` includes `triageBacklog` with the number of QUEUED tickets, QUEUED tickets older than 10 minutes, and FAILED tickets. The indicator reports DOWN when pending tickets exceed `triageflow.backlog.pending-threshold`.
- Micrometer counters: `triageflow.tickets.created`, `triageflow.requests.published`, `triageflow.requests.publish.failures`, `triageflow.results.applied`, `triageflow.results.stale`, `triageflow.results.failed`, `triageflow.results.dead.lettered`, `triageflow.tickets.requeued`, `triageflow.idempotency.replays`.
- The worker `/health` reports consumer state, whether the LLM is enabled, and processed, duplicate and dead-lettered counters.

## Design choices

- **Publish after commit instead of an outbox.** The request is sent in an after-commit callback, so the worker never sees a requestId that is not committed. The remaining gap is a crash between commit and publish, which leaves the ticket QUEUED; the backlog health indicator exposes old QUEUED tickets and the requeue endpoint resends them. A transactional outbox would close that gap and is the natural next step if the pipeline needs stronger guarantees.
- **Rules as the default engine.** The rule engine is deterministic, fast and testable, and it keeps the demo usable without paid API access. The LLM improves classification on free text when configured.
- **EmbeddedKafka and H2 in tests.** Integration tests run without Docker, which keeps them fast locally and in CI. The schema uses types supported by both PostgreSQL and H2 in PostgreSQL mode.
