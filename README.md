# triageflow-ai

[![CI](https://github.com/Damianp99/triageflow-ai/actions/workflows/ci.yml/badge.svg)](https://github.com/Damianp99/triageflow-ai/actions/workflows/ci.yml)

An asynchronous triage pipeline for support tickets and incoming documents. A Java intake service
accepts tickets over REST, stores them in PostgreSQL and publishes triage requests to Kafka. A Python
worker picks up each request, classifies urgency and category, extracts structured fields, and
publishes the result back to Kafka, where the intake service updates the ticket.

The worker calls an OpenAI-compatible LLM endpoint when an API key is configured. When no key is set,
or the LLM times out or returns an error, it falls back to a deterministic keyword and regex rule
engine, so the pipeline keeps working without any external dependency.

## Architecture

```mermaid
flowchart LR
    Client[Client] -->|POST /api/v1/tickets + Idempotency-Key| Intake[intake-service<br/>Spring Boot 3.5]
    Intake -->|Store ticket and idempotency record| PG[(PostgreSQL)]
    Intake -.->|After DB commit| Requests[[Kafka: triage.requests]]
    Requests --> Worker[worker<br/>FastAPI + aiokafka]
    Worker -->|LLM if configured| LLM[OpenAI-compatible LLM]
    Worker -->|Fallback| Rules[Rule engine]
    Worker -->|Result| Results[[Kafka: triage.results]]
    Worker -->|Poison request| ReqDLT[[Kafka: triage.requests.dlt]]
    Results --> Intake
    Intake -->|Update ticket and history| PG
    Intake -->|Exhausted retries or malformed result| ResDLT[[Kafka: triage.results.dlt]]
```

See [ARCHITECTURE.md](ARCHITECTURE.md) for the flow, failure handling and design choices.

## Features

- Ticket and document intake with a required Idempotency-Key header: same key and payload replays the stored response, same key with a different payload returns 409
- Triage requests published to `triage.requests` only after the ticket transaction commits
- Python worker with idempotent processing by requestId: a redelivered request republishes the stored result
- LLM classification through any OpenAI-compatible chat completions API (`LLM_API_URL`, `LLM_API_KEY`, `LLM_MODEL`)
- Deterministic rule engine fallback based on keywords and regular expressions
- Results consumed from `triage.results` with retry topics and a dead-letter topic `triage.results.dlt`
- Poison messages on `triage.requests` routed by the worker to `triage.requests.dlt` with the failure reason in a header
- Stale results from older attempts are recorded in the history and ignored
- Manual requeue that starts a new attempt with a fresh requestId
- Triage history per ticket
- RFC 9457 problem details for every API error
- Micrometer metrics and a backlog health indicator for pending tickets
- Synchronous preview endpoint on the worker for testing classification without Kafka
- OpenAPI 3 specification and interactive Swagger UI for the intake service

## Tech stack

Intake service: Java 21, Spring Boot 3.5 (Web, Data JPA, Validation, Actuator), Spring Kafka with retry topics, PostgreSQL 16, Flyway, Micrometer with Prometheus, JUnit 5, AssertJ, EmbeddedKafka, H2, Awaitility, JaCoCo.

Worker: Python 3.12, FastAPI, Pydantic 2, httpx, aiokafka, pytest, pytest-asyncio.

Infrastructure: Apache Kafka 3.8 (KRaft), Docker Compose, GitHub Actions.

## Repository layout

    intake-service/   Spring Boot intake and orchestrator
    worker/           FastAPI and Kafka worker
    docker-compose.yml

## Running locally

Requirements: JDK 21, Maven 3.9, Python 3.12, Docker.

Full stack with Docker Compose:

    docker compose up --build

The intake service listens on http://localhost:8082 and the worker on http://localhost:8000.

To enable the LLM, export the key before starting the stack:

    export LLM_API_KEY=your-key
    export LLM_MODEL=gpt-4o-mini
    docker compose up --build

Without Docker, start PostgreSQL and Kafka with the compose file and run each service by hand:

    docker compose up -d postgres kafka
    cd intake-service && mvn spring-boot:run
    cd worker && pip install -r requirements.txt && uvicorn app.main:app --port 8000

## Tests

    cd intake-service && mvn test      # unit tests
    cd intake-service && mvn verify    # unit and integration tests (EmbeddedKafka and H2, no Docker needed)
    cd worker && pip install -r requirements-dev.txt && ruff check . && pytest

The worker tests never call the network or need an LLM key: the LLM client is exercised with httpx mock transports.

## Quickstart with curl

Create a ticket:

    curl -s -X POST localhost:8082/api/v1/tickets \
      -H 'Content-Type: application/json' \
      -H 'Idempotency-Key: ticket-2041' \
      -d '{"source":"TICKET","subject":"Charged twice","body":"Invoice INV-2041 was charged twice for 49.90 EUR","customerEmail":"maria@example.com"}'

Repeat the same call with the same key to get the stored response (header `Idempotent-Replayed: true`).

Read the ticket once the worker has processed it:

    curl -s localhost:8082/api/v1/tickets/{ticketId}

List and filter tickets:

    curl -s 'localhost:8082/api/v1/tickets?status=TRIAGED&category=BILLING&priority=HIGH'
    curl -s 'localhost:8082/api/v1/tickets?status=FAILED'

Read the triage history of a ticket:

    curl -s localhost:8082/api/v1/tickets/{ticketId}/history

Requeue a ticket for a new triage attempt:

    curl -s -X POST localhost:8082/api/v1/tickets/{ticketId}/requeue

Preview classification on the worker without Kafka:

    curl -s -X POST localhost:8000/api/v1/triage/preview \
      -H 'Content-Type: application/json' \
      -d '{"subject":"Production down","body":"Urgent: the API returns error 503"}'

OpenAPI specification and Swagger UI of the intake service:

    curl -s localhost:8082/v3/api-docs
    # Swagger UI: http://localhost:8082/swagger-ui.html

Health and metrics:

    curl -s localhost:8082/actuator/health
    curl -s localhost:8082/actuator/prometheus
    curl -s localhost:8000/health

## API

| Method | Path | Description |
|---|---|---|
| POST | /api/v1/tickets | Create a ticket (requires Idempotency-Key), returns 202 |
| GET | /api/v1/tickets/{id} | Get a ticket with its triage outcome |
| GET | /api/v1/tickets | List tickets, filters: status, category, priority, page, size |
| GET | /api/v1/tickets/{id}/history | Triage history of a ticket |
| POST | /api/v1/tickets/{id}/requeue | Start a new triage attempt |
| GET | /v3/api-docs | OpenAPI 3 specification of the intake service |
| GET | /swagger-ui.html | Swagger UI of the intake service |
| POST | /api/v1/triage/preview (worker, port 8000) | Classify a subject and body synchronously |
| GET | /health (worker, port 8000) | Worker status, consumer state and counters |

Ticket statuses: RECEIVED, QUEUED, TRIAGED, FAILED. Priorities: LOW, MEDIUM, HIGH, URGENT. Categories: BILLING, TECHNICAL, ACCOUNT, SHIPPING, GENERAL.

## Message formats

Request on `triage.requests`:

    {
      "requestId": "6f1c...",
      "ticketId": "0b9e...",
      "source": "TICKET",
      "subject": "Charged twice",
      "body": "Invoice INV-2041 was charged twice",
      "customerEmail": "maria@example.com",
      "attempt": 1,
      "requestedAt": "2026-12-27T13:20:00Z"
    }

Result on `triage.results`:

    {
      "requestId": "6f1c...",
      "ticketId": "0b9e...",
      "status": "TRIAGED",
      "priority": "HIGH",
      "category": "BILLING",
      "summary": "Charged twice: Invoice INV-2041 was charged twice",
      "extractedFields": {"invoiceNumber": "INV-2041", "amount": "49.90"},
      "engine": "rules",
      "processedAt": "2026-12-27T13:20:01Z"
    }

See [ARCHITECTURE.md](ARCHITECTURE.md) for the flow, failure handling and design choices.

## License

This project is licensed under the [MIT License](LICENSE).
