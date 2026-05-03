package com.rag.platform.service;

import com.rag.platform.config.AppProperties;
import com.rag.platform.dto.QueryRequest;
import com.rag.platform.dto.QueryResponse;
import com.rag.platform.dto.SearchHit;
import com.rag.platform.entity.QueryLogEntity;
import com.rag.platform.observability.CorrelationIdFilter;
import com.rag.platform.observability.MetricsRecorder;
import com.rag.platform.ranking.ReRankerSelector;
import com.rag.platform.repository.QueryLogRepository;
import com.rag.platform.retrieval.HybridRetriever;
import com.rag.platform.service.cache.CacheService;
import com.rag.platform.service.embedding.EmbeddingService;
import com.rag.platform.service.llm.LlmService;
import com.rag.platform.service.query.QueryOptimizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * The V1 (vector RAG) query orchestrator. Pipeline:
 *
 *   1. Cache lookup
 *   2. Query optimization (rewrite + multi-query) via Groq
 *   3. Embed the rewritten query (HF)
 *   4. Hybrid retrieval (pgvector cosine + Postgres BM25-FTS), weighted merge + dedup
 *   5. Re-rank top candidates (LLM cross-encoder via Groq, fallback to heuristic BM25)
 *   6a. Non-streaming: complete with Groq, return JSON, persist to {@code query_logs}
 *   6b. Streaming: return a Flux of token deltas (SSE-friendly)
 *
 * Per-stage durations are recorded both in Micrometer and on the response object.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagQueryService {

    private final QueryOptimizationService queryOpt;
    private final EmbeddingService embeddings;
    private final HybridRetriever hybrid;
    private final ReRankerSelector reRanker;
    private final LlmService llm;
    private final CacheService cache;
    private final QueryLogRepository queryLogs;
    private final AppProperties props;
    private final MetricsRecorder metrics;

    public QueryResponse answer(QueryRequest req) {
        long total0 = System.currentTimeMillis();
        boolean useCache = req.useCache() == null ? props.getCache().isEnabled() : req.useCache();
        String cacheKey = "answer:" + sha(req.query() + "|" + (req.documentId() == null ? "" : req.documentId()));

        if (useCache) {
            QueryResponse cached = cache.get(cacheKey, QueryResponse.class);
            if (cached != null) {
                long ms = System.currentTimeMillis() - total0;
                metrics.recordQuery(ms, true);
                return rebuildWithCacheFlag(cached, true, ms);
            }
        }

        QueryOptimizationService.Optimized opt = queryOpt.optimize(req.query());

        long e0 = System.currentTimeMillis();
        List<Float> qVector = embeddings.embedOne(opt.rewritten());
        long embedMs = System.currentTimeMillis() - e0;

        long r0 = System.currentTimeMillis();
        HybridRetriever.Result hyb = hybrid.retrieve(qVector, opt.multi(), req.documentId());
        long retrievalMs = System.currentTimeMillis() - r0;

        long rr0 = System.currentTimeMillis();
        List<SearchHit> top = reRanker.rerank(opt.rewritten(), hyb.hits());
        long rerankMs = System.currentTimeMillis() - rr0;

        int finalK = req.topK() == null ? props.getRetrieval().getFinalTopK() : req.topK();
        if (top.size() > finalK) top = top.subList(0, finalK);

        long l0 = System.currentTimeMillis();
        String answer = top.isEmpty()
                ? "I don't have enough information in the provided documents to answer that."
                : llm.answer(opt.rewritten(), top);
        long llmMs = System.currentTimeMillis() - l0;

        long total = System.currentTimeMillis() - total0;
        QueryResponse resp = QueryResponse.builder()
                .answer(answer)
                .rewrittenQuery(opt.rewritten())
                .expandedQueries(opt.expansions())
                .citations(toCitations(top))
                .metrics(new QueryResponse.Metrics(embedMs, retrievalMs, rerankMs, llmMs, total,
                        hyb.vectorCount(), hyb.keywordCount(), top.size()))
                .cacheHit(false)
                .build();

        if (useCache) cache.put(cacheKey, resp);
        metrics.recordQuery(total, false);
        persistQueryLog(req, opt, resp, top, null);
        return resp;
    }

    /**
     * Streaming variant — performs the same retrieval pipeline (synchronously, since retrieval
     * itself is bounded and fast) and then streams only the LLM response back to the client.
     *
     * The first SSE event sent by the controller carries the citations + metrics; the rest are
     * raw token deltas. The caller is responsible for SSE event encoding.
     */
    public StreamingResult stream(QueryRequest req) {
        long total0 = System.currentTimeMillis();
        QueryOptimizationService.Optimized opt = queryOpt.optimize(req.query());

        long e0 = System.currentTimeMillis();
        List<Float> qVector = embeddings.embedOne(opt.rewritten());
        long embedMs = System.currentTimeMillis() - e0;

        long r0 = System.currentTimeMillis();
        HybridRetriever.Result hyb = hybrid.retrieve(qVector, opt.multi(), req.documentId());
        long retrievalMs = System.currentTimeMillis() - r0;

        long rr0 = System.currentTimeMillis();
        List<SearchHit> top = reRanker.rerank(opt.rewritten(), hyb.hits());
        long rerankMs = System.currentTimeMillis() - rr0;

        int finalK = req.topK() == null ? props.getRetrieval().getFinalTopK() : req.topK();
        if (top.size() > finalK) top = top.subList(0, finalK);

        Flux<String> tokens = top.isEmpty()
                ? Flux.just("I don't have enough information in the provided documents to answer that.")
                : llm.stream(opt.rewritten(), top);

        return new StreamingResult(
                opt.rewritten(),
                opt.expansions(),
                toCitations(top),
                new QueryResponse.Metrics(embedMs, retrievalMs, rerankMs, 0, System.currentTimeMillis() - total0,
                        hyb.vectorCount(), hyb.keywordCount(), top.size()),
                tokens
        );
    }

    private List<QueryResponse.Citation> toCitations(List<SearchHit> hits) {
        List<QueryResponse.Citation> out = new ArrayList<>(hits.size());
        for (SearchHit h : hits) {
            String snippet = h.getText() == null ? ""
                    : h.getText().substring(0, Math.min(280, h.getText().length()));
            out.add(QueryResponse.Citation.builder()
                    .chunkId(h.getChunkId() == null ? null : h.getChunkId().toString())
                    .documentId(h.getDocumentId() == null ? null : h.getDocumentId().toString())
                    .page(h.getPageNumber())
                    .section(h.getSection())
                    .snippet(snippet)
                    .score(h.getScore())
                    .build());
        }
        return out;
    }

    private void persistQueryLog(QueryRequest req, QueryOptimizationService.Optimized opt,
                                 QueryResponse resp, List<SearchHit> hits, String error) {
        try {
            QueryLogEntity entry = QueryLogEntity.builder()
                    .correlationId(MDC.get(CorrelationIdFilter.MDC_KEY))
                    .pipelineVersion("V1")
                    .rawQuery(req.query())
                    .rewrittenQuery(opt == null ? null : opt.rewritten())
                    .answer(resp == null ? null : resp.answer())
                    .vectorHits(resp == null ? 0 : resp.metrics().vectorHits())
                    .keywordHits(resp == null ? 0 : resp.metrics().keywordHits())
                    .finalHits(resp == null ? hits.size() : resp.metrics().finalHits())
                    .embeddingMs(resp == null ? null : resp.metrics().embeddingMs())
                    .retrievalMs(resp == null ? null : resp.metrics().retrievalMs())
                    .rerankMs(resp == null ? null : resp.metrics().rerankMs())
                    .llmMs(resp == null ? null : resp.metrics().llmMs())
                    .totalMs(resp == null ? null : resp.metrics().totalMs())
                    .cacheHit(resp == null ? null : resp.cacheHit())
                    .error(error)
                    .build();
            queryLogs.save(entry);
        } catch (Exception e) {
            log.warn("Failed to persist query log: {}", e.getMessage());
        }
    }

    private QueryResponse rebuildWithCacheFlag(QueryResponse src, boolean cacheHit, long totalMs) {
        QueryResponse.Metrics m = src.metrics();
        return QueryResponse.builder()
                .answer(src.answer())
                .rewrittenQuery(src.rewrittenQuery())
                .expandedQueries(src.expandedQueries())
                .citations(src.citations())
                .metrics(new QueryResponse.Metrics(m.embeddingMs(), m.retrievalMs(), m.rerankMs(), m.llmMs(), totalMs,
                        m.vectorHits(), m.keywordHits(), m.finalHits()))
                .cacheHit(cacheHit)
                .build();
    }

    private String sha(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes());
            return HexFormat.of().formatHex(d);
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }

    public record StreamingResult(
            String rewrittenQuery,
            List<String> expansions,
            List<QueryResponse.Citation> citations,
            QueryResponse.Metrics metrics,
            Flux<String> tokens
    ) {}
}
