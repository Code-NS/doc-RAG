package com.rag.platform.service.llm;

import com.rag.platform.client.GroqClient;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.dto.groq.GroqChatRequest;
import com.rag.platform.dto.groq.GroqChatResponse;
import com.rag.platform.observability.MetricsRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.util.List;

/**
 * Generation layer.
 *
 * Provides:
 *  - Blocking single-shot completion (used when {@code stream=false} or for query-log persistence)
 *  - Streamed token deltas as a {@link Flux} (used by the SSE controller)
 *
 * No fallback to a no-grounded answer. If the LLM returns an empty completion the caller surfaces
 * a "no information" message — matching the prompt's hard rule.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LlmService {

    private final GroqClient groq;
    private final MetricsRecorder metrics;

    public String answer(String query, List<SearchHit> hits) {
        long t0 = System.currentTimeMillis();
        try {
            List<GroqChatRequest.Message> messages = PromptBuilder.build(query, hits);
            GroqChatResponse resp = groq.complete(messages);
            if (resp == null || resp.choices() == null || resp.choices().isEmpty()) return "";
            String content = resp.choices().get(0).message().content();
            return content == null ? "" : content;
        } finally {
            metrics.recordLlm(System.currentTimeMillis() - t0);
        }
    }

    public Flux<String> stream(String query, List<SearchHit> hits) {
        long t0 = System.currentTimeMillis();
        List<GroqChatRequest.Message> messages = PromptBuilder.build(query, hits);
        return groq.stream(messages)
                .doFinally(sig -> metrics.recordLlm(System.currentTimeMillis() - t0));
    }
}
