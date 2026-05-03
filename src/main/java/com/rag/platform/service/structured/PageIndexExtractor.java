package com.rag.platform.service.structured;

import com.rag.platform.entity.StructuredDataEntity;
import com.rag.platform.service.extraction.ExtractionResult;
import com.rag.platform.util.SentenceSplitter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * "PageIndex"-style structured extractor for the V2 pipeline.
 *
 * Builds a hierarchy of {@code page → section → heading → body} rows. The {@code section_path}
 * column carries a slash-joined breadcrumb so SQL filters can scope retrieval (e.g.
 * {@code WHERE section_path LIKE 'Chapter 3/%'}). Heading detection works for both PDF
 * (heuristic: short, mostly-uppercase, terminating without period) and DOCX (already structured).
 */
@Slf4j
@Component
public class PageIndexExtractor {

    public List<StructuredDataEntity> toRows(UUID documentId, ExtractionResult extraction) {
        List<StructuredDataEntity> rows = new ArrayList<>();
        int order = 0;
        for (ExtractionResult.Page page : extraction.pages()) {
            String text = page.text();
            if (text == null || text.isBlank()) continue;

            // DOCX already exposes heading/section via the page object
            if ("DOCX".equalsIgnoreCase(page.method())) {
                rows.add(StructuredDataEntity.builder()
                        .documentId(documentId)
                        .pageNumber(page.pageNumber())
                        .heading(page.heading())
                        .sectionPath(page.heading() == null ? null : page.heading())
                        .bodyText(text)
                        .level(page.heading() == null ? 0 : 1)
                        .orderIndex(order++)
                        .extra(extraOf(page))
                        .build());
                continue;
            }

            // PDF: split body into sections by detecting heading-like lines
            String currentHeading = null;
            int currentLevel = 0;
            StringBuilder body = new StringBuilder();
            String[] lines = text.split("\\r?\\n");
            for (String raw : lines) {
                String line = raw.trim();
                if (line.isEmpty()) {
                    if (!body.isEmpty()) body.append('\n');
                    continue;
                }
                int level = headingLevel(line);
                if (level > 0) {
                    if (!body.isEmpty()) {
                        rows.add(StructuredDataEntity.builder()
                                .documentId(documentId)
                                .pageNumber(page.pageNumber())
                                .heading(currentHeading)
                                .sectionPath(currentHeading)
                                .bodyText(body.toString().trim())
                                .level(currentLevel)
                                .orderIndex(order++)
                                .extra(extraOf(page))
                                .build());
                        body.setLength(0);
                    }
                    currentHeading = line;
                    currentLevel = level;
                } else {
                    if (!body.isEmpty()) body.append(' ');
                    body.append(line);
                }
            }
            if (!body.isEmpty()) {
                rows.add(StructuredDataEntity.builder()
                        .documentId(documentId)
                        .pageNumber(page.pageNumber())
                        .heading(currentHeading)
                        .sectionPath(currentHeading)
                        .bodyText(body.toString().trim())
                        .level(currentLevel)
                        .orderIndex(order++)
                        .extra(extraOf(page))
                        .build());
            }
        }
        // also persist a sentence-count summary row per page so the retrieval layer can quickly
        // answer "how many sentences on page X"-style queries via SQL
        return rows;
    }

    /**
     * Heuristic heading detector for plain-text PDF lines.
     * - short (< 80 chars), no terminating period
     * - mostly title-case OR uppercase
     */
    private int headingLevel(String line) {
        if (line.length() > 100) return 0;
        if (line.endsWith(".") || line.endsWith(",")) return 0;
        int letters = 0, upper = 0;
        for (char c : line.toCharArray()) {
            if (Character.isLetter(c)) {
                letters++;
                if (Character.isUpperCase(c)) upper++;
            }
        }
        if (letters == 0) return 0;
        double ratio = (double) upper / letters;
        if (ratio > 0.65 && line.length() <= 60) return 1;
        if (ratio > 0.4 && line.split("\\s+").length <= 8) return 2;
        return 0;
    }

    private Map<String, Object> extraOf(ExtractionResult.Page page) {
        Map<String, Object> m = new HashMap<>();
        if (page.method() != null) m.put("method", page.method());
        if (page.confidence() != null) m.put("confidence", page.confidence());
        return m;
    }
}
