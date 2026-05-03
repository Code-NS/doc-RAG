package com.rag.platform.pipeline.async;

import com.rag.platform.pipeline.IngestionEvent;

/**
 * Strategy interface for executing the document ingestion pipeline asynchronously.
 *
 * Two implementations:
 *   - {@link ExecutorPipelineRunner}: in-process Spring task executor
 *   - {@link KafkaPipelineRunner}:    publishes an {@link IngestionEvent} to a topic for an external worker
 *
 * Selection is driven by {@code rag.async.type}.
 */
public interface PipelineRunner {
    void submit(IngestionEvent event);
}
