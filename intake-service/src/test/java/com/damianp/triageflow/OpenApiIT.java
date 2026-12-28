package com.damianp.triageflow;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.kafka.test.context.EmbeddedKafka;
import org.springframework.test.context.TestPropertySource;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@EmbeddedKafka(partitions = 1, topics = {"triage.requests", "triage.results"})
@TestPropertySource(properties = "spring.kafka.bootstrap-servers=${spring.embedded.kafka.brokers}")
class OpenApiIT {

    @Autowired
    private TestRestTemplate rest;

    @Test
    void exposesOpenApiSpecificationWithTicketEndpoints() {
        ResponseEntity<String> response = rest.getForEntity("/v3/api-docs", String.class);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).contains("\"title\":\"Triageflow Intake API\"");
        assertThat(response.getBody()).contains("\"/api/v1/tickets\"");
        assertThat(response.getBody()).contains("\"/api/v1/tickets/{id}/requeue\"");
    }

    @Test
    void exposesSwaggerUi() {
        ResponseEntity<String> response = rest.getForEntity("/swagger-ui.html", String.class);

        assertThat(response.getStatusCode().is2xxSuccessful() || response.getStatusCode().is3xxRedirection()).isTrue();
    }
}
