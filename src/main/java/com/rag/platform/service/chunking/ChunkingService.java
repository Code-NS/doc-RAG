package com.rag.platform.service.chunking;

import com.rag.platform.config.AppProperties;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.service.extraction.ExtractionResult;
import com.rag.platform.util.LanguageDetector;
import com.rag.platform.util.SentenceSplitter;
import com.rag.platform.util.TokenCounter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Advanced chunking engine.
 *
 * Strategy (per page):
 * <ol>
 *     <li><b>Paragraph-aware grouping</b>: split body into paragraphs, then sentences.</li>
 *     <li><b>Semantic packing</b>: greedily pack sentences into a chunk until {@code targetTokens}
 *         is reached, never exceeding {@code maxTokens}.</li>
 *     <li><b>Overlap</b>: prepend the tail {@code overlapTokens} of the previous chunk to the next
 *         one to preserve cross-boundary context.</li>
 *     <li><b>Fallback</b>: when sentence splitting yields no usable chunks (e.g. a giant single line
 *         from a poor OCR), do a fixed-window split.</li>
 * </ol>
 *
 * Each emitted chunk carries page number, section/heading metadata, char and token counts.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ChunkingService {

    private final AppProperties props;
    private final MetricsRecorder metrics;

    public List<ChunkCandidate> chunk(ExtractionResult extraction) {
        long t0 = System.currentTimeMillis();
        AppProperties.Chunking c = props.getChunking();
        List<ChunkCandidate> all = new ArrayList<>();
        int globalIdx = 0;

        for (ExtractionResult.Page page : extraction.pages()) {
            String pageText = page.text();
            if (pageText == null || pageText.isBlank()) continue;
            List<String> chunks = c.isSentenceSplit()
                    ? semanticChunk(pageText, c)
                    : fixedChunk(pageText, c);
            if (chunks.isEmpty()) chunks = fixedChunk(pageText, c);

            String prevTail = "";
            for (String body : chunks) {
                String overlapped = prevTail.isEmpty() ? body : prevTail + " " + body;
                int tokens = TokenCounter.estimate(overlapped);
                String lang = LanguageDetector.detect(overlapped);
                all.add(ChunkCandidate.builder()
                        .index(globalIdx++)
                        .text(overlapped)
                        .pageNumber(page.pageNumber())
                        .section(page.section())
                        .heading(page.heading())
                        .tokenCount(tokens)
                        .charCount(overlapped.length())
                        .language(lang)
                        .build());
                prevTail = tail(body, c.getOverlapTokens());
            }
        }
        metrics.recordChunking(System.currentTimeMillis() - t0);
        return all;
    }

    /** Paragraph + sentence aware semantic chunker. */
    private List<String> semanticChunk(String text, AppProperties.Chunking c) {
        List<String> result = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int curTokens = 0;
        for (String paragraph : SentenceSplitter.splitParagraphs(text)) {
            for (String sent : SentenceSplitter.split(paragraph)) {
                int st = TokenCounter.estimate(sent);
                if (st > c.getMaxTokens()) {
                    // sentence itself is too big — split it down to fixed windows
                    if (curTokens > 0) { result.add(cur.toString().trim()); cur.setLength(0); curTokens = 0; }
                    result.addAll(fixedChunk(sent, c));
                    continue;
                }
                if (curTokens + st > c.getTargetTokens() && curTokens >= c.getMinTokens()) {
                    result.add(cur.toString().trim());
                    cur.setLength(0);
                    curTokens = 0;
                }
                if (cur.length() > 0) cur.append(' ');
                cur.append(sent);
                curTokens += st;
                if (curTokens >= c.getMaxTokens()) {
                    result.add(cur.toString().trim());
                    cur.setLength(0);
                    curTokens = 0;
                }
            }
            // hard paragraph break boundary
            if (curTokens >= c.getMinTokens()) {
                result.add(cur.toString().trim());
                cur.setLength(0);
                curTokens = 0;
            }
        }
        if (cur.length() > 0) result.add(cur.toString().trim());
        return result;
    }

    /** Fixed-window fallback: word-based windows of {@code targetTokens}/0.75 words approx. */
    private List<String> fixedChunk(String text, AppProperties.Chunking c) {
        List<String> result = new ArrayList<>();
        if (text == null || text.isBlank()) return result;
        String[] words = text.split("\\s+");
        int approxWords = Math.max(64, (int) (c.getTargetTokens() * 0.75));
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String w : words) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(w);
            count++;
            if (count >= approxWords) {
                result.add(sb.toString().trim());
                sb.setLength(0);
                count = 0;
            }
        }
        if (sb.length() > 0) result.add(sb.toString().trim());
        return result;
    }

    /** Take the trailing N tokens (approximated by words) from a body, used as overlap. */
    private String tail(String body, int overlapTokens) {
        if (overlapTokens <= 0 || body == null || body.isEmpty()) return "";
        String[] words = body.split("\\s+");
        int wordsToTake = Math.max(8, (int) (overlapTokens * 0.75));
        int from = Math.max(0, words.length - wordsToTake);
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < words.length; i++) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(words[i]);
        }
        return sb.toString();
    }
}
