package com.damianp.triageflow.domain;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class IdempotencyRecordTest {

    @Test
    void matchesOnlyTheStoredHash() {
        IdempotencyRecord record = new IdempotencyRecord("key-1", "abc", 202, "{}", UUID.randomUUID(), Instant.now());

        assertThat(record.matches("abc")).isTrue();
        assertThat(record.matches("abd")).isFalse();
    }
}
