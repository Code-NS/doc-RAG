package com.rag.platform.repository;

import com.rag.platform.entity.StructuredDataEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface StructuredDataRepository extends JpaRepository<StructuredDataEntity, UUID> {

    List<StructuredDataEntity> findByDocumentIdOrderByOrderIndexAsc(UUID documentId);

    void deleteByDocumentId(UUID documentId);

    /**
     * Vector-less retrieval: full-text rank over heading + body, optionally filtered by document and page.
     * Used by the V2 query path.
     */
    @Query(value = """
            SELECT s.id,
                   s.document_id,
                   s.page_number,
                   s.section_path,
                   s.heading,
                   s.body_text,
                   ts_rank_cd(
                       to_tsvector('english', coalesce(s.heading,'') || ' ' || s.body_text),
                       websearch_to_tsquery('english', :q)
                   ) AS score
            FROM structured_data s
            WHERE (:docId IS NULL OR s.document_id = :docId)
              AND (:page IS NULL OR s.page_number = :page)
              AND to_tsvector('english', coalesce(s.heading,'') || ' ' || s.body_text)
                  @@ websearch_to_tsquery('english', :q)
            ORDER BY score DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Object[]> structuredSearch(@Param("q") String q,
                                    @Param("docId") UUID docId,
                                    @Param("page") Integer page,
                                    @Param("limit") int limit);

    /**
     * Fallback fuzzy search using trigram similarity (pg_trgm).
     * Slower but more resilient to OCR typos.
     */
    @Query(value = """
            SELECT s.id,
                   s.document_id,
                   s.page_number,
                   s.section_path,
                   s.heading,
                   s.body_text,
                   similarity(coalesce(s.heading,'') || ' ' || s.body_text, :q) AS score
            FROM structured_data s
            WHERE (:docId IS NULL OR s.document_id = :docId)
              AND (:page IS NULL OR s.page_number = :page)
              AND (coalesce(s.heading,'') || ' ' || s.body_text) % :q
            ORDER BY score DESC
            LIMIT :limit
            """, nativeQuery = true)
    List<Object[]> fuzzySearch(@Param("q") String q,
                               @Param("docId") UUID docId,
                               @Param("page") Integer page,
                               @Param("limit") int limit);
}
