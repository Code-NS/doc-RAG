package com.rag.platform.dto;

import com.rag.platform.entity.DocumentStatus;
import com.rag.platform.entity.PipelineVersion;
import lombok.Builder;

import java.util.UUID;

@Builder
public record UploadResponse(
        UUID documentId,
        String filename,
        long sizeBytes,
        String contentType,
        String objectKey,
        DocumentStatus status,
        PipelineVersion pipelineVersion
) {}
