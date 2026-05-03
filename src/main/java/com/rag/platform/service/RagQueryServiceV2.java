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
import com.rag.platform.retrieval.StructuredRetriever;
import com.rag.platform.service.cache.CacheService;
import com.rag.platform.service.llm.LlmService;
import com.rag.platform.service.query.QueryOptimizationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;

import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * V2 query orchestrator. Pure SQL retrieval — no embeddings, no vector index.
 *
 *   1. Cache lookup
 *   2. Query optimization (rewrite only — multi-query is less useful for SQL FTS)
 *   3. Structured FTS retrieval scoped by optional documentId / pageNumber
 *   4. Re-rank
 *   5. LLM completion via the same {@link LlmService}
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagQueryServiceV2 {

    private final QueryOptimizationService queryOpt;
    private final StructuredRetriever structured;
    private final ReRankerSelector reRanker;
    private final LlmService llm;
    private final CacheService cache;
    private final QueryLogRepository queryLogs;
    private final AppProperties props;
    private final MetricsRecorder metrics;

    public QueryResponse answer(QueryRequest req) {
        long t0 = System.currentTimeMillis();
        boolean useCache = req.useCache() == null ? props.getCache().isEnabled() : req.useCache();
        String cacheKey = "answerV2:" + sha(req.query() + "|" + req.documentId() + "|" + req.pageNumber());

        if (useCache) {
            QueryResponse cached = cache.get(cacheKey, QueryResponse.class);
            if (cached != null) {
                metrics.recordQuery(System.currentTimeMillis() - t0, true);
                return cached;
            }
        }

        QueryOptimizationService.Optimized opt = queryOpt.optimize(req.query());
        long r0 = System.currentTimeMillis();
        List<SearchHit> hits = structured.search(opt.rewritten(), req.documentId(), req.pageNumber(),
                Math.max(props.getRetrieval().getFinalTopK() * 4, 24));
        long retrievalMs = System.currentTimeMillis() - r0;

        long rr0 = System.currentTimeMillis();
        List<SearchHit> top = reRanker.rerank(opt.rewritten(), hits);
        long rerankMs = System.currentTimeMillis() - rr0;

        int finalK = req.topK() == null ? props.getRetrieval().getFinalTopK() : req.topK();
        if (top.size() > finalK) top = top.subList(0, finalK);

        long l0 = System.currentTimeMillis();
        String answer = top.isEmpty()
                ? "I don't have enough information in the provided documents to answer that."
                : llm.answer(opt.rewritten(), top);
        long llmMs = System.currentTimeMillis() - l0;

        long total = System.currentTimeMillis() - t0;
        QueryResponse resp = QueryResponse.builder()
                .answer(answer)
                .rewrittenQuery(opt.rewritten())
                .expandedQueries(opt.expansions())
                .citations(toCitations(top))
                .metrics(new QueryResponse.Metrics(0, retrievalMs, rerankMs, llmMs, total, 0, hits.size(), top.size()))
                .cacheHit(false)
                .build();

        if (useCache) cache.put(cacheKey, resp);
        metrics.recordQuery(total, false);
        persistLog(req, opt, resp);
        return resp;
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

    private void persistLog(QueryRequest req, QueryOptimizationService.Optimized opt, QueryResponse resp) {
        try {
            queryLogs.save(QueryLogEntity.builder()
                    .correlationId(MDC.get(CorrelationIdFilter.MDC_KEY))
                    .pipelineVersion("V2")
                    .rawQuery(req.query())
                    .rewrittenQuery(opt == null ? null : opt.rewritten())
                    .answer(resp.answer())
                    .vectorHits(0)
                    .keywordHits(resp.metrics().keywordHits())
                    .finalHits(resp.metrics().finalHits())
                    .retrievalMs(resp.metrics().retrievalMs())
                    .rerankMs(resp.metrics().rerankMs())
                    .llmMs(resp.metrics().llmMs())
                    .totalMs(resp.metrics().totalMs())
                    .cacheHit(false)
                    .build());
        } catch (Exception e) {
            log.warn("Failed to persist V2 query log: {}", e.getMessage());
        }
    }

    private String sha(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes()));
        } catch (Exception e) { return Integer.toHexString(s.hashCode()); }
    }
}
