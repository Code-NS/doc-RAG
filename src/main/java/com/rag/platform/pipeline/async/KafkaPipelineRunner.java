package com.rag.platform.pipeline.async;

import com.rag.platform.config.AppProperties;
import com.rag.platform.observability.CorrelationIdFilter;
import com.rag.platform.pipeline.DocumentIngestionService;
import com.rag.platform.pipeline.IngestionEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

/**
 * Kafka-backed runner. Selected when {@code rag.async.type=kafka}.
 *
 * Producer side ({@link #submit}): publishes an {@link IngestionEvent} keyed by document id.
 * Consumer side ({@link #onMessage}): runs ingestion in the listener thread; failures are logged
 * (Spring Kafka will retry per its default error handler — configurable in production).
 */
@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "rag.async", name = "type", havingValue = "kafka")
public class KafkaPipelineRunner implements PipelineRunner {

    private final KafkaTemplate<String, IngestionEvent> kafka;
    private final DocumentIngestionService ingestion;
    private final AppProperties props;

    @Override
    public void submit(IngestionEvent event) {
        String topic = props.getAsync().getKafka().getIngestTopic();
        kafka.send(topic, event.documentId().toString(), event)
                .whenComplete((res, ex) -> {
                    if (ex != null) log.error("Kafka publish failed: {}", ex.getMessage(), ex);
                    else log.info("Published ingestion event docId={} topic={}", event.documentId(), topic);
                });
    }

    @KafkaListener(topics = "${rag.async.kafka.ingest-topic}", containerFactory = "kafkaListenerContainerFactory")
    public void onMessage(IngestionEvent event) {
        String prev = MDC.get(CorrelationIdFilter.MDC_KEY);
        if (event.correlationId() != null) MDC.put(CorrelationIdFilter.MDC_KEY, event.correlationId());
        try {
            log.info("Consuming ingestion event docId={}", event.documentId());
            ingestion.ingest(event.documentId(), event.pipelineVersion());
        } catch (Throwable t) {
            log.error("Kafka consumer ingestion failed for {}: {}", event.documentId(), t.getMessage(), t);
            throw t;
        } finally {
            if (prev == null) MDC.remove(CorrelationIdFilter.MDC_KEY);
            else MDC.put(CorrelationIdFilter.MDC_KEY, prev);
        }
    }
}
