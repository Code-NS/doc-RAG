package com.rag.platform.retrieval;

import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.observability.MetricsRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hybrid retriever — weighted fusion of vector and keyword hits.
 *
 * Pipeline:
 *   1. Run vector + keyword retrievers in parallel-equivalent calls
 *   2. Min-max normalize each list's scores to [0,1]
 *   3. Combine with configured weights
 *   4. Deduplicate by chunk_id, keeping the max combined score
 *   5. Sort desc, return top-K
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HybridRetriever {

    private final VectorRetriever vector;
    private final KeywordRetriever keyword;
    private final AppProperties props;
    private final MetricsRecorder metrics;

    public Result retrieve(List<Float> queryVector, List<String> queries, UUID restrictDocId) {
        long t0 = System.currentTimeMillis();
        AppProperties.Retrieval r = props.getRetrieval();

        // vector search uses the embedding of the (possibly rewritten) primary query
        List<SearchHit> vHits = vector.search(queryVector, r.getVectorTopK(), restrictDocId);

        // keyword search runs once per query string and merges
        List<SearchHit> kHits = new ArrayList<>();
        for (String q : queries) {
            kHits.addAll(keyword.search(q, r.getKeywordTopK(), restrictDocId));
        }

        normalize(vHits);
        normalize(kHits);

        Map<UUID, SearchHit> merged = new LinkedHashMap<>();
        for (SearchHit h : vHits) {
            h.setScore(h.getScore() * r.getVectorWeight());
            merged.merge(h.getChunkId(), h, (a, b) -> a.getScore() >= b.getScore() ? a : b);
        }
        for (SearchHit h : kHits) {
            double weighted = h.getScore() * r.getKeywordWeight();
            SearchHit existing = merged.get(h.getChunkId());
            if (existing == null) {
                h.setScore(weighted);
                merged.put(h.getChunkId(), h);
            } else {
                // additive boost when a chunk appears in both retrievers — encourages co-agreement
                existing.setScore(existing.getScore() + weighted);
                existing.setSource("HYBRID");
            }
        }

        List<SearchHit> finalList = new ArrayList<>(merged.values());
        finalList.sort(Comparator.comparingDouble(SearchHit::getScore).reversed());
        if (finalList.size() > r.getFinalTopK() * 4) {
            finalList = finalList.subList(0, r.getFinalTopK() * 4);
        }
        metrics.recordRetrieval(System.currentTimeMillis() - t0);
        return new Result(finalList, vHits.size(), kHits.size());
    }

    private void normalize(List<SearchHit> hits) {
        if (hits.isEmpty()) return;
        double max = hits.stream().mapToDouble(SearchHit::getRawScore).max().orElse(0);
        double min = hits.stream().mapToDouble(SearchHit::getRawScore).min().orElse(0);
        double range = max - min;
        for (SearchHit h : hits) {
            if (range <= 1e-9) {
                h.setScore(max > 0 ? 1.0 : 0.0);
            } else {
                h.setScore((h.getRawScore() - min) / range);
            }
        }
    }

    public record Result(List<SearchHit> hits, int vectorCount, int keywordCount) {}
}
