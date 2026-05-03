package com.rag.platform.repository;

import com.rag.platform.entity.ChunkEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ChunkRepository extends JpaRepository<ChunkEntity, UUID> {

    List<ChunkEntity> findByDocumentIdOrderByChunkIndexAsc(UUID documentId);

    void deleteByDocumentId(UUID documentId);

    long countByDocumentId(UUID documentId);

    /**
     * BM25-like full-text scoring against Postgres tsvector. The {@code chunk_text_tsv} column is a
     * generated tsvector column created in {@link com.rag.platform.config.SchemaInitializer}.
     *
     * Uses Postgres {@code ts_rank_cd} which approximates BM25 ordering well; cheaper than custom BM25
     * because Postgres maintains a GIN index over the tsvector.
     */
    @Query(value = """
            SELECT c.id            AS id,
                   c.document_id   AS document_id,
                   c.chunk_index   AS chunk_index,
                   c.chunk_text    AS chunk_text,
                   c.page_number   AS page_number,
                   c.section       AS section,
                   c.heading       AS heading,
                   c.token_count   AS token_count,
                   ts_rank_cd(chunk_text_tsv, plainto_tsquery('simple', :q)) AS score
            FROM chunks c
            WHERE chunk_text_tsv @@ plainto_tsquery('simple', :q)
            ORDER BY score DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Object[]> keywordSearch(@Param("q") String q, @Param("limit") int limit);

    /** Same as {@link #keywordSearch} but scoped to a single document — useful when filtering hits to a
     * specific upload (e.g. user clicked through from a document detail page). */
    @Query(value = """
            SELECT c.id            AS id,
                   c.document_id   AS document_id,
                   c.chunk_index   AS chunk_index,
                   c.chunk_text    AS chunk_text,
                   c.page_number   AS page_number,
                   c.section       AS section,
                   c.heading       AS heading,
                   c.token_count   AS token_count,
                   ts_rank_cd(chunk_text_tsv, plainto_tsquery('simple', :q)) AS score
            FROM chunks c
            WHERE c.document_id = :docId
              AND chunk_text_tsv @@ plainto_tsquery('simple', :q)
            ORDER BY score DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Object[]> keywordSearchInDocument(@Param("q") String q,
                                           @Param("docId") UUID docId,
                                           @Param("limit") int limit);
}
