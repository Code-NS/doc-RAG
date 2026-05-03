package com.rag.platform.pipeline;

import com.rag.platform.entity.ChunkEntity;
import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.DocumentStatus;
import com.rag.platform.entity.ExtractedTextEntity;
import com.rag.platform.entity.MetadataEntity;
import com.rag.platform.entity.PipelineVersion;
import com.rag.platform.entity.StructuredDataEntity;
import com.rag.platform.repository.ChunkRepository;
import com.rag.platform.repository.DocumentRepository;
import com.rag.platform.repository.ExtractedTextRepository;
import com.rag.platform.repository.MetadataRepository;
import com.rag.platform.repository.StructuredDataRepository;
import com.rag.platform.service.chunking.ChunkCandidate;
import com.rag.platform.service.chunking.ChunkingService;
import com.rag.platform.service.embedding.EmbeddingService;
import com.rag.platform.service.embedding.VectorIndexService;
import com.rag.platform.service.extraction.DocumentExtractionService;
import com.rag.platform.service.extraction.ExtractionResult;
import com.rag.platform.service.storage.S3StorageService;
import com.rag.platform.service.structured.PageIndexExtractor;
import com.rag.platform.util.FileType;
import com.rag.platform.util.TextNormalizer;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The actual ingestion pipeline (called by both sync controllers and async runners).
 *
 * Stages — V1 (vector RAG):
 *   1. Load document row + download bytes from S3
 *   2. Detect file type
 *   3. Extract text (with OCR fallback for scanned PDFs)
 *   4. Persist {@link ExtractedTextEntity} per page
 *   5. Chunk text → persist {@link ChunkEntity} rows (FTS picks up the tsvector trigger)
 *   6. Embed chunks (HF bge-m3) and write into the {@code chunks.embedding} pgvector column
 *   7. Mark document READY, persist {@link MetadataEntity}
 *
 * Stages — V2 (structured / vector-less):
 *   1-4 as above
 *   5. {@link PageIndexExtractor} → persist {@link StructuredDataEntity} rows
 *   6. Mark READY
 *
 * Status transitions are saved on each stage so external monitors / clients can poll progress.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentIngestionService {

    private final DocumentRepository documents;
    private final ExtractedTextRepository extractedTexts;
    private final ChunkRepository chunks;
    private final MetadataRepository metadata;
    private final StructuredDataRepository structured;

    private final S3StorageService storage;
    private final DocumentExtractionService extraction;
    private final ChunkingService chunking;
    private final EmbeddingService embeddings;
    private final VectorIndexService vectorIndex;
    private final PageIndexExtractor pageIndex;

    public void ingest(UUID documentId, PipelineVersion version) {
        DocumentEntity doc = documents.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Document not found: " + documentId));

        try {
            updateStatus(doc, DocumentStatus.EXTRACTING);
            byte[] data = download(doc.getObjectKey());
            FileType type = FileType.detect(data, doc.getFilename(), doc.getContentType());
            ExtractionResult result = extraction.extract(data, type);

            doc.setOcrUsed(result.ocrUsed());
            doc.setLanguage(result.language());
            doc.setPageCount(result.pageCount());
            documents.save(doc);

            persistExtracted(documentId, result);

            if (version == PipelineVersion.V2) {
                runV2(doc, result);
            } else {
                runV1(doc, result);
            }

            updateStatus(doc, DocumentStatus.READY);
            log.info("Ingestion complete docId={} version={} pages={} ocrUsed={}",
                    documentId, version, result.pageCount(), result.ocrUsed());
        } catch (Exception e) {
            log.error("Ingestion failed docId={}: {}", documentId, e.getMessage(), e);
            doc.setStatus(DocumentStatus.FAILED);
            doc.setErrorMessage(truncate(e.getMessage(), 2000));
            documents.save(doc);
            throw new RuntimeException(e);
        }
    }

    private void runV1(DocumentEntity doc, ExtractionResult result) {
        long t0 = System.currentTimeMillis();
        updateStatus(doc, DocumentStatus.CHUNKING);
        List<ChunkCandidate> candidates = chunking.chunk(result);
        long chunkMs = System.currentTimeMillis() - t0;
        if (candidates.isEmpty()) {
            log.warn("No chunks produced for document {}", doc.getId());
            return;
        }
        List<ChunkEntity> persisted = persistChunks(doc.getId(), candidates);

        updateStatus(doc, DocumentStatus.EMBEDDING);
        long e0 = System.currentTimeMillis();
        List<String> texts = new ArrayList<>(persisted.size());
        for (ChunkEntity c : persisted) texts.add(c.getChunkText());
        List<List<Float>> vectors = embeddings.embedAll(texts);
        long embedMs = System.currentTimeMillis() - e0;

        updateStatus(doc, DocumentStatus.INDEXED);
        long i0 = System.currentTimeMillis();
        vectorIndex.indexChunks(doc.getId(), persisted, vectors);
        long indexMs = System.currentTimeMillis() - i0;

        long totalTokens = persisted.stream().mapToLong(c -> c.getTokenCount() == null ? 0 : c.getTokenCount()).sum();
        upsertMetadata(doc.getId(), m -> {
            m.setChunkCount(persisted.size());
            m.setTotalTokens(totalTokens);
            m.setEmbeddingTokens(embeddings.getTotalEmbeddingTokens());
            m.setExtractionMs(result.extractionMs());
            m.setOcrMs(result.ocrMs());
            m.setChunkingMs(chunkMs);
            m.setEmbeddingMs(embedMs);
            m.setIndexingMs(indexMs);
        });
    }

    private void runV2(DocumentEntity doc, ExtractionResult result) {
        long t0 = System.currentTimeMillis();
        updateStatus(doc, DocumentStatus.CHUNKING);
        List<StructuredDataEntity> rows = pageIndex.toRows(doc.getId(), result);
        if (!rows.isEmpty()) {
            structured.saveAll(rows);
            log.info("Saved {} structured rows for V2 docId={}", rows.size(), doc.getId());
        } else {
            log.warn("No structured rows produced for V2 docId={}", doc.getId());
        }
        long chunkMs = System.currentTimeMillis() - t0;

        upsertMetadata(doc.getId(), m -> {
            m.setChunkCount(rows.size());
            m.setExtractionMs(result.extractionMs());
            m.setOcrMs(result.ocrMs());
            m.setChunkingMs(chunkMs);
        });
    }

    private List<ChunkEntity> persistChunks(UUID documentId, List<ChunkCandidate> candidates) {
        List<ChunkEntity> entities = new ArrayList<>(candidates.size());
        for (ChunkCandidate c : candidates) {
            entities.add(ChunkEntity.builder()
                    .documentId(documentId)
                    .chunkIndex(c.index())
                    .chunkText(c.text())
                    .pageNumber(c.pageNumber())
                    .section(c.section())
                    .heading(c.heading())
                    .tokenCount(c.tokenCount())
                    .charCount(c.charCount())
                    .language(c.language())
                    .normalizedText(TextNormalizer.normalize(c.text()))
                    .embedded(false)
                    .build());
        }
        return chunks.saveAll(entities);
    }

    private void persistExtracted(UUID documentId, ExtractionResult result) {
        List<ExtractedTextEntity> rows = new ArrayList<>(result.pages().size());
        for (ExtractionResult.Page p : result.pages()) {
            rows.add(ExtractedTextEntity.builder()
                    .documentId(documentId)
                    .pageNumber(p.pageNumber())
                    .rawText(p.text() == null ? "" : p.text())
                    .extractionMethod(p.method())
                    .confidence(p.confidence())
                    .language(result.language())
                    .build());
        }
        if (!rows.isEmpty()) extractedTexts.saveAll(rows);
    }

    private void upsertMetadata(UUID documentId, java.util.function.Consumer<MetadataEntity> mutator) {
        Optional<MetadataEntity> existing = metadata.findByDocumentId(documentId);
        MetadataEntity m = existing.orElseGet(() -> MetadataEntity.builder().documentId(documentId).build());
        mutator.accept(m);
        metadata.save(m);
    }

    private void updateStatus(DocumentEntity doc, DocumentStatus status) {
        doc.setStatus(status);
        documents.save(doc);
    }

    private byte[] download(String objectKey) throws Exception {
        try (InputStream in = storage.open(objectKey); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            in.transferTo(out);
            return out.toByteArray();
        }
    }

    private String truncate(String s, int n) {
        if (s == null) return null;
        return s.length() > n ? s.substring(0, n) : s;
    }
}
