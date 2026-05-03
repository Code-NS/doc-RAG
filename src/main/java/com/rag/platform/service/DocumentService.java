package com.rag.platform.service;

import com.rag.platform.dto.UploadResponse;
import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.DocumentStatus;
import com.rag.platform.entity.PipelineVersion;
import com.rag.platform.exception.RagException;
import com.rag.platform.observability.CorrelationIdFilter;
import com.rag.platform.pipeline.IngestionEvent;
import com.rag.platform.pipeline.async.PipelineRunner;
import com.rag.platform.repository.ChunkRepository;
import com.rag.platform.repository.DocumentRepository;
import com.rag.platform.repository.ExtractedTextRepository;
import com.rag.platform.repository.MetadataRepository;
import com.rag.platform.repository.StructuredDataRepository;
import com.rag.platform.service.cache.CacheService;
import com.rag.platform.service.embedding.VectorIndexService;
import com.rag.platform.service.storage.S3StorageService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * Orchestrates the upload + delete lifecycle. Embeds:
 *   - S3 put on upload, delete on document removal
 *   - DB row creation with PENDING/UPLOADED status
 *   - Async pipeline submission via {@link PipelineRunner}
 *   - Cross-store cleanup on delete (S3 + Postgres + pgvector embeddings + cache)
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentService {

    private final DocumentRepository documents;
    private final ExtractedTextRepository extracted;
    private final ChunkRepository chunks;
    private final MetadataRepository metadata;
    private final StructuredDataRepository structured;
    private final S3StorageService storage;
    private final VectorIndexService vectorIndex;
    private final CacheService cache;
    private final PipelineRunner pipelineRunner;

    public UploadResponse upload(MultipartFile file, PipelineVersion version) {
        if (file == null || file.isEmpty()) throw RagException.badRequest("File is required");
        S3StorageService.StoredObject stored = storage.store(file);
        DocumentEntity doc = DocumentEntity.builder()
                .filename(stored.filename())
                .contentType(stored.contentType())
                .sizeBytes(stored.size())
                .objectKey(stored.key())
                .status(DocumentStatus.UPLOADED)
                .pipelineVersion(version)
                .ocrUsed(false)
                .build();
        doc = documents.save(doc);

        IngestionEvent event = new IngestionEvent(
                doc.getId(),
                version,
                MDC.get(CorrelationIdFilter.MDC_KEY)
        );
        pipelineRunner.submit(event);

        log.info("Uploaded {} ({} bytes) -> docId={} version={}",
                stored.filename(), stored.size(), doc.getId(), version);

        return UploadResponse.builder()
                .documentId(doc.getId())
                .filename(stored.filename())
                .sizeBytes(stored.size())
                .contentType(stored.contentType())
                .objectKey(stored.key())
                .status(doc.getStatus())
                .pipelineVersion(version)
                .build();
    }

    @Transactional
    public void delete(UUID documentId) {
        DocumentEntity doc = documents.findById(documentId)
                .orElseThrow(() -> RagException.notFound("Document not found: " + documentId));

        // 1) pgvector embeddings live inline on chunks; the row delete below removes them.
        //    For safety we explicitly null the column first in case some chunk rows survive
        //    (e.g. soft-delete mode in the future).
        if (doc.getPipelineVersion() == PipelineVersion.V1) {
            try { vectorIndex.clearDocument(documentId); }
            catch (Exception e) { log.warn("pgvector clear failed: {}", e.getMessage()); }
        }

        // 2) Postgres — cascade in correct order
        chunks.deleteByDocumentId(documentId);
        extracted.deleteByDocumentId(documentId);
        structured.deleteByDocumentId(documentId);
        metadata.deleteByDocumentId(documentId);
        documents.deleteById(documentId);

        // 3) S3
        try { storage.delete(doc.getObjectKey()); }
        catch (Exception e) { log.warn("S3 delete failed: {}", e.getMessage()); }

        // 4) Cache — drop any cached query results that may reference this document.
        // We can't know which keys mention this doc without scanning, so we wipe the query namespace.
        cache.evictPrefix("query:");
        cache.evictPrefix("answer:");
        cache.evictPrefix("answerV2:");

        log.info("Deleted documentId={} (objectKey={})", documentId, doc.getObjectKey());
    }

    @Transactional(readOnly = true)
    public java.util.List<com.rag.platform.dto.DocumentDto> listAll() {
        return documents.findAll().stream()
                .map(com.rag.platform.dto.DocumentDto::from)
                .toList();
    }

    @Transactional
    public void updateStatus(UUID id, DocumentStatus newStatus) {
        DocumentEntity doc = documents.findById(id)
                .orElseThrow(() -> RagException.notFound("Document not found: " + id));
        doc.setStatus(newStatus);
        documents.save(doc);
        log.info("Updated status of documentId={} to {}", id, newStatus);
    }

    public DownloadResource download(UUID id) {
        DocumentEntity doc = documents.findById(id)
                .orElseThrow(() -> RagException.notFound("Document not found: " + id));
        java.io.InputStream is = storage.open(doc.getObjectKey());
        return new DownloadResource(is, doc.getFilename(), doc.getContentType(), doc.getSizeBytes());
    }

    public record DownloadResource(java.io.InputStream inputStream, String filename, String contentType, long size) {}
}
