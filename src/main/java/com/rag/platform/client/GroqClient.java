package com.rag.platform.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.groq.GroqChatRequest;
import com.rag.platform.dto.groq.GroqChatResponse;
import com.rag.platform.exception.RagException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Flux;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.List;

/**
 * Groq Chat-Completions client (OpenAI-compatible API).
 * Supports both blocking single-shot completions and streamed token deltas (used for SSE).
 */
@Slf4j
@Component
public class GroqClient {

    private final AppProperties props;
    private final WebClient webClient;
    private final ObjectMapper mapper;

    public GroqClient(AppProperties props,
                      @Qualifier("groqWebClient") WebClient webClient,
                      ObjectMapper mapper) {
        this.props = props;
        this.webClient = webClient;
        this.mapper = mapper;
    }

    public GroqChatResponse complete(List<GroqChatRequest.Message> messages) {
        return complete(messages, null, null);
    }

    public GroqChatResponse complete(List<GroqChatRequest.Message> messages, Double temperature, Integer maxTokens) {
        AppProperties.Groq g = props.getGroq();
        GroqChatRequest req = GroqChatRequest.builder()
                .model(g.getModel())
                .messages(messages)
                .temperature(temperature == null ? g.getTemperature() : temperature)
                .max_tokens(maxTokens == null ? g.getMaxTokens() : maxTokens)
                .stream(false)
                .build();
        try {
            return webClient.post()
                    .uri("/chat/completions")
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(req)
                    .retrieve()
                    .bodyToMono(GroqChatResponse.class)
                    .retryWhen(Retry.backoff(2, Duration.ofMillis(500))
                            .filter(this::isRetryable))
                    .timeout(Duration.ofMillis(g.getTimeoutMs()))
                    .block();
        } catch (Exception e) {
            throw RagException.upstream("Groq completion failed: " + e.getMessage(), e);
        }
    }

    /**
     * Streamed token deltas. Returns a {@link Flux} of plain content strings (already extracted
     * from {@code choices[0].delta.content}). The terminal {@code [DONE]} sentinel is filtered out.
     */
    public Flux<String> stream(List<GroqChatRequest.Message> messages) {
        AppProperties.Groq g = props.getGroq();
        GroqChatRequest req = GroqChatRequest.builder()
                .model(g.getModel())
                .messages(messages)
                .temperature(g.getTemperature())
                .max_tokens(g.getMaxTokens())
                .stream(true)
                .build();

        return webClient.post()
                .uri("/chat/completions")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.TEXT_EVENT_STREAM)
                .bodyValue(req)
                .retrieve()
                .bodyToFlux(String.class)
                .filter(line -> line != null && !line.isBlank() && !"[DONE]".equals(line.trim()))
                .map(this::extractDelta)
                .filter(s -> s != null && !s.isEmpty())
                .timeout(Duration.ofMillis(g.getTimeoutMs()))
                .onErrorMap(t -> RagException.upstream("Groq stream failed: " + t.getMessage(), t));
    }

    private String extractDelta(String json) {
        try {
            var node = mapper.readTree(json);
            if (node.has("choices") && node.get("choices").size() > 0) {
                var delta = node.get("choices").get(0).get("delta");
                if (delta != null && delta.has("content") && !delta.get("content").isNull()) {
                    return delta.get("content").asText();
                }
            }
            return "";
        } catch (Exception e) {
            log.debug("Cannot parse Groq stream chunk: {}", json);
            return "";
        }
    }

    private boolean isRetryable(Throwable t) {
        String m = t.getMessage();
        return m != null && (m.contains("502") || m.contains("503") || m.contains("504") 
                || m.contains("timeout") || m.contains("reset") || m.contains("broken"));
    }
}
