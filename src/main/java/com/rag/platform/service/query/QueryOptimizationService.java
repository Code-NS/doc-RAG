package com.rag.platform.service.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.platform.client.GroqClient;
import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.groq.GroqChatRequest;
import com.rag.platform.dto.groq.GroqChatResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Query optimization layer.
 *
 * Three steps, each individually toggleable:
 *  - <b>Rewrite</b>:   ask the LLM to produce a single, fully self-contained search query
 *  - <b>Expand</b>:    add a small set of synonym / related-term variants
 *  - <b>Multi-query</b>: produce N diverse query variants for retrieval-time fan-out
 *
 * The LLM is asked to return strict JSON; we parse defensively and always return at least the
 * raw query as a fallback.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class QueryOptimizationService {

    private static final String SYSTEM = """
            You are a query optimizer for a retrieval system.
            ALWAYS reply in strict JSON matching this schema:
            {
              "rewritten": "string",
              "expansions": ["string", ...],
              "multi": ["string", ...]
            }
            - "rewritten": a single, self-contained search query (no chit-chat).
            - "expansions": 2-4 synonym/related-term variants.
            - "multi": up to N diverse rephrasings (different angles, formal & informal forms).
            Only output JSON. No commentary, no markdown.
            """;

    private final GroqClient groq;
    private final ObjectMapper mapper;
    private final AppProperties props;

    public Optimized optimize(String userQuery) {
        AppProperties.Query q = props.getQuery();
        String safe = userQuery == null ? "" : userQuery.trim();

        if ((!q.isRewriteEnabled() && !q.isExpansionEnabled() && q.getMultiQueryCount() <= 1) || safe.isEmpty()) {
            return new Optimized(safe, List.of(), List.of(safe));
        }

        String userPrompt = """
                Original query: %s
                Produce up to %d diverse variants in "multi". Keep each <= 25 words.
                """.formatted(safe, Math.max(2, q.getMultiQueryCount()));

        try {
            GroqChatResponse resp = groq.complete(List.of(
                    GroqChatRequest.Message.builder().role("system").content(SYSTEM).build(),
                    GroqChatRequest.Message.builder().role("user").content(userPrompt).build()
            ), 0.2, 512);
            String content = resp != null && resp.choices() != null && !resp.choices().isEmpty()
                    ? resp.choices().get(0).message().content() : null;
            if (content == null) return defaultOptimized(safe);

            String json = stripCodeFence(content);
            JsonNode node = mapper.readTree(json);

            String rewritten = node.path("rewritten").asText(safe);
            if (rewritten == null || rewritten.isBlank()) rewritten = safe;

            List<String> expansions = readArray(node.path("expansions"));
            List<String> multi = readArray(node.path("multi"));

            // Always include the rewritten + the original among the multi-query set.
            Set<String> set = new LinkedHashSet<>();
            set.add(rewritten);
            set.add(safe);
            set.addAll(multi);
            List<String> finalMulti = new ArrayList<>(set).subList(0, Math.min(set.size(), q.getMultiQueryCount() + 1));

            return new Optimized(
                    q.isRewriteEnabled() ? rewritten : safe,
                    q.isExpansionEnabled() ? expansions : List.of(),
                    finalMulti
            );
        } catch (Exception e) {
            log.warn("Query optimization failed, using raw query: {}", e.getMessage());
            return defaultOptimized(safe);
        }
    }

    private Optimized defaultOptimized(String safe) {
        return new Optimized(safe, List.of(), List.of(safe));
    }

    private List<String> readArray(JsonNode arr) {
        if (arr == null || !arr.isArray()) return List.of();
        List<String> out = new ArrayList<>();
        for (JsonNode n : arr) {
            String s = n.asText("").trim();
            if (!s.isBlank()) out.add(s);
        }
        return out;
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

    public record Optimized(String rewritten, List<String> expansions, List<String> multi) {}
}
