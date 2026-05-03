package com.rag.platform.entity;

public enum DocumentStatus {
    UPLOADED,
    EXTRACTING,
    OCR,
    CHUNKING,
    EMBEDDING,
    INDEXED,
    READY,
    FAILED,
    DRAFT,
    REVIEW,
    APPROVED
}
