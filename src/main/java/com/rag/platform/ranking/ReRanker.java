package com.rag.platform.ranking;

import com.rag.platform.dto.SearchHit;

import java.util.List;

public interface ReRanker {
    /** Returns a re-sorted, possibly truncated list of hits. */
    List<SearchHit> rerank(String query, List<SearchHit> hits, int topK);
}
