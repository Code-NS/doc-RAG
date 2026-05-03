package com.rag.platform.ranking;

import com.rag.platform.dto.SearchHit;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Cheap, deterministic re-ranker used as a fallback / when {@code rag.rerank.type=heuristic}.
 *
 * Combines the existing hybrid score with a fresh in-memory BM25 score over the candidate set
 * and a small bonus for chunks that contain query terms in the heading.
 */
@Component("heuristicReRanker")
public class HeuristicReRanker implements ReRanker {

    @Override
    public List<SearchHit> rerank(String query, List<SearchHit> hits, int topK) {
        if (hits == null || hits.isEmpty()) return List.of();
        List<String> texts = hits.stream().map(SearchHit::getText).toList();
        List<BM25Scorer.ScoredDoc> bm = BM25Scorer.score(query, texts);
        double maxBm = bm.stream().mapToDouble(BM25Scorer.ScoredDoc::score).max().orElse(0);

        List<SearchHit> out = new ArrayList<>(hits.size());
        for (BM25Scorer.ScoredDoc s : bm) {
            SearchHit h = hits.get(s.index());
            double bmNorm = maxBm > 0 ? s.score() / maxBm : 0.0;
            double headingBonus = 0;
            if (h.getHeading() != null && containsAnyTerm(h.getHeading(), query)) headingBonus = 0.05;
            double combined = 0.6 * h.getScore() + 0.35 * bmNorm + headingBonus;
            h.setScore(combined);
            out.add(h);
        }
        out.sort(Comparator.comparingDouble(SearchHit::getScore).reversed());
        return out.size() > topK ? out.subList(0, topK) : out;
    }

    private boolean containsAnyTerm(String haystack, String query) {
        if (haystack == null || query == null) return false;
        String h = haystack.toLowerCase();
        for (String term : query.toLowerCase().split("\\s+")) {
            if (term.length() < 3) continue;
            if (h.contains(term)) return true;
        }
        return false;
    }
}
