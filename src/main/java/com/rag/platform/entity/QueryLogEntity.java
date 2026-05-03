package com.rag.platform.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "query_logs", indexes = {
        @Index(name = "idx_querylog_created", columnList = "created_at")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class QueryLogEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "pipeline_version", length = 8)
    private String pipelineVersion;

    @Lob
    @Column(name = "raw_query", columnDefinition = "TEXT", nullable = false)
    private String rawQuery;

    @Lob
    @Column(name = "rewritten_query", columnDefinition = "TEXT")
    private String rewrittenQuery;

    @Lob
    @Column(name = "answer", columnDefinition = "TEXT")
    private String answer;

    @Column(name = "vector_hits")
    private Integer vectorHits;

    @Column(name = "keyword_hits")
    private Integer keywordHits;

    @Column(name = "final_hits")
    private Integer finalHits;

    @Column(name = "embedding_ms")
    private Long embeddingMs;

    @Column(name = "retrieval_ms")
    private Long retrievalMs;

    @Column(name = "rerank_ms")
    private Long rerankMs;

    @Column(name = "llm_ms")
    private Long llmMs;

    @Column(name = "total_ms")
    private Long totalMs;

    @Column(name = "cache_hit")
    private Boolean cacheHit;

    @Column(name = "error", length = 2048)
    private String error;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
