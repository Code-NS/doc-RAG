package com.rag.platform.service.embedding;

import com.rag.platform.client.HuggingFaceClient;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.service.cache.CacheService;
import com.rag.platform.util.TokenCounter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Generates and caches embeddings.
 *
 * Caches per-text vectors keyed by SHA-256(text) so repeat queries (or repeat chunks across
 * documents) skip the HF round-trip. Also exposes token-usage counters used by the metadata
 * tracker.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmbeddingService {

    private static final int DEFAULT_BATCH = 16;

    private final HuggingFaceClient hf;
    private final CacheService cache;
    private final MetricsRecorder metrics;

    private final AtomicLong totalTokens = new AtomicLong();
    private final AtomicLong totalCalls = new AtomicLong();

    public List<Float> embedOne(String text) {
        if (text == null || text.isBlank()) return List.of();
        List<List<Float>> v = embedAll(List.of(text));
        return v.isEmpty() ? List.of() : v.get(0);
    }

    public List<List<Float>> embedAll(List<String> texts) {
        if (texts == null || texts.isEmpty()) return List.of();
        long t0 = System.currentTimeMillis();

        List<List<Float>> out = new ArrayList<>(texts.size());
        List<Integer> missingIdx = new ArrayList<>();
        List<String> missingTexts = new ArrayList<>();

        for (int i = 0; i < texts.size(); i++) {
            String t = texts.get(i);
            String key = "emb:" + sha256(t);
            @SuppressWarnings("unchecked")
            List<Float> cached = cache.get(key, List.class);
            if (cached != null && !cached.isEmpty()) {
                out.add(toFloatList(cached));
            } else {
                out.add(null);
                missingIdx.add(i);
                missingTexts.add(t);
            }
        }

        for (int from = 0; from < missingTexts.size(); from += DEFAULT_BATCH) {
            int to = Math.min(from + DEFAULT_BATCH, missingTexts.size());
            List<String> batch = missingTexts.subList(from, to);
            List<List<Float>> vectors = hf.embed(batch);
            if (vectors.size() != batch.size()) {
                throw new IllegalStateException("HF returned " + vectors.size() + " vectors for " + batch.size() + " inputs");
            }
            for (int i = 0; i < batch.size(); i++) {
                int globalIdx = missingIdx.get(from + i);
                List<Float> v = vectors.get(i);
                out.set(globalIdx, v);
                cache.put("emb:" + sha256(batch.get(i)), v);
                totalTokens.addAndGet(TokenCounter.estimate(batch.get(i)));
            }
        }
        totalCalls.incrementAndGet();
        metrics.recordEmbedding(System.currentTimeMillis() - t0);
        return out;
    }

    public long getTotalEmbeddingTokens() { return totalTokens.get(); }

    @SuppressWarnings("unchecked")
    private static List<Float> toFloatList(List<?> list) {
        if (list.isEmpty()) return List.of();
        Object first = list.get(0);
        if (first instanceof Float) return (List<Float>) list;
        List<Float> out = new ArrayList<>(list.size());
        for (Object o : list) {
            if (o instanceof Number n) out.add(n.floatValue());
        }
        return out;
    }

    private String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
