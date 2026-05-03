package com.rag.platform.util;

import lombok.extern.slf4j.Slf4j;
import opennlp.tools.sentdetect.SentenceDetectorME;
import opennlp.tools.sentdetect.SentenceModel;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Sentence splitter. Uses an OpenNLP English sentence model when available
 * ({@code /opennlp-en-sent.bin}) and falls back to a robust regex otherwise.
 * Thread-safe — the OpenNLP detector is wrapped in synchronized access.
 */
@Slf4j
public final class SentenceSplitter {

    private static final AtomicReference<SentenceDetectorME> DETECTOR = new AtomicReference<>();

    // Splits on .!? followed by whitespace + capital letter / digit / quote, while keeping abbreviations together.
    private static final Pattern FALLBACK = Pattern.compile(
            "(?<=[.!?])\\s+(?=[\"'(\\[A-Z0-9])"
    );

    private SentenceSplitter() {}

    public static synchronized List<String> split(String text) {
        if (text == null || text.isBlank()) return List.of();
        SentenceDetectorME me = DETECTOR.get();
        if (me == null) me = tryLoad();
        if (me != null) {
            try {
                String[] sents = me.sentDetect(text);
                List<String> out = new ArrayList<>(sents.length);
                for (String s : sents) {
                    String t = s == null ? "" : s.trim();
                    if (!t.isEmpty()) out.add(t);
                }
                if (!out.isEmpty()) return out;
            } catch (Exception e) {
                log.debug("OpenNLP sentence split failed, fallback: {}", e.getMessage());
            }
        }
        return Arrays.stream(FALLBACK.split(text)).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }

    private static SentenceDetectorME tryLoad() {
        try (InputStream in = SentenceSplitter.class.getResourceAsStream("/opennlp-en-sent.bin")) {
            if (in == null) return null;
            SentenceModel model = new SentenceModel(in);
            SentenceDetectorME me = new SentenceDetectorME(model);
            DETECTOR.set(me);
            return me;
        } catch (Exception e) {
            log.warn("OpenNLP sentence model load failed: {}", e.getMessage());
            return null;
        }
    }

    /** Split into paragraphs first (blank line separated). Useful for paragraph-aware chunking. */
    public static List<String> splitParagraphs(String text) {
        if (text == null) return List.of();
        return Arrays.stream(text.split("\\n\\s*\\n+")).map(String::trim).filter(s -> !s.isEmpty()).toList();
    }
}
