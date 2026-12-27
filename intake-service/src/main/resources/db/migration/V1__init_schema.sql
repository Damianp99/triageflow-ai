CREATE TABLE tickets (
    id UUID PRIMARY KEY,
    request_id UUID NOT NULL,
    source VARCHAR(32) NOT NULL,
    subject VARCHAR(255) NOT NULL,
    body TEXT NOT NULL,
    customer_email VARCHAR(255),
    status VARCHAR(32) NOT NULL,
    priority VARCHAR(32),
    category VARCHAR(64),
    engine VARCHAR(32),
    summary TEXT,
    extracted_fields TEXT,
    attempt_count INTEGER NOT NULL DEFAULT 1,
    last_error VARCHAR(512),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0
);

CREATE INDEX idx_tickets_status ON tickets (status);
CREATE INDEX idx_tickets_category ON tickets (category);
CREATE INDEX idx_tickets_priority ON tickets (priority);
CREATE UNIQUE INDEX idx_tickets_request_id ON tickets (request_id);

CREATE TABLE triage_history (
    id UUID PRIMARY KEY,
    ticket_id UUID NOT NULL REFERENCES tickets (id),
    request_id UUID NOT NULL,
    attempt INTEGER NOT NULL,
    outcome VARCHAR(32) NOT NULL,
    priority VARCHAR(32),
    category VARCHAR(64),
    engine VARCHAR(32),
    summary TEXT,
    extracted_fields TEXT,
    detail VARCHAR(512),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE INDEX idx_triage_history_ticket ON triage_history (ticket_id, created_at);

CREATE TABLE idempotency_records (
    idempotency_key VARCHAR(128) PRIMARY KEY,
    request_hash VARCHAR(64) NOT NULL,
    response_status INTEGER NOT NULL,
    response_body TEXT NOT NULL,
    ticket_id UUID,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
