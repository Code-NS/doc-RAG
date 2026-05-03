package com.rag.platform.service.chunking;

import lombok.Builder;

@Builder
public record ChunkCandidate(
        int index,
        String text,
        Integer pageNumber,
        String section,
        String heading,
        int tokenCount,
        int charCount,
        String language
) {}
