package com.rag.platform.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

/**
 * Unified result shape used across vector, keyword and structured retrievers.
 * Scores are normalized to [0,1] before merging.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SearchHit {
    private UUID chunkId;
    private UUID documentId;
    private Integer chunkIndex;
    private String text;
    private Integer pageNumber;
    private String section;
    private String heading;
    private double score;       // normalized
    private double rawScore;    // original retriever score
    private String source;      // VECTOR | KEYWORD | STRUCTURED
}
