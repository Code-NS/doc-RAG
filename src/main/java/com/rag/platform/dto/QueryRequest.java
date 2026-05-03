package com.rag.platform.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.Builder;

import java.util.UUID;

@Builder
public record QueryRequest(
        @NotBlank @Size(max = 4000) String query,
        UUID documentId,                 // optional, restrict to a single document
        Integer topK,                    // optional override
        Boolean useCache,                // optional override
        Boolean stream,                  // optional override
        Integer pageNumber               // V2 only — restrict to a page
) {}
