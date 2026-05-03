package com.rag.platform.observability;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

/**
 * Thin facade over Micrometer for the standardized RAG metric names.
 * Keeps timer/counter names consistent across layers.
 */
@Component
@RequiredArgsConstructor
public class MetricsRecorder {

    private final MeterRegistry registry;

    public void recordOcr(long ms) {
        registry.timer("rag.ocr").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordExtraction(long ms, String method) {
        Timer.builder("rag.extraction").tag("method", method).register(registry).record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordChunking(long ms) {
        registry.timer("rag.chunking").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordEmbedding(long ms) {
        registry.timer("rag.embedding").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordIndexing(long ms) {
        registry.timer("rag.indexing").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordRetrieval(long ms) {
        registry.timer("rag.retrieval").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordRerank(long ms) {
        registry.timer("rag.rerank").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordLlm(long ms) {
        registry.timer("rag.llm").record(ms, TimeUnit.MILLISECONDS);
    }

    public void recordQuery(long ms, boolean cacheHit) {
        Timer.builder("rag.query").tag("cache", String.valueOf(cacheHit)).register(registry)
                .record(Duration.ofMillis(ms));
    }

    public void incrementCounter(String name, String... tags) {
        registry.counter(name, tags).increment();
    }
}
