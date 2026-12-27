package com.damianp.triageflow.messaging;

import com.damianp.triageflow.service.TriageResultService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.DltHandler;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.annotation.RetryableTopic;
import org.springframework.kafka.retrytopic.DltStrategy;
import org.springframework.kafka.retrytopic.TopicSuffixingStrategy;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.retry.annotation.Backoff;
import org.springframework.stereotype.Component;

@Component
public class TriageResultConsumer {

    private static final Logger log = LoggerFactory.getLogger(TriageResultConsumer.class);

    private final ObjectMapper objectMapper;
    private final TriageResultService resultService;

    public TriageResultConsumer(ObjectMapper objectMapper, TriageResultService resultService) {
        this.objectMapper = objectMapper;
        this.resultService = resultService;
    }

    @RetryableTopic(
            attempts = "4",
            backoff = @Backoff(delay = 500, multiplier = 2.0, maxDelay = 5000),
            retryTopicSuffix = ".retry",
            dltTopicSuffix = ".dlt",
            topicSuffixingStrategy = TopicSuffixingStrategy.SUFFIX_WITH_INDEX_VALUE,
            dltStrategy = DltStrategy.FAIL_ON_ERROR,
            autoCreateTopics = "true",
            exclude = InvalidResultException.class
    )
    @KafkaListener(topics = "${triageflow.topics.results}", groupId = "${spring.kafka.consumer.group-id}")
    public void onResult(String payload) {
        TriageResultMessage result = parse(payload);
        resultService.apply(result);
    }

    @DltHandler
    public void onDeadLetter(ConsumerRecord<String, String> record,
                             @Header(name = KafkaHeaders.EXCEPTION_MESSAGE, required = false) String error) {
        log.warn("Triage result moved to DLT topic={} partition={} offset={} reason={}",
                record.topic(), record.partition(), record.offset(), error);
        resultService.markDeadLettered(record.value(), error == null ? "retries exhausted" : error);
    }

    private TriageResultMessage parse(String payload) {
        TriageResultMessage result;
        try {
            result = objectMapper.readValue(payload, TriageResultMessage.class);
        } catch (Exception ex) {
            throw new InvalidResultException("Triage result is not valid JSON: " + ex.getMessage());
        }
        if (result.requestId() == null || result.ticketId() == null) {
            throw new InvalidResultException("Triage result must contain requestId and ticketId");
        }
        return result;
    }
}
