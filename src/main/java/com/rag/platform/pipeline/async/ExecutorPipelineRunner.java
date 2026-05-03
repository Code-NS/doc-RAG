package com.rag.platform.pipeline.async;

import com.rag.platform.observability.CorrelationIdFilter;
import com.rag.platform.pipeline.DocumentIngestionService;
import com.rag.platform.pipeline.IngestionEvent;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.concurrent.Executor;

/**
 * In-process executor-backed runner. Selected when {@code rag.async.type=executor}
 * (the default for development environments without Kafka).
 *
 * Pushes the correlation id into MDC for the lifetime of the background task so logs from the
 * pipeline correlate with the originating HTTP request.
 */
@Slf4j
@Component
@ConditionalOnProperty(prefix = "rag.async", name = "type", havingValue = "executor", matchIfMissing = true)
public class ExecutorPipelineRunner implements PipelineRunner {

    private final Executor executor;
    private final DocumentIngestionService ingestion;

    public ExecutorPipelineRunner(@Qualifier("ragTaskExecutor") Executor executor,
                                  DocumentIngestionService ingestion) {
        this.executor = executor;
        this.ingestion = ingestion;
    }

    @Override
    public void submit(IngestionEvent event) {
        executor.execute(() -> {
            String prev = MDC.get(CorrelationIdFilter.MDC_KEY);
            if (event.correlationId() != null) MDC.put(CorrelationIdFilter.MDC_KEY, event.correlationId());
            try {
                ingestion.ingest(event.documentId(), event.pipelineVersion());
            } catch (Throwable t) {
                log.error("Async ingestion failed for {}: {}", event.documentId(), t.getMessage(), t);
            } finally {
                if (prev == null) MDC.remove(CorrelationIdFilter.MDC_KEY);
                else MDC.put(CorrelationIdFilter.MDC_KEY, prev);
            }
        });
        log.info("Submitted ingestion to executor docId={} version={}", event.documentId(), event.pipelineVersion());
    }
}
