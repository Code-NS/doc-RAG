package com.rag.platform.dto.groq;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = true)
public record GroqChatResponse(
        String id,
        String model,
        List<Choice> choices,
        Usage usage
) {
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Choice(int index, Message message, String finish_reason, Delta delta) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Message(String role, String content) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Delta(String role, String content) {}
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Usage(Integer prompt_tokens, Integer completion_tokens, Integer total_tokens) {}
}
