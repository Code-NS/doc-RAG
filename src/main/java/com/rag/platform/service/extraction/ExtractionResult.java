package com.rag.platform.service.extraction;

import lombok.Builder;

import java.util.List;

/**
 * Immutable result of document text extraction. One {@link Page} per logical page (PDF page, or
 * a synthesized page for DOCX).
 */
@Builder
public record ExtractionResult(
        List<Page> pages,
        boolean ocrUsed,
        String language,
        int pageCount,
        long extractionMs,
        long ocrMs,
        String method
) {
    @Builder
    public record Page(
            int pageNumber,
            String text,
            String method,         // PDF_TEXT | PDF_OCR | DOCX | TIKA
            String heading,
            String section,
            Double confidence
    ) {}
}
