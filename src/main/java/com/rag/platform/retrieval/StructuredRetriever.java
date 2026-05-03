package com.rag.platform.retrieval;

import com.rag.platform.dto.SearchHit;
import com.rag.platform.repository.StructuredDataRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * V2 (vector-less) retriever. Pure SQL over the {@code structured_data} table with optional
 * document_id and page_number filters.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StructuredRetriever {

    private final StructuredDataRepository repo;

    public List<SearchHit> search(String query, UUID documentId, Integer page, int topK) {
        if (query == null || query.isBlank()) return List.of();
        
        // 1. Try Full-Text Search (FTS) first
        List<Object[]> rows = repo.structuredSearch(query.trim(), documentId, page, topK);
        
        // 2. Fallback to Fuzzy Trigram search if FTS yielded nothing
        if (rows.isEmpty()) {
            log.info("FTS yielded 0 hits for '{}', trying fuzzy fallback", query);
            rows = repo.fuzzySearch(query.trim(), documentId, page, topK);
        }

        List<SearchHit> hits = mapRows(rows);
        normalize(hits);
        return hits;
    }

    private List<SearchHit> mapRows(List<Object[]> rows) {
        List<SearchHit> hits = new ArrayList<>(rows.size());
        for (Object[] r : rows) {
            UUID id = (UUID) r[0];
            UUID docId = (UUID) r[1];
            Integer pageNum = (Integer) r[2];
            String section = (String) r[3];
            String heading = (String) r[4];
            String body = (String) r[5];
            double score = ((Number) r[6]).doubleValue();
            hits.add(SearchHit.builder()
                    .chunkId(id)
                    .documentId(docId)
                    .pageNumber(pageNum)
                    .section(section)
                    .heading(heading)
                    .text(body)
                    .rawScore(score)
                    .score(score)
                    .source("STRUCTURED")
                    .build());
        }
        return hits;
    }

    private void normalize(List<SearchHit> hits) {
        if (hits.isEmpty()) return;
        double max = hits.stream().mapToDouble(SearchHit::getRawScore).max().orElse(0);
        double min = hits.stream().mapToDouble(SearchHit::getRawScore).min().orElse(0);
        double range = max - min;
        for (SearchHit h : hits) {
            h.setScore(range <= 1e-9 ? (max > 0 ? 1.0 : 0.0) : (h.getRawScore() - min) / range);
        }
    }
}
