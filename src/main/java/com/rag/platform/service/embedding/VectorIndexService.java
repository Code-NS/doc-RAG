package com.rag.platform.service.embedding;

import com.rag.platform.entity.ChunkEntity;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.repository.ChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Persists chunk embeddings into the {@code chunks.embedding} pgvector column on Postgres.
 *
 * Uses batched parameterized {@code UPDATE chunks SET embedding = CAST(? AS vector), embedded = true
 * WHERE id = ?} statements via JdbcTemplate. Vectors are formatted as the canonical pgvector
 * literal — {@code "[v1,v2,...,vN]"} — and cast on the server side.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class VectorIndexService {

    private static final int UPSERT_BATCH = 200;

    private static final String UPDATE_SQL = """
            UPDATE chunks
               SET embedding = CAST(? AS vector),
                   embedded  = true
             WHERE id = ?
            """;

    private final JdbcTemplate jdbc;
    private final ChunkRepository chunkRepo;
    private final MetricsRecorder metrics;

    @Transactional
    public void indexChunks(UUID documentId, List<ChunkEntity> chunks, List<List<Float>> vectors) {
        if (chunks.size() != vectors.size()) {
            throw new IllegalArgumentException("chunks and vectors size mismatch: "
                    + chunks.size() + " vs " + vectors.size());
        }
        long t0 = System.currentTimeMillis();

        List<Object[]> args = new ArrayList<>(chunks.size());
        List<ChunkEntity> mutated = new ArrayList<>(chunks.size());
        for (int i = 0; i < chunks.size(); i++) {
            List<Float> v = vectors.get(i);
            if (v == null || v.isEmpty()) continue;
            ChunkEntity ch = chunks.get(i);
            args.add(new Object[]{ formatVector(v), ch.getId() });
            ch.setEmbedded(true);
            mutated.add(ch);
        }

        for (int from = 0; from < args.size(); from += UPSERT_BATCH) {
            int to = Math.min(from + UPSERT_BATCH, args.size());
            jdbc.batchUpdate(UPDATE_SQL, args.subList(from, to));
        }

        if (!mutated.isEmpty()) chunkRepo.saveAll(mutated);
        metrics.recordIndexing(System.currentTimeMillis() - t0);
        log.debug("Indexed {} embeddings for documentId={}", args.size(), documentId);
    }

    /**
     * Removes all embeddings for a document. Called by the cross-cutting delete API.
     * (Note: when chunks themselves are dropped the embedding column goes with them; this is
     * here for cases where the caller wants to keep the chunks but drop their vectors.)
     */
    public void clearDocument(UUID documentId) {
        jdbc.update("UPDATE chunks SET embedding = NULL, embedded = false WHERE document_id = ?", documentId);
    }

    /** Format a List&lt;Float&gt; into the pgvector text literal {@code "[v1,v2,...]"}. */
    public static String formatVector(List<Float> v) {
        StringBuilder sb = new StringBuilder(v.size() * 8 + 2);
        sb.append('[');
        for (int i = 0; i < v.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(v.get(i));
        }
        sb.append(']');
        return sb.toString();
    }
}
