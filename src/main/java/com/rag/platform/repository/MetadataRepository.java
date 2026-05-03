package com.rag.platform.repository;

import com.rag.platform.entity.MetadataEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MetadataRepository extends JpaRepository<MetadataEntity, UUID> {
    Optional<MetadataEntity> findByDocumentId(UUID documentId);
    void deleteByDocumentId(UUID documentId);
}
