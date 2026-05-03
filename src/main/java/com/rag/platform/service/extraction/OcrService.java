package com.rag.platform.service.extraction;

import com.rag.platform.config.AppProperties;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.util.ImagePreprocessor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.sourceforge.tess4j.Tesseract;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.awt.image.BufferedImage;

/**
 * OCR service. Wraps Tess4J in a thread-safe manner — Tesseract is not safe for concurrent calls,
 * so we fetch a fresh prototype-scoped {@link Tesseract} for each invocation.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class OcrService {

    private final ObjectProvider<Tesseract> tesseractProvider;
    private final AppProperties props;
    private final MetricsRecorder metrics;

    public String ocr(BufferedImage rawImage) {
        if (rawImage == null) return "";
        long t0 = System.currentTimeMillis();
        BufferedImage prepped;
        try {
            prepped = ImagePreprocessor.preprocess(rawImage);
        } catch (Exception e) {
            log.warn("Image preprocessing failed, using raw: {}", e.getMessage());
            prepped = rawImage;
        }
        Tesseract t = tesseractProvider.getObject();
        try {
            t.setVariable("user_defined_dpi", String.valueOf(props.getOcr().getDpi()));
            String text = t.doOCR(prepped);
            return text == null ? "" : text;
        } catch (Throwable e) {
            log.warn("OCR failed: {}", e.getMessage());
            return "";
        } finally {
            metrics.recordOcr(System.currentTimeMillis() - t0);
        }
    }
}
