package com.rag.platform.retrieval;

import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.service.embedding.VectorIndexService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Vector retrieval against pgvector on Postgres.
 *
 * Uses the cosine distance operator {@code <=>} (smaller is closer) and exposes a similarity
 * score {@code 1 - distance} normalized to [0, 1] so it can be compared with the keyword
 * retriever output by {@link HybridRetriever}.
 *
 * The {@code chunks.embedding} column is provisioned by
 * {@link com.rag.platform.config.SchemaInitializer}, indexed with HNSW for fast ANN search.
 *
 * Optionally scoped to a single document via {@code restrictDocId}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class VectorRetriever {

    private static final String SQL_ALL = """
            SELECT c.id,
                   c.document_id,
                   c.chunk_index,
                   c.chunk_text,
                   c.page_number,
                   c.section,
                   c.heading,
                   c.token_count,
                   1 - (c.embedding <=> CAST(? AS vector)) AS score
              FROM chunks c
             WHERE c.embedding IS NOT NULL
             ORDER BY c.embedding <=> CAST(? AS vector)
             LIMIT ?
            """;

    private static final String SQL_DOC = """
            SELECT c.id,
                   c.document_id,
                   c.chunk_index,
                   c.chunk_text,
                   c.page_number,
                   c.section,
                   c.heading,
                   c.token_count,
                   1 - (c.embedding <=> CAST(? AS vector)) AS score
              FROM chunks c
             WHERE c.embedding IS NOT NULL
               AND c.document_id = ?
             ORDER BY c.embedding <=> CAST(? AS vector)
             LIMIT ?
            """;

    private final JdbcTemplate jdbc;
    private final AppProperties props;

    public List<SearchHit> search(List<Float> queryVector, int topK, UUID restrictDocId) {
        if (queryVector == null || queryVector.isEmpty()) return List.of();
        String vec = VectorIndexService.formatVector(queryVector);

        List<Object[]> rows;
        if (restrictDocId == null) {
            rows = jdbc.query(SQL_ALL, this::mapRow, vec, vec, topK);
        } else {
            rows = jdbc.query(SQL_DOC, this::mapRow, vec, restrictDocId, vec, topK);
        }

        List<SearchHit> hits = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            UUID id        = (UUID) r[0];
            UUID docId     = (UUID) r[1];
            Integer idx    = (Integer) r[2];
            String text    = (String) r[3];
            Integer page   = (Integer) r[4];
            String section = (String) r[5];
            String heading = (String) r[6];
            double score   = ((Number) r[7]).doubleValue();
            hits.add(SearchHit.builder()
                    .chunkId(id)
                    .documentId(docId)
                    .chunkIndex(idx)
                    .text(text)
                    .pageNumber(page)
                    .section(section)
                    .heading(heading)
                    .rawScore(score)
                    .score(score)
                    .source("VECTOR")
                    .build());
        }
        return hits;
    }

    private Object[] mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new Object[]{
                rs.getObject(1, UUID.class),
                rs.getObject(2, UUID.class),
                (Integer) rs.getObject(3),
                rs.getString(4),
                (Integer) rs.getObject(5),
                rs.getString(6),
                rs.getString(7),
                // index 8 in select is token_count (skipped)
                rs.getDouble(9)
        };
    }
}
