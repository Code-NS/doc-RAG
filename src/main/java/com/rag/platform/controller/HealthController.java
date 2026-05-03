package com.rag.platform.controller;

import com.rag.platform.config.AppProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.Map;

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class HealthController {

    private final AppProperties props;

    @GetMapping("/")
    public Map<String, Object> root() {
        return Map.of(
                "service", "rag-platform",
                "version", "1.0.0",
                "time", Instant.now().toString(),
                "cache", props.getCache().getType(),
                "async", props.getAsync().getType(),
                "embeddingModel", props.getHuggingface().getEmbeddingModel(),
                "llmModel", props.getGroq().getModel()
        );
    }
}
