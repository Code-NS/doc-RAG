package com.rag.platform.util;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Cheap text normalizer used by the BM25 keyword retriever and by the chunker before token
 * estimation. Removes diacritics, lowercases, drops a small English stoplist.
 */
public final class TextNormalizer {

    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9\\s]+");
    private static final Pattern WS = Pattern.compile("\\s+");
    private static final Set<String> STOP = Set.of(
            "a","an","the","of","in","on","for","to","and","or","but","is","are","was","were",
            "be","been","being","at","by","with","this","that","these","those","it","its",
            "as","from","into","over","under","than","then","so","such","not","no","do","does",
            "did","done","can","could","should","would","may","might","will","shall","i","you",
            "he","she","we","they","them","his","her","their","our","your"
    );

    private TextNormalizer() {}

    public static String normalize(String input) {
        if (input == null || input.isEmpty()) return "";
        String s = Normalizer.normalize(input, Normalizer.Form.NFKD);
        s = s.replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
        s = s.toLowerCase(Locale.ROOT);
        s = NON_ALNUM.matcher(s).replaceAll(" ");
        s = WS.matcher(s).replaceAll(" ").trim();
        return s;
    }

    public static java.util.List<String> tokens(String input) {
        String norm = normalize(input);
        if (norm.isEmpty()) return java.util.List.of();
        java.util.List<String> out = new java.util.ArrayList<>();
        for (String t : norm.split(" ")) {
            if (t.length() < 2) continue;
            if (STOP.contains(t)) continue;
            out.add(t);
        }
        return out;
    }
}
