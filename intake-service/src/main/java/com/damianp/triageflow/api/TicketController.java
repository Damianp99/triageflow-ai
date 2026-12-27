package com.damianp.triageflow.api;

import com.damianp.triageflow.api.dto.CreateTicketRequest;
import com.damianp.triageflow.api.dto.PageResponse;
import com.damianp.triageflow.api.dto.TicketResponse;
import com.damianp.triageflow.api.dto.TriageHistoryResponse;
import com.damianp.triageflow.domain.Priority;
import com.damianp.triageflow.domain.TicketStatus;
import com.damianp.triageflow.service.TicketService;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tickets")
public class TicketController {

    private final TicketService ticketService;

    public TicketController(TicketService ticketService) {
        this.ticketService = ticketService;
    }

    @PostMapping
    public ResponseEntity<String> create(@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                         @Valid @RequestBody CreateTicketRequest request) {
        TicketService.CreateOutcome outcome = ticketService.create(idempotencyKey, request);
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(outcome.status())
                .contentType(MediaType.APPLICATION_JSON);
        if (outcome.replayed()) {
            builder.header("Idempotent-Replayed", "true");
        }
        return builder.body(outcome.body());
    }

    @GetMapping("/{id}")
    public TicketResponse get(@PathVariable UUID id) {
        return ticketService.get(id);
    }

    @GetMapping
    public PageResponse<TicketResponse> list(@RequestParam(required = false) TicketStatus status,
                                             @RequestParam(required = false) String category,
                                             @RequestParam(required = false) Priority priority,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        int safeSize = Math.max(1, Math.min(size, 100));
        PageRequest pageable = PageRequest.of(Math.max(page, 0), safeSize, Sort.by(Sort.Direction.DESC, "createdAt"));
        return PageResponse.from(ticketService.list(status, category, priority, pageable), TicketResponse::from);
    }

    @GetMapping("/{id}/history")
    public List<TriageHistoryResponse> history(@PathVariable UUID id) {
        return ticketService.history(id);
    }

    @PostMapping("/{id}/requeue")
    public ResponseEntity<TicketResponse> requeue(@PathVariable UUID id) {
        TicketResponse response = ticketService.requeue(id);
        return ResponseEntity.status(HttpStatus.ACCEPTED)
                .location(URI.create("/api/v1/tickets/" + id))
                .body(response);
    }
}
