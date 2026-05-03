package com.rag.platform.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Aggregate metrics per document (token usage, chunk count, durations).
 */
@Entity
@Table(name = "metadata")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MetadataEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "document_id", nullable = false, unique = true)
    private UUID documentId;

    @Column(name = "chunk_count")
    private Integer chunkCount;

    @Column(name = "total_tokens")
    private Long totalTokens;

    @Column(name = "embedding_tokens")
    private Long embeddingTokens;

    @Column(name = "ocr_ms")
    private Long ocrMs;

    @Column(name = "extraction_ms")
    private Long extractionMs;

    @Column(name = "chunking_ms")
    private Long chunkingMs;

    @Column(name = "embedding_ms")
    private Long embeddingMs;

    @Column(name = "indexing_ms")
    private Long indexingMs;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
