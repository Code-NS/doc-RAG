package com.rag.platform.ranking;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.platform.client.GroqClient;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.dto.groq.GroqChatRequest;
import com.rag.platform.dto.groq.GroqChatResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * LLM-based re-ranker. Asks Groq to score each candidate from 0-10 with respect to the user query.
 * If the LLM fails or returns malformed JSON, falls back to {@link HeuristicReRanker} so callers
 * never get a degraded response.
 */
@Slf4j
@Component("llmReRanker")
@RequiredArgsConstructor
public class LlmReRanker implements ReRanker {

    private static final int MAX_PER_BATCH = 12;          // Groq input length safety
    private static final int MAX_TEXT_CHARS = 800;        // truncate long chunks for re-rank prompt

    private static final String SYSTEM = """
            You are a relevance grader. For each candidate passage, output a JSON object
            { "scores": [{"id": <int>, "score": <0-10 number>}, ...] }.
            Score 10 = directly answers the query, 5 = partially relevant, 0 = unrelated.
            Reply with ONLY JSON. No prose, no markdown.
            """;

    private final GroqClient groq;
    private final ObjectMapper mapper;
    private final HeuristicReRanker fallback;

    @Override
    public List<SearchHit> rerank(String query, List<SearchHit> hits, int topK) {
        if (hits == null || hits.isEmpty()) return List.of();
        try {
            Map<Integer, Double> scoreById = new HashMap<>();
            int batches = (int) Math.ceil(hits.size() / (double) MAX_PER_BATCH);
            for (int b = 0; b < batches; b++) {
                int from = b * MAX_PER_BATCH;
                int to = Math.min(from + MAX_PER_BATCH, hits.size());
                StringBuilder sb = new StringBuilder();
                sb.append("Query: ").append(query).append("\n\nCandidates:\n");
                for (int i = from; i < to; i++) {
                    SearchHit h = hits.get(i);
                    String body = h.getText() == null ? "" : h.getText();
                    if (body.length() > MAX_TEXT_CHARS) body = body.substring(0, MAX_TEXT_CHARS) + "...";
                    sb.append("- id=").append(i).append(": ").append(body.replace('\n', ' ')).append('\n');
                }
                GroqChatResponse resp = groq.complete(List.of(
                        GroqChatRequest.Message.builder().role("system").content(SYSTEM).build(),
                        GroqChatRequest.Message.builder().role("user").content(sb.toString()).build()
                ), 0.0, 512);
                String content = resp != null && resp.choices() != null && !resp.choices().isEmpty()
                        ? resp.choices().get(0).message().content() : null;
                if (content == null) continue;
                JsonNode node = mapper.readTree(stripCodeFence(content));
                if (node.has("scores")) {
                    for (JsonNode s : node.get("scores")) {
                        int id = s.path("id").asInt(-1);
                        double sc = s.path("score").asDouble(-1);
                        if (id >= 0 && sc >= 0) scoreById.put(id, sc);
                    }
                }
            }
            if (scoreById.isEmpty()) return fallback.rerank(query, hits, topK);

            List<SearchHit> result = new ArrayList<>(hits.size());
            for (int i = 0; i < hits.size(); i++) {
                SearchHit h = hits.get(i);
                Double s = scoreById.get(i);
                if (s == null) continue;
                h.setScore(s / 10.0);
                result.add(h);
            }
            result.sort(Comparator.comparingDouble(SearchHit::getScore).reversed());
            return result.size() > topK ? result.subList(0, topK) : result;
        } catch (Exception e) {
            log.warn("LLM re-rank failed, falling back to heuristic: {}", e.getMessage());
            return fallback.rerank(query, hits, topK);
        }
    }

    private String stripCodeFence(String s) {
        if (s == null) return "{}";
        String t = s.trim();
        if (t.startsWith("```")) {
            int firstNl = t.indexOf('\n');
            if (firstNl > 0) t = t.substring(firstNl + 1);
            if (t.endsWith("```")) t = t.substring(0, t.length() - 3);
        }
        return t.trim();
    }
}
