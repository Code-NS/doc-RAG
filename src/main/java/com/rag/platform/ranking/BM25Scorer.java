package com.rag.platform.ranking;

import com.rag.platform.util.TextNormalizer;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * In-memory BM25 scorer used as a re-ranking heuristic over an arbitrary candidate set.
 *
 * Useful when:
 *   - the candidate set comes from vector retrieval and we want a cheap lexical re-rank
 *   - we need a quick keyword score over the LLM's expanded queries
 */
public final class BM25Scorer {

    private static final double K1 = 1.5;
    private static final double B = 0.75;

    public record ScoredDoc(int index, double score) {}

    public static List<ScoredDoc> score(String query, List<String> documents) {
        if (documents == null || documents.isEmpty()) return List.of();
        List<String> qTerms = TextNormalizer.tokens(query);
        if (qTerms.isEmpty()) return List.of();
        int N = documents.size();

        // pre-tokenize, compute lengths
        List<List<String>> tokenized = new ArrayList<>(N);
        int[] dl = new int[N];
        long total = 0;
        for (int i = 0; i < N; i++) {
            List<String> tokens = TextNormalizer.tokens(documents.get(i));
            tokenized.add(tokens);
            dl[i] = tokens.size();
            total += dl[i];
        }
        double avgdl = N == 0 ? 0 : (double) total / N;

        // doc-frequency per term
        Map<String, Integer> df = new HashMap<>();
        for (List<String> tokens : tokenized) {
            for (String t : new java.util.HashSet<>(tokens)) df.merge(t, 1, Integer::sum);
        }

        List<ScoredDoc> out = new ArrayList<>(N);
        for (int i = 0; i < N; i++) {
            List<String> tokens = tokenized.get(i);
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokens) tf.merge(t, 1, Integer::sum);
            double s = 0;
            for (String q : qTerms) {
                int n = df.getOrDefault(q, 0);
                if (n == 0) continue;
                double idf = Math.log(1 + (N - n + 0.5) / (n + 0.5));
                int f = tf.getOrDefault(q, 0);
                if (f == 0) continue;
                double norm = (1 - B) + B * (avgdl == 0 ? 0 : dl[i] / avgdl);
                s += idf * ((f * (K1 + 1)) / (f + K1 * norm));
            }
            out.add(new ScoredDoc(i, s));
        }
        return out;
    }
}
