package com.rag.platform.dto;

import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.DocumentStatus;
import com.rag.platform.entity.PipelineVersion;
import lombok.Builder;

import java.time.Instant;
import java.util.UUID;

@Builder
public record DocumentDto(
        UUID id,
        String filename,
        String contentType,
        Long sizeBytes,
        DocumentStatus status,
        PipelineVersion pipelineVersion,
        Integer pageCount,
        Boolean ocrUsed,
        String language,
        String errorMessage,
        Instant createdAt,
        Instant updatedAt
) {
    public static DocumentDto from(DocumentEntity d) {
        return DocumentDto.builder()
                .id(d.getId())
                .filename(d.getFilename())
                .contentType(d.getContentType())
                .sizeBytes(d.getSizeBytes())
                .status(d.getStatus())
                .pipelineVersion(d.getPipelineVersion())
                .pageCount(d.getPageCount())
                .ocrUsed(d.getOcrUsed())
                .language(d.getLanguage())
                .errorMessage(d.getErrorMessage())
                .createdAt(d.getCreatedAt())
                .updatedAt(d.getUpdatedAt())
                .build();
    }
}
