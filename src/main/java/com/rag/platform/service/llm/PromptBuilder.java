package com.rag.platform.service.llm;

import com.rag.platform.dto.SearchHit;
import com.rag.platform.dto.groq.GroqChatRequest;

import java.util.ArrayList;
import java.util.List;

/**
 * Centralizes prompt construction so both streaming and non-streaming code paths use the
 * exact same context formatting + system instructions.
 *
 * Prompt design:
 *  - <b>System</b>: strict grounding rules + formatting contract
 *  - <b>User</b>:
 *       - the question
 *       - numbered context blocks ([#1] ... [#N]) with provenance metadata
 *       - explicit instruction to cite the [#k] markers in the answer
 */
public final class PromptBuilder {

    private static final int MAX_CHUNK_CHARS = 1600;

    private PromptBuilder() {}

    public static final String SYSTEM_PROMPT = """
            You are a precise question-answering assistant for an enterprise RAG system.

            HARD RULES:
            1. Answer ONLY using the provided context blocks. If the context does not contain the answer,
               reply exactly: "I don't have enough information in the provided documents to answer that."
            2. Do NOT use external knowledge. Do NOT speculate. Do NOT hallucinate citations.
            3. Cite sources inline using the marker format [#k] referring to the context block id.
               Use multiple citations when the answer combines multiple blocks.
            4. Be concise and direct. Prefer bulleted lists when the question asks for multiple items.
            5. Preserve numbers, names, dates, and identifiers verbatim from the context.

            OUTPUT FORMAT:
            - Plain text or markdown.
            - End with a "Sources:" line listing the cited [#k] markers.
            """;

    public static List<GroqChatRequest.Message> build(String userQuery, List<SearchHit> hits) {
        StringBuilder ctx = new StringBuilder();
        for (int i = 0; i < hits.size(); i++) {
            SearchHit h = hits.get(i);
            String body = h.getText() == null ? "" : h.getText();
            if (body.length() > MAX_CHUNK_CHARS) body = body.substring(0, MAX_CHUNK_CHARS) + "...";
            ctx.append("[#").append(i + 1).append("] ");
            ctx.append("(doc=").append(h.getDocumentId());
            if (h.getPageNumber() != null) ctx.append(", page=").append(h.getPageNumber());
            if (h.getSection() != null && !h.getSection().isBlank()) ctx.append(", section=").append(h.getSection());
            if (h.getHeading() != null && !h.getHeading().isBlank()) ctx.append(", heading=").append(truncate(h.getHeading(), 80));
            ctx.append(")\n").append(body).append("\n\n");
        }

        String user = """
                QUESTION:
                %s

                CONTEXT:
                %s
                Use the rules. Answer the question grounded only in the context above.
                """.formatted(userQuery, ctx.toString());

        List<GroqChatRequest.Message> messages = new ArrayList<>(2);
        messages.add(GroqChatRequest.Message.builder().role("system").content(SYSTEM_PROMPT).build());
        messages.add(GroqChatRequest.Message.builder().role("user").content(user).build());
        return messages;
    }

    private static String truncate(String s, int n) { return s.length() > n ? s.substring(0, n) + "..." : s; }
}
