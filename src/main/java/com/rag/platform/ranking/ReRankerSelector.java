package com.rag.platform.ranking;

import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.observability.MetricsRecorder;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Routes re-rank calls to the implementation chosen by {@code rag.rerank.type}.
 * If re-rank is disabled altogether the input list is returned unchanged (truncated to topK).
 */
@Slf4j
@Component
public class ReRankerSelector {

    private final AppProperties props;
    private final ReRanker llm;
    private final ReRanker heuristic;
    private final MetricsRecorder metrics;

    public ReRankerSelector(AppProperties props,
                            @Qualifier("llmReRanker") ReRanker llm,
                            @Qualifier("heuristicReRanker") ReRanker heuristic,
                            MetricsRecorder metrics) {
        this.props = props;
        this.llm = llm;
        this.heuristic = heuristic;
        this.metrics = metrics;
    }

    public List<SearchHit> rerank(String query, List<SearchHit> hits) {
        AppProperties.Rerank r = props.getRerank();
        if (!r.isEnabled() || hits == null || hits.isEmpty()) {
            return hits == null ? List.of() : (hits.size() > r.getTopK() ? hits.subList(0, r.getTopK()) : hits);
        }
        long t0 = System.currentTimeMillis();
        try {
            return switch (r.getType().toLowerCase()) {
                case "llm" -> llm.rerank(query, hits, r.getTopK());
                default -> heuristic.rerank(query, hits, r.getTopK());
            };
        } finally {
            metrics.recordRerank(System.currentTimeMillis() - t0);
        }
    }
}
