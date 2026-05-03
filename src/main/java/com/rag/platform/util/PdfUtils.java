package com.rag.platform.util;

import lombok.extern.slf4j.Slf4j;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Helpers around PDFBox 3.x.
 *
 * Page-aware extraction returns one string per page so that downstream chunking and OCR fallback
 * decisions can be made per-page (a digital book may have one scanned insert in the middle).
 */
@Slf4j
public final class PdfUtils {

    private PdfUtils() {}

    public static List<String> extractTextPerPage(byte[] data) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            int n = doc.getNumberOfPages();
            List<String> pages = new ArrayList<>(n);
            PDFTextStripper stripper = new PDFTextStripper();
            for (int i = 1; i <= n; i++) {
                stripper.setStartPage(i);
                stripper.setEndPage(i);
                pages.add(stripper.getText(doc));
            }
            return pages;
        }
    }

    public static int pageCount(byte[] data) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            return doc.getNumberOfPages();
        }
    }

    /**
     * Render a single page to a high-DPI {@link BufferedImage} for OCR.
     * {@code dpi} typically 300 for printed text, 400+ for noisy scans.
     */
    public static BufferedImage renderPage(byte[] data, int pageIndex0, int dpi) throws IOException {
        try (PDDocument doc = Loader.loadPDF(data)) {
            PDFRenderer renderer = new PDFRenderer(doc);
            return renderer.renderImageWithDPI(pageIndex0, dpi, ImageType.RGB);
        }
    }

    /**
     * Quick "is this page likely scanned?" heuristic — if PDFBox extracts very little text the page
     * is probably an image scan and we should OCR it.
     */
    public static boolean isLikelyScanned(String extractedText, PDPage page) {
        if (extractedText == null) return true;
        String trimmed = extractedText.replaceAll("\\s+", "").trim();
        return trimmed.length() < 40;
    }
}
