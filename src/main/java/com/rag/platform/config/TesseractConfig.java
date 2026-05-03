package com.rag.platform.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import net.sourceforge.tess4j.Tesseract;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Scope;

/**
 * Tess4J is not thread-safe — we expose a {@link Tesseract} bean with prototype scope and
 * each {@code OcrService} method takes a fresh instance.
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
public class TesseractConfig {

    static {
        // Required for Apple Silicon Mac homebrew installations
        String jnaPath = System.getProperty("jna.library.path", "");
        if (!jnaPath.contains("/opt/homebrew/lib")) {
            System.setProperty("jna.library.path", jnaPath + (jnaPath.isEmpty() ? "" : ":") + "/opt/homebrew/lib");
        }
    }

    private final AppProperties props;

    @Bean
    @Scope("prototype")
    public Tesseract tesseract() {
        Tesseract t = new Tesseract();
        AppProperties.Ocr ocr = props.getOcr();
        if (ocr.getDatapath() != null && !ocr.getDatapath().isBlank()) {
            t.setDatapath(ocr.getDatapath());
        }
        t.setLanguage(ocr.getLanguage());
        t.setPageSegMode(1);   // PSM_AUTO_OSD
        t.setOcrEngineMode(1); // LSTM only
        return t;
    }
}
