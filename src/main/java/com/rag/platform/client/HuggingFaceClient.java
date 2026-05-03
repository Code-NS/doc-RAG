package com.rag.platform.client;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.platform.config.AppProperties;
import com.rag.platform.exception.RagException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;
import reactor.util.retry.Retry;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Hugging Face Inference API client for embeddings.
 *
 * The Inference API for {@code BAAI/bge-m3} returns either:
 *   - {@code List<List<Float>>}  for batched input
 *   - {@code List<Float>}        for a single string
 *
 * We always send a list and normalize the response into {@code List<List<Float>>}.
 * Includes:
 *   - cold-start retry (HF returns 503 with {@code estimated_time} while warming a model)
 *   - exponential backoff on 5xx
 *   - timeout/length safety
 */
@Slf4j
@Component
public class HuggingFaceClient {

    private final AppProperties props;
    private final WebClient webClient;
    private final ObjectMapper mapper;

    public HuggingFaceClient(AppProperties props,
                             @Qualifier("huggingFaceWebClient") WebClient webClient,
                             ObjectMapper mapper) {
        this.props = props;
        this.webClient = webClient;
        this.mapper = mapper;
    }

    public List<List<Float>> embed(List<String> inputs) {
        if (inputs == null || inputs.isEmpty()) return List.of();
        AppProperties.HuggingFace hf = props.getHuggingface();
        String url = "/models/" + hf.getEmbeddingModel() + "/pipeline/feature-extraction";

        Map<String, Object> body = Map.of(
                "inputs", inputs,
                "options", Map.of("wait_for_model", true, "use_cache", true)
        );

        try {
            JsonNode node = webClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .bodyValue(body)
                    .retrieve()
                    .bodyToMono(JsonNode.class)
                    .retryWhen(Retry.backoff(hf.getMaxRetries(), Duration.ofMillis(800))
                            .filter(this::isRetryable)
                            .doBeforeRetry(rs -> log.warn("Retrying HF embed (attempt {}): {}",
                                    rs.totalRetries() + 1, rs.failure().getMessage())))
                    .timeout(Duration.ofMillis(hf.getTimeoutMs()))
                    .onErrorMap(t -> RagException.upstream("HF embedding failed: " + t.getMessage(), t))
                    .block();

            return parse(node, inputs.size());
        } catch (RagException re) {
            throw re;
        } catch (Exception e) {
            throw RagException.upstream("HF embedding error", e);
        }
    }

    private boolean isRetryable(Throwable t) {
        String m = t.getMessage();
        if (m == null) return true;
        return m.contains("503") || m.contains("502") || m.contains("504")
                || m.contains("timeout") || m.contains("loading") || m.contains("reset") || m.contains("broken");
    }

    /**
     * Coerce HF's response shape into a stable {@code List<List<Float>>}.
     * HF for some models returns nested arrays (token-level), in which case we mean-pool
     * along the token axis to get a sentence embedding — but bge-m3 already returns sentence-level.
     */
    private List<List<Float>> parse(JsonNode node, int expectedRows) {
        if (node == null || node.isNull()) {
            throw RagException.upstream("Empty HF response", null);
        }
        if (!node.isArray()) {
            throw RagException.upstream("Unexpected HF shape: " + node.getNodeType(), null);
        }
        // Single input -> single vector (1-D)
        if (node.size() > 0 && node.get(0).isNumber()) {
            try {
                List<Float> vec = mapper.convertValue(node, new TypeReference<>() {});
                return List.of(vec);
            } catch (Exception e) {
                throw RagException.upstream("HF parse error", e);
            }
        }
        // Batched -> list of vectors (2-D)
        if (node.size() > 0 && node.get(0).isArray() && node.get(0).get(0).isNumber()) {
            try {
                return mapper.convertValue(node, new TypeReference<>() {});
            } catch (Exception e) {
                throw RagException.upstream("HF parse error", e);
            }
        }
        // Token-level (3-D): batch -> tokens -> dim. Mean-pool over tokens.
        if (node.size() > 0 && node.get(0).isArray() && node.get(0).get(0).isArray()) {
            List<List<Float>> out = new ArrayList<>();
            for (JsonNode batch : node) {
                int tokens = batch.size();
                int dim = batch.get(0).size();
                float[] sum = new float[dim];
                for (JsonNode tok : batch) {
                    for (int i = 0; i < dim; i++) sum[i] += tok.get(i).floatValue();
                }
                List<Float> pooled = new ArrayList<>(dim);
                for (int i = 0; i < dim; i++) pooled.add(sum[i] / tokens);
                out.add(pooled);
            }
            return out;
        }
        throw RagException.upstream("Unrecognized HF response shape", null);
    }
}
