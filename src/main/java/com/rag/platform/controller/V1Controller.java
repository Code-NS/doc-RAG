package com.rag.platform.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rag.platform.dto.DocumentDto;
import com.rag.platform.dto.QueryRequest;
import com.rag.platform.dto.QueryResponse;
import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.PipelineVersion;
import com.rag.platform.exception.RagException;
import com.rag.platform.repository.DocumentRepository;
import com.rag.platform.service.DocumentService;
import com.rag.platform.service.RagQueryService;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.beans.factory.annotation.Qualifier;

import java.io.IOException;
import java.util.UUID;
import java.util.concurrent.Executor;
import com.rag.platform.entity.DocumentStatus;
import org.springframework.core.io.InputStreamResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ContentDisposition;

/**
 * V1 API: vector RAG.
 *  - POST /api/v1/upload         multipart upload, async pipeline
 *  - POST /api/v1/query          JSON query, blocking response
 *  - POST /api/v1/query/stream   JSON query, SSE token stream
 *  - GET  /api/v1/documents/{id} document status / metadata
 */
@Slf4j
@RestController
@RequestMapping("/api/v1")
public class V1Controller {

    private final DocumentService documents;
    private final DocumentRepository documentRepo;
    private final RagQueryService queryService;
    private final ObjectMapper mapper;
    private final Executor executor;

    public V1Controller(DocumentService documents,
                        DocumentRepository documentRepo,
                        RagQueryService queryService,
                        ObjectMapper mapper,
                        @Qualifier("ragTaskExecutor") Executor executor) {
        this.documents = documents;
        this.documentRepo = documentRepo;
        this.queryService = queryService;
        this.mapper = mapper;
        this.executor = executor;
    }

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestPart("file") MultipartFile file) {
        return ResponseEntity.accepted().body(documents.upload(file, PipelineVersion.V1));
    }

    @PostMapping(path = "/query", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<QueryResponse> query(@RequestBody @Valid QueryRequest req) {
        return ResponseEntity.ok(queryService.answer(req));
    }

    @PostMapping(path = "/query/stream", consumes = MediaType.APPLICATION_JSON_VALUE,
                 produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter queryStream(@RequestBody @Valid QueryRequest req) {
        SseEmitter emitter = new SseEmitter(0L); // no timeout
        executor.execute(() -> {
            try {
                RagQueryService.StreamingResult result = queryService.stream(req);
                emitter.send(SseEmitter.event()
                        .name("meta")
                        .data(mapper.writeValueAsString(java.util.Map.of(
                                "rewrittenQuery", result.rewrittenQuery(),
                                "expandedQueries", result.expansions(),
                                "citations", result.citations(),
                                "metrics", result.metrics()
                        )), MediaType.APPLICATION_JSON));
                StringBuilder full = new StringBuilder();
                result.tokens().subscribe(
                        token -> {
                            try {
                                full.append(token);
                                emitter.send(SseEmitter.event().name("token").data(token));
                            } catch (IOException e) {
                                emitter.completeWithError(e);
                            }
                        },
                        err -> {
                            log.warn("SSE stream error: {}", err.getMessage());
                            try { emitter.send(SseEmitter.event().name("error").data(err.getMessage())); }
                            catch (IOException ignore) {}
                            emitter.completeWithError(err);
                        },
                        () -> {
                            try {
                                emitter.send(SseEmitter.event().name("done")
                                        .data(mapper.writeValueAsString(java.util.Map.of("answer", full.toString()))));
                            } catch (IOException ignore) {}
                            emitter.complete();
                        }
                );
            } catch (Exception e) {
                emitter.completeWithError(e);
            }
        });
        return emitter;
    }

    @GetMapping("/documents/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable UUID id) {
        DocumentEntity doc = documentRepo.findById(id).orElseThrow(() -> RagException.notFound("Document not found"));
        return ResponseEntity.ok(DocumentDto.from(doc));
    }

    @GetMapping("/documents")
    public ResponseEntity<java.util.List<DocumentDto>> listAll() {
        return ResponseEntity.ok(documents.listAll());
    }

    @PatchMapping("/documents/{id}/status")
    public ResponseEntity<Void> updateStatus(@PathVariable UUID id, @RequestParam DocumentStatus status) {
        documents.updateStatus(id, status);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/documents/{id}/download")
    public ResponseEntity<InputStreamResource> download(@PathVariable UUID id) {
        DocumentService.DownloadResource res = documents.download(id);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, res.contentType())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(res.filename())
                        .build().toString())
                .contentLength(res.size())
                .body(new InputStreamResource(res.inputStream()));
    }
}
