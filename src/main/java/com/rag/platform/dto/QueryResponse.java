package com.rag.platform.dto;

import lombok.Builder;

import java.util.List;

@Builder
public record QueryResponse(
        String answer,
        String rewrittenQuery,
        List<String> expandedQueries,
        List<Citation> citations,
        Metrics metrics,
        boolean cacheHit
) {
    @Builder
    public record Citation(String chunkId, String documentId, Integer page, String section, String snippet, double score) {}

    @Builder
    public record Metrics(long embeddingMs, long retrievalMs, long rerankMs, long llmMs, long totalMs,
                          int vectorHits, int keywordHits, int finalHits) {}
}
