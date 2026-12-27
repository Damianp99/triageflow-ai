package com.damianp.triageflow.messaging;

import com.damianp.triageflow.domain.Ticket;

public record TicketQueued(Ticket ticket) {
}
