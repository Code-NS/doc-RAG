package com.rag.platform.repository;

import com.rag.platform.entity.ExtractedTextEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ExtractedTextRepository extends JpaRepository<ExtractedTextEntity, UUID> {
    List<ExtractedTextEntity> findByDocumentIdOrderByPageNumberAsc(UUID documentId);
    void deleteByDocumentId(UUID documentId);
}
