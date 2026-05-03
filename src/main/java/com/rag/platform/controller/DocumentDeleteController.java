package com.rag.platform.controller;

import com.rag.platform.service.DocumentService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
import java.util.UUID;

/**
 * Cross-cutting document deletion API.
 *
 * Removes the document from S3 + Postgres + pgvector embeddings + the cache namespace in one call.
 */
@RestController
@RequestMapping("/api/document")
@RequiredArgsConstructor
public class DocumentDeleteController {

    private final DocumentService documents;

    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> delete(@PathVariable UUID id) {
        documents.delete(id);
        return ResponseEntity.ok(Map.of(
                "deleted", true,
                "id", id.toString()
        ));
    }
}
