package com.rag.platform.util;

import lombok.extern.slf4j.Slf4j;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * DOCX parsing via Apache POI (XWPF).
 * Extracts paragraphs and tables and exposes a structural view (heading + body sections) that
 * the V2 pipeline can persist directly.
 */
@Slf4j
public final class DocxUtils {

    private DocxUtils() {}

    public record Section(int order, int level, String heading, String body) {}

    public static List<Section> extractSections(byte[] data) throws IOException {
        List<Section> sections = new ArrayList<>();
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(data))) {
            String currentHeading = null;
            int currentLevel = 0;
            StringBuilder body = new StringBuilder();
            int order = 0;

            for (XWPFParagraph p : doc.getParagraphs()) {
                String style = p.getStyle();
                String text = p.getText();
                if (text == null) continue;
                int level = headingLevel(style);
                if (level > 0) {
                    if (!body.isEmpty() || currentHeading != null) {
                        sections.add(new Section(order++, currentLevel, currentHeading, body.toString().trim()));
                        body.setLength(0);
                    }
                    currentHeading = text.trim();
                    currentLevel = level;
                } else if (!text.isBlank()) {
                    if (!body.isEmpty()) body.append('\n');
                    body.append(text);
                }
            }
            for (XWPFTable t : doc.getTables()) {
                StringBuilder tb = new StringBuilder();
                for (XWPFTableRow row : t.getRows()) {
                    List<String> cells = new ArrayList<>();
                    for (XWPFTableCell cell : row.getTableCells()) cells.add(cell.getText());
                    tb.append(String.join(" | ", cells)).append('\n');
                }
                if (!body.isEmpty()) body.append("\n\n");
                body.append(tb);
            }
            if (!body.isEmpty() || currentHeading != null) {
                sections.add(new Section(order, currentLevel, currentHeading, body.toString().trim()));
            }
        }
        return sections;
    }

    public static String extractAllText(byte[] data) throws IOException {
        StringBuilder sb = new StringBuilder();
        for (Section s : extractSections(data)) {
            if (s.heading() != null && !s.heading().isBlank()) sb.append(s.heading()).append('\n');
            if (!s.body().isBlank()) sb.append(s.body()).append("\n\n");
        }
        return sb.toString().trim();
    }

    private static int headingLevel(String style) {
        if (style == null) return 0;
        String s = style.toLowerCase();
        if (s.startsWith("heading")) {
            String tail = s.replaceAll("[^0-9]", "");
            try { return tail.isBlank() ? 1 : Math.max(1, Math.min(6, Integer.parseInt(tail))); }
            catch (NumberFormatException ignore) { return 1; }
        }
        if (s.equals("title")) return 1;
        return 0;
    }

    public static Map<String, Object> emptyExtra() { return Map.of(); }
}
