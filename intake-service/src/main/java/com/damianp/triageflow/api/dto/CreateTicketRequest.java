package com.damianp.triageflow.api.dto;

import com.damianp.triageflow.domain.TicketSource;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTicketRequest(
        TicketSource source,
        @NotBlank @Size(max = 255) String subject,
        @NotBlank @Size(max = 20000) String body,
        @Email @Size(max = 255) String customerEmail
) {
}
