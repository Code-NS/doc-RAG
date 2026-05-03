package com.rag.platform.repository;

import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.DocumentStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface DocumentRepository extends JpaRepository<DocumentEntity, UUID> {
    Optional<DocumentEntity> findByObjectKey(String objectKey);
    List<DocumentEntity> findByStatus(DocumentStatus status);
}
