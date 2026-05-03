package com.rag.platform.util;

/**
 * Approximate token counter.
 *
 * For the embeddings/LLM models we use (bge-m3, llama-3.x), a sub-word ratio of ~0.75 words per token
 * is a reasonable cheap heuristic — we never need true tokenization here, only chunk sizing.
 */
public final class TokenCounter {

    private TokenCounter() {}

    public static int estimate(String text) {
        if (text == null || text.isEmpty()) return 0;
        int len = text.length();
        // Combine length-based and whitespace-split estimates, take the larger to avoid undercount on
        // languages without spaces (CJK).
        int byChars = (int) Math.ceil(len / 4.0);
        int byWords = (int) Math.ceil(text.trim().split("\\s+").length / 0.75);
        return Math.max(byChars, byWords);
    }
}
