package com.rag.platform.pipeline;

import com.rag.platform.entity.PipelineVersion;

import java.io.Serializable;
import java.util.UUID;

/**
 * Message sent over Kafka or to the executor pool to trigger document processing.
 *
 * The minimum payload is the document id; everything else is reloaded from Postgres at the
 * start of the run, so the message size is constant regardless of file size.
 */
public record IngestionEvent(
        UUID documentId,
        PipelineVersion pipelineVersion,
        String correlationId
) implements Serializable {}
