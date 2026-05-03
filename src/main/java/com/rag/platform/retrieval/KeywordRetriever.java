package com.rag.platform.retrieval;

import com.rag.platform.dto.SearchHit;
import com.rag.platform.repository.ChunkRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * BM25-like keyword retriever powered by Postgres full-text search ({@code ts_rank_cd}). Optionally
 * scoped to a single document.
 *
 * Returned scores are raw {@code ts_rank_cd} values; the {@link HybridRetriever} normalizes them
 * before merging with vector hits.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KeywordRetriever {

    private final ChunkRepository chunkRepo;

    public List<SearchHit> search(String query, int topK, UUID restrictDocId) {
        if (query == null || query.isBlank()) return List.of();
        String q = query.trim();
        List<Object[]> rows = restrictDocId == null
                ? chunkRepo.keywordSearch(q, topK)
                : chunkRepo.keywordSearchInDocument(q, restrictDocId, topK);
        List<SearchHit> hits = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            UUID id          = (UUID) r[0];
            UUID docId       = (UUID) r[1];
            Integer idx      = (Integer) r[2];
            String text      = (String) r[3];
            Integer page     = (Integer) r[4];
            String section   = (String) r[5];
            String heading   = (String) r[6];
            double score     = ((Number) r[8]).doubleValue();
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
                    .source("KEYWORD")
                    .build());
        }
        return hits;
    }
}
