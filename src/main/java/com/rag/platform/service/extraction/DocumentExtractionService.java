package com.rag.platform.service.extraction;

import com.rag.platform.config.AppProperties;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.util.DocxUtils;
import com.rag.platform.util.FileType;
import com.rag.platform.util.LanguageDetector;
import com.rag.platform.util.PdfUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * Document extraction engine.
 *
 * Decision tree:
 *   - PDF + per-page extracted text >= threshold  → use PDFBox text per page
 *   - PDF + low/empty extracted text              → render page → preprocess → Tesseract OCR
 *   - DOCX                                        → POI (paragraphs + tables) — no OCR fallback
 *
 * Returns one {@link ExtractionResult.Page} per source page.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DocumentExtractionService {

    private final OcrService ocr;
    private final AppProperties props;
    private final MetricsRecorder metrics;

    public ExtractionResult extract(byte[] data, FileType type) {
        long t0 = System.currentTimeMillis();
        try {
            return switch (type) {
                case PDF  -> extractPdf(data, t0);
                case DOCX -> extractDocx(data, t0);
                case UNSUPPORTED -> ExtractionResult.builder()
                        .pages(List.of())
                        .ocrUsed(false)
                        .language("und")
                        .pageCount(0)
                        .extractionMs(System.currentTimeMillis() - t0)
                        .ocrMs(0)
                        .method("UNSUPPORTED")
                        .build();
            };
        } catch (Exception e) {
            log.error("Extraction failed: {}", e.getMessage(), e);
            throw new RuntimeException("Extraction failed: " + e.getMessage(), e);
        }
    }

    private ExtractionResult extractPdf(byte[] data, long t0) throws Exception {
        List<String> textPerPage = PdfUtils.extractTextPerPage(data);
        int n = textPerPage.size();
        List<ExtractionResult.Page> pages = new ArrayList<>(n);
        boolean anyOcr = false;
        long ocrMs = 0;

        for (int i = 0; i < n; i++) {
            String pageText = textPerPage.get(i);
            String method = "PDF_TEXT";
            Double confidence = 0.95;

            String trimmed = pageText == null ? "" : pageText.replaceAll("\\s+", " ").trim();
            if (trimmed.length() < props.getOcr().getMinTextLengthForSkipOcr()) {
                long ot = System.currentTimeMillis();
                BufferedImage img = PdfUtils.renderPage(data, i, props.getOcr().getDpi());
                String ocrText = ocr.ocr(img);
                ocrMs += System.currentTimeMillis() - ot;
                if (ocrText != null && ocrText.replaceAll("\\s+", "").length()
                        > trimmed.replaceAll("\\s+", "").length()) {
                    pageText = ocrText;
                    method = "PDF_OCR";
                    confidence = 0.7;
                    anyOcr = true;
                }
            }

            pages.add(ExtractionResult.Page.builder()
                    .pageNumber(i + 1)
                    .text(pageText == null ? "" : pageText)
                    .method(method)
                    .confidence(confidence)
                    .build());
        }
        long elapsed = System.currentTimeMillis() - t0;
        metrics.recordExtraction(elapsed, anyOcr ? "PDF_OCR" : "PDF_TEXT");
        String language = LanguageDetector.detect(joined(pages));
        return ExtractionResult.builder()
                .pages(pages)
                .ocrUsed(anyOcr)
                .language(language)
                .pageCount(n)
                .extractionMs(elapsed)
                .ocrMs(ocrMs)
                .method(anyOcr ? "PDF_OCR_HYBRID" : "PDF_TEXT")
                .build();
    }

    private ExtractionResult extractDocx(byte[] data, long t0) throws Exception {
        List<DocxUtils.Section> sections = DocxUtils.extractSections(data);
        List<ExtractionResult.Page> pages = new ArrayList<>(sections.size());
        int idx = 1;
        for (DocxUtils.Section s : sections) {
            StringBuilder body = new StringBuilder();
            if (s.heading() != null && !s.heading().isBlank()) body.append(s.heading()).append('\n');
            if (s.body() != null && !s.body().isBlank()) body.append(s.body());
            pages.add(ExtractionResult.Page.builder()
                    .pageNumber(idx++)
                    .text(body.toString())
                    .method("DOCX")
                    .heading(s.heading())
                    .section(s.heading())
                    .confidence(1.0)
                    .build());
        }
        long elapsed = System.currentTimeMillis() - t0;
        metrics.recordExtraction(elapsed, "DOCX");
        String language = LanguageDetector.detect(joined(pages));
        return ExtractionResult.builder()
                .pages(pages)
                .ocrUsed(false)
                .language(language)
                .pageCount(pages.size())
                .extractionMs(elapsed)
                .ocrMs(0)
                .method("DOCX")
                .build();
    }

    private String joined(List<ExtractionResult.Page> pages) {
        StringBuilder sb = new StringBuilder();
        for (ExtractionResult.Page p : pages) {
            if (p.text() == null) continue;
            sb.append(p.text()).append('\n');
            if (sb.length() > 4000) break;
        }
        return sb.toString();
    }
}
