package com.damianp.triageflow.service;

import com.damianp.triageflow.api.dto.CreateTicketRequest;
import com.damianp.triageflow.domain.TicketSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RequestHasherTest {

    private final RequestHasher hasher = new RequestHasher(new ObjectMapper());

    @Test
    void samePayloadProducesSameHash() {
        CreateTicketRequest a = new CreateTicketRequest(TicketSource.TICKET, "Refund", "Order 12", null);
        CreateTicketRequest b = new CreateTicketRequest(TicketSource.TICKET, "Refund", "Order 12", null);

        assertThat(hasher.hash(a)).isEqualTo(hasher.hash(b)).hasSize(64);
    }

    @Test
    void differentPayloadProducesDifferentHash() {
        CreateTicketRequest a = new CreateTicketRequest(TicketSource.TICKET, "Refund", "Order 12", null);
        CreateTicketRequest b = new CreateTicketRequest(TicketSource.TICKET, "Refund", "Order 13", null);

        assertThat(hasher.hash(a)).isNotEqualTo(hasher.hash(b));
    }
}
