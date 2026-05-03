package com.rag.platform.controller;

import com.rag.platform.dto.DocumentDto;
import com.rag.platform.dto.QueryRequest;
import com.rag.platform.dto.QueryResponse;
import com.rag.platform.entity.DocumentEntity;
import com.rag.platform.entity.PipelineVersion;
import com.rag.platform.exception.RagException;
import com.rag.platform.repository.DocumentRepository;
import com.rag.platform.service.DocumentService;
import com.rag.platform.service.RagQueryServiceV2;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

/**
 * V2 API: vector-less / structured RAG.
 *  - POST /api/v2/upload         multipart upload, async pipeline produces structured rows only
 *  - POST /api/v2/query          JSON query, SQL retrieval + LLM answer
 *  - GET  /api/v2/documents/{id} document status / metadata
 */
@RestController
@RequestMapping("/api/v2")
@RequiredArgsConstructor
public class V2Controller {

    private final DocumentService documents;
    private final DocumentRepository documentRepo;
    private final RagQueryServiceV2 queryService;

    @PostMapping(path = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<?> upload(@RequestPart("file") MultipartFile file) {
        return ResponseEntity.accepted().body(documents.upload(file, PipelineVersion.V2));
    }

    @PostMapping(path = "/query", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<QueryResponse> query(@RequestBody @Valid QueryRequest req) {
        return ResponseEntity.ok(queryService.answer(req));
    }

    @GetMapping("/documents/{id}")
    public ResponseEntity<DocumentDto> get(@PathVariable UUID id) {
        DocumentEntity doc = documentRepo.findById(id).orElseThrow(() -> RagException.notFound("Document not found"));
        return ResponseEntity.ok(DocumentDto.from(doc));
    }
}
