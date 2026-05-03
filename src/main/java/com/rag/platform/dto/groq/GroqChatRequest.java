package com.rag.platform.dto.groq;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Builder;

import java.util.List;

@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public record GroqChatRequest(
        String model,
        List<Message> messages,
        Double temperature,
        Integer max_tokens,
        Boolean stream
) {
    @Builder
    public record Message(String role, String content) {}
}
