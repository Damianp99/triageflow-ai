package com.damianp.triageflow;

import com.damianp.triageflow.domain.TicketStatus;
import com.damianp.triageflow.repository.TicketRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.Consumer;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.core.DefaultKafkaConsumerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.test.EmbeddedKafkaBroker;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.kafka.test.utils.KafkaTestUtils;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EmbeddedKafka(partitions = 3, topics = {
        "triage.requests", "triage.results", "triage.requests.dlt", "triage.results.dlt",
        "triage.results.retry-0", "triage.results.retry-1", "triage.results.retry-2"
})
@TestPropertySource(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
class TriageFlowIT {

    @Autowired
    private TestRestTemplate rest;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private KafkaTemplate<String, String> kafkaTemplate;

    @Autowired
    private EmbeddedKafkaBroker broker;

    @Autowired
    private TicketRepository tickets;

    private Consumer<String, String> requestsConsumer;

    @BeforeEach
    void subscribeToRequests() {
        Map<String, Object> props = KafkaTestUtils.consumerProps("it-" + UUID.randomUUID(), "true", broker);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        requestsConsumer = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(), new StringDeserializer())
                .createConsumer();
        broker.consumeFromAllEmbeddedTopics(requestsConsumer);
    }

    @AfterEach
    void closeConsumer() {
        requestsConsumer.close();
    }

    @Test
    void createTicketPublishesRequestAndAppliesResult() throws Exception {
        String key = "it-" + UUID.randomUUID();
        ResponseEntity<String> created = post(key,
                "{\"source\":\"TICKET\",\"subject\":\"Charged twice\",\"body\":\"Invoice INV-2041 was charged twice\",\"customerEmail\":\"maria@example.com\"}");

        assertThat(created.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode body = objectMapper.readTree(created.getBody());
        UUID ticketId = UUID.fromString(body.get("id").asText());
        String requestId = body.get("requestId").asText();
        assertThat(body.get("status").asText()).isEqualTo("QUEUED");

        JsonNode request = awaitRequest(requestId);
        assertThat(request.get("ticketId").asText()).isEqualTo(ticketId.toString());
        assertThat(request.get("subject").asText()).isEqualTo("Charged twice");
        assertThat(request.get("attempt").asInt()).isEqualTo(1);

        kafkaTemplate.send("triage.results", ticketId.toString(), """
                {"requestId":"%s","ticketId":"%s","status":"TRIAGED","priority":"HIGH","category":"BILLING",
                 "summary":"Duplicate charge on invoice INV-2041","extractedFields":{"invoiceNumber":"INV-2041"},
                 "engine":"rules"}
                """.formatted(requestId, ticketId)).get();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            JsonNode ticket = getTicket(ticketId);
            assertThat(ticket.get("status").asText()).isEqualTo("TRIAGED");
            assertThat(ticket.get("priority").asText()).isEqualTo("HIGH");
            assertThat(ticket.get("category").asText()).isEqualTo("BILLING");
            assertThat(ticket.get("extractedFields").get("invoiceNumber").asText()).isEqualTo("INV-2041");
        });

        ResponseEntity<String> history = rest.getForEntity("/api/v1/tickets/" + ticketId + "/history", String.class);
        assertThat(history.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(history.getBody()).contains("RECEIVED").contains("TRIAGED");
    }

    @Test
    void repeatedIdempotencyKeyReplaysStoredResponse() throws Exception {
        String key = "it-" + UUID.randomUUID();
        String payload = "{\"subject\":\"Login issue\",\"body\":\"Cannot log in\"}";

        ResponseEntity<String> first = post(key, payload);
        ResponseEntity<String> second = post(key, payload);

        assertThat(first.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        assertThat(second.getHeaders().getFirst("Idempotent-Replayed")).isEqualTo("true");
        assertThat(objectMapper.readTree(second.getBody()).get("id"))
                .isEqualTo(objectMapper.readTree(first.getBody()).get("id"));
    }

    @Test
    void reusedIdempotencyKeyWithDifferentPayloadReturnsConflict() throws Exception {
        String key = "it-" + UUID.randomUUID();
        post(key, "{\"subject\":\"A\",\"body\":\"first\"}");

        ResponseEntity<String> conflict = post(key, "{\"subject\":\"A\",\"body\":\"second\"}");

        assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(conflict.getHeaders().getContentType()).isNotNull();
        assertThat(conflict.getHeaders().getContentType().toString()).contains("application/problem+json");
        assertThat(conflict.getBody()).contains("idempotency-conflict");
    }

    @Test
    void missingIdempotencyKeyAndInvalidBodyReturnProblemDetails() {
        ResponseEntity<String> missing = post(null, "{\"subject\":\"A\",\"body\":\"b\"}");
        assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(missing.getBody()).contains("Idempotency-Key");

        ResponseEntity<String> invalid = post("it-" + UUID.randomUUID(), "{\"subject\":\"\",\"body\":\"b\"}");
        assertThat(invalid.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(invalid.getBody()).contains("validation").contains("subject");
    }

    @Test
    void unknownTicketReturnsNotFoundProblem() {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/tickets/" + UUID.randomUUID(), String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(response.getBody()).contains("not-found");
    }

    @Test
    void requeuePublishesNewAttemptAndIgnoresStaleResult() throws Exception {
        String key = "it-" + UUID.randomUUID();
        JsonNode created = objectMapper.readTree(post(key, "{\"subject\":\"App crash\",\"body\":\"Crash on upload\"}").getBody());
        UUID ticketId = UUID.fromString(created.get("id").asText());
        String firstRequest = created.get("requestId").asText();
        awaitRequest(firstRequest);

        ResponseEntity<String> requeued = rest.postForEntity("/api/v1/tickets/" + ticketId + "/requeue", null, String.class);
        assertThat(requeued.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
        JsonNode requeuedBody = objectMapper.readTree(requeued.getBody());
        String secondRequest = requeuedBody.get("requestId").asText();
        assertThat(secondRequest).isNotEqualTo(firstRequest);
        assertThat(requeuedBody.get("attemptCount").asInt()).isEqualTo(2);
        JsonNode secondMessage = awaitRequest(secondRequest);
        assertThat(secondMessage.get("attempt").asInt()).isEqualTo(2);

        kafkaTemplate.send("triage.results", ticketId.toString(), """
                {"requestId":"%s","ticketId":"%s","status":"TRIAGED","priority":"LOW","category":"GENERAL","engine":"rules"}
                """.formatted(firstRequest, ticketId)).get();
        kafkaTemplate.send("triage.results", ticketId.toString(), """
                {"requestId":"%s","ticketId":"%s","status":"TRIAGED","priority":"URGENT","category":"TECHNICAL","engine":"llm"}
                """.formatted(secondRequest, ticketId)).get();

        await().atMost(Duration.ofSeconds(20)).untilAsserted(() -> {
            JsonNode ticket = getTicket(ticketId);
            assertThat(ticket.get("status").asText()).isEqualTo("TRIAGED");
            assertThat(ticket.get("priority").asText()).isEqualTo("URGENT");
            assertThat(ticket.get("category").asText()).isEqualTo("TECHNICAL");
        });
    }

    @Test
    void malformedResultIsRoutedToDeadLetterTopic() throws Exception {
        Map<String, Object> props = KafkaTestUtils.consumerProps("dlt-" + UUID.randomUUID(), "true", broker);
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        try (Consumer<String, String> dlt = new DefaultKafkaConsumerFactory<>(props, new StringDeserializer(),
                new StringDeserializer()).createConsumer()) {
            broker.consumeFromAnEmbeddedTopic(dlt, "triage.results.dlt");
            kafkaTemplate.send("triage.results", "poison", "this is not json").get();

            ConsumerRecord<String, String> record = KafkaTestUtils.getSingleRecord(dlt, "triage.results.dlt",
                    Duration.ofSeconds(30));
            assertThat(record.value()).isEqualTo("this is not json");
        }
    }

    @Test
    void listFiltersByStatusAndHealthReportsBacklog() throws Exception {
        post("it-" + UUID.randomUUID(), "{\"subject\":\"Filter\",\"body\":\"filter me\"}");

        ResponseEntity<String> list = rest.getForEntity("/api/v1/tickets?status=QUEUED&size=50", String.class);
        assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(objectMapper.readTree(list.getBody()).get("content").isArray()).isTrue();

        ResponseEntity<String> badFilter = rest.getForEntity("/api/v1/tickets?status=NOPE", String.class);
        assertThat(badFilter.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

        ResponseEntity<String> health = rest.getForEntity("/actuator/health", String.class);
        assertThat(health.getBody()).contains("triageBacklog").contains("pending");
        assertThat(tickets.countByStatus(TicketStatus.QUEUED)).isGreaterThanOrEqualTo(0);
    }

    private ResponseEntity<String> post(String idempotencyKey, String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        if (idempotencyKey != null) {
            headers.set("Idempotency-Key", idempotencyKey);
        }
        return rest.exchange("/api/v1/tickets", HttpMethod.POST, new HttpEntity<>(json, headers), String.class);
    }

    private JsonNode getTicket(UUID id) throws Exception {
        ResponseEntity<String> response = rest.getForEntity("/api/v1/tickets/" + id, String.class);
        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        return objectMapper.readTree(response.getBody());
    }

    private JsonNode awaitRequest(String requestId) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            ConsumerRecords<String, String> records = requestsConsumer.poll(Duration.ofMillis(500));
            for (ConsumerRecord<String, String> record : records) {
                if (!"triage.requests".equals(record.topic())) {
                    continue;
                }
                JsonNode node = objectMapper.readTree(record.value());
                if (requestId.equals(node.path("requestId").asText())) {
                    return node;
                }
            }
        }
        throw new AssertionError("No triage request found for requestId " + requestId);
    }
}
