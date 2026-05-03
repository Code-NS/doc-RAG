package com.rag.platform.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;
import java.util.UUID;

/**
 * Chunk row — one per piece of a document. Stores the text plus everything needed for hybrid
 * search (Postgres full-text via {@code tsv}) and provenance.
 *
 * The {@code tsv} column is a generated PostgreSQL {@code tsvector}; the actual DDL is created on
 * startup via {@link com.rag.platform.config.SchemaInitializer}.
 */
@Entity
@Table(name = "chunks", indexes = {
        @Index(name = "idx_chunk_doc", columnList = "document_id"),
        @Index(name = "idx_chunk_doc_idx", columnList = "document_id, chunk_index")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ChunkEntity {

    @Id
    @GeneratedValue
    private UUID id;

    @Column(name = "document_id", nullable = false)
    private UUID documentId;

    @Column(name = "chunk_index", nullable = false)
    private Integer chunkIndex;

    @Lob
    @Column(name = "chunk_text", columnDefinition = "TEXT", nullable = false)
    private String chunkText;

    @Column(name = "page_number")
    private Integer pageNumber;

    @Column(name = "section", length = 256)
    private String section;

    @Column(name = "heading", length = 512)
    private String heading;

    @Column(name = "token_count")
    private Integer tokenCount;

    @Column(name = "char_count")
    private Integer charCount;

    @Column(name = "language", length = 16)
    private String language;

    /**
     * Whether {@code chunks.embedding} (the pgvector column) has been populated for this row.
     * The column itself is not mapped by JPA — see {@link com.rag.platform.config.SchemaInitializer}
     * — so we use this boolean as the JPA-visible status flag.
     */
    @Column(name = "embedded")
    private Boolean embedded;

    /** Persisted normalized text used by BM25 keyword search. */
    @Lob
    @Column(name = "normalized_text", columnDefinition = "TEXT")
    private String normalizedText;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
