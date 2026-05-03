package com.rag.platform.util;

import lombok.extern.slf4j.Slf4j;
import opennlp.tools.langdetect.LanguageDetectorME;
import opennlp.tools.langdetect.LanguageDetectorModel;

import java.io.InputStream;
import java.util.concurrent.atomic.AtomicReference;

/**
 * OpenNLP-based language detection. Uses the bundled language detector model if found on the
 * classpath ({@code /langdetect-183.bin}). Falls back to a tiny n-gram heuristic when the model
 * is absent — keeps the build size sane.
 */
@Slf4j
public final class LanguageDetector {

    private static final AtomicReference<LanguageDetectorME> ME = new AtomicReference<>();

    private LanguageDetector() {}

    public static String detect(String text) {
        if (text == null || text.isBlank()) return "und";
        LanguageDetectorME me = ME.get();
        if (me == null) me = tryLoad();
        if (me != null) {
            try {
                return me.predictLanguage(text).getLang();
            } catch (Exception e) {
                log.debug("Language detection failed, falling back: {}", e.getMessage());
            }
        }
        return heuristic(text);
    }

    private static LanguageDetectorME tryLoad() {
        try (InputStream in = LanguageDetector.class.getResourceAsStream("/langdetect-183.bin")) {
            if (in == null) return null;
            LanguageDetectorModel model = new LanguageDetectorModel(in);
            LanguageDetectorME me = new LanguageDetectorME(model);
            ME.set(me);
            return me;
        } catch (Exception e) {
            log.warn("LanguageDetector model load failed: {}", e.getMessage());
            return null;
        }
    }

    private static String heuristic(String text) {
        int latin = 0, cjk = 0, cyrillic = 0, arabic = 0, devanagari = 0;
        int len = Math.min(text.length(), 4000);
        for (int i = 0; i < len; i++) {
            char c = text.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
            else if (c >= 0x0400 && c <= 0x04FF) cyrillic++;
            else if (c >= 0x0600 && c <= 0x06FF) arabic++;
            else if (c >= 0x0900 && c <= 0x097F) devanagari++;
            else if (Character.isLetter(c)) latin++;
        }
        int max = Math.max(latin, Math.max(cjk, Math.max(cyrillic, Math.max(arabic, devanagari))));
        if (max == 0) return "und";
        if (max == cjk) return "zh";
        if (max == cyrillic) return "ru";
        if (max == arabic) return "ar";
        if (max == devanagari) return "hi";
        return "en";
    }
}
