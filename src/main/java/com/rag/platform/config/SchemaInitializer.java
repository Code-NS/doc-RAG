package com.rag.platform.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Idempotently augments the JPA-generated schema with PostgreSQL-specific objects that JPA
 * cannot express:
 * <ul>
 *     <li>{@code pgvector} extension + {@code chunks.embedding vector(N)} column + ANN index
 *         (HNSW with the configured operator class, defaults to cosine)</li>
 *     <li>{@code pg_trgm} extension + GIN trigram indexes for fuzzy keyword matching</li>
 *     <li>generated {@code tsvector} column on {@code chunks} for BM25-style FTS + GIN index</li>
 * </ul>
 *
 * Errors are logged but never throw — keeps the boot path resilient against environments where
 * the user lacks DDL privileges (e.g. Supabase shared roles, read-replica testing).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SchemaInitializer {

    private final JdbcTemplate jdbc;
    private final AppProperties props;

    @EventListener(ApplicationReadyEvent.class)
    public void init() {
        // 1. Extensions
        runSafe("CREATE EXTENSION IF NOT EXISTS vector");
        runSafe("CREATE EXTENSION IF NOT EXISTS pg_trgm");

        // 2. tsvector for BM25-like FTS (must exist before chunks queries hit it)
        runSafe("""
                ALTER TABLE chunks
                ADD COLUMN IF NOT EXISTS chunk_text_tsv tsvector
                GENERATED ALWAYS AS (
                    to_tsvector('english',
                        coalesce(heading,'') || ' ' ||
                        coalesce(section,'') || ' ' ||
                        chunk_text)
                ) STORED
                """);
        runSafe("CREATE INDEX IF NOT EXISTS idx_chunks_tsv ON chunks USING GIN (chunk_text_tsv)");
        runSafe("CREATE INDEX IF NOT EXISTS idx_chunks_text_trgm " +
                "ON chunks USING GIN (chunk_text gin_trgm_ops)");
        runSafe("CREATE INDEX IF NOT EXISTS idx_structured_body_trgm " +
                "ON structured_data USING GIN (body_text gin_trgm_ops)");

        // 3. pgvector embedding column on chunks (not mapped by JPA)
        AppProperties.PgVector pg = props.getPgvector();
        runSafe("ALTER TABLE chunks ADD COLUMN IF NOT EXISTS embedding vector(" + pg.getDims() + ")");

        // 4. ANN index — HNSW (preferred) or IVFFlat
        String opClass = switch (pg.getDistance().toLowerCase()) {
            case "l2"     -> "vector_l2_ops";
            case "inner"  -> "vector_ip_ops";
            default       -> "vector_cosine_ops";
        };

        if ("ivfflat".equalsIgnoreCase(pg.getIndexType())) {
            runSafe("CREATE INDEX IF NOT EXISTS idx_chunks_embedding_ivf " +
                    "ON chunks USING ivfflat (embedding " + opClass + ") " +
                    "WITH (lists = " + pg.getIvfflatLists() + ")");
        } else {
            runSafe("CREATE INDEX IF NOT EXISTS idx_chunks_embedding_hnsw " +
                    "ON chunks USING hnsw (embedding " + opClass + ") " +
                    "WITH (m = " + pg.getHnswM() + ", ef_construction = " + pg.getHnswEfConstruction() + ")");
        }

        // 5. Fix stale enum check constraints (Lifecycle addition)
        // Hibernate generates 'documents_status_check' which might not include DRAFT/REVIEW/APPROVED
        runSafe("ALTER TABLE documents DROP CONSTRAINT IF EXISTS documents_status_check");
    }

    private void runSafe(String sql) {
        try {
            jdbc.execute(sql);
        } catch (Exception e) {
            log.warn("Schema init step failed (non-fatal): {} -> {}", sql.split("\n")[0], e.getMessage());
        }
    }
}
