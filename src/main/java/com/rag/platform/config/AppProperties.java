package com.rag.platform.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/**
 * Strongly-typed configuration properties for the entire RAG platform.
 *
 * Bound from application.yml under the {@code rag.*} prefix.
 */
@Data
@Configuration
@ConfigurationProperties(prefix = "rag")
public class AppProperties {

    private Cache cache = new Cache();
    private Async async = new Async();
    private S3 s3 = new S3();
    private PgVector pgvector = new PgVector();
    private HuggingFace huggingface = new HuggingFace();
    private Groq groq = new Groq();
    private Ocr ocr = new Ocr();
    private Chunking chunking = new Chunking();
    private Retrieval retrieval = new Retrieval();
    private Rerank rerank = new Rerank();
    private Query query = new Query();

    @Data
    public static class Cache {
        private boolean enabled = true;
        /** redis | inmemory */
        private String type = "redis";
        private long ttlSeconds = 3600;
    }

    @Data
    public static class Async {
        /** kafka | executor */
        private String type = "executor";
        private Executor executor = new Executor();
        private Kafka kafka = new Kafka();

        @Data public static class Executor {
            private int corePoolSize = 8;
            private int maxPoolSize = 32;
            private int queueCapacity = 500;
        }
        @Data public static class Kafka {
            private String ingestTopic = "rag.ingest";
        }
    }

    /**
     * AWS S3 (or S3-compatible) configuration.
     *
     * For real AWS, set {@code region} + credentials (or rely on the default credentials chain
     * — env vars, instance profile, etc.) and leave {@code endpoint} blank.
     *
     * For S3-compatible servers (LocalStack, MinIO, Cloudflare R2, Wasabi, Supabase Storage S3 API)
     * set {@code endpoint} to the service URL and typically {@code pathStyleAccess = true}.
     */
    @Data
    public static class S3 {
        private String region = "us-east-1";
        private String accessKey;
        private String secretKey;
        private String endpoint;             // optional override
        private boolean pathStyleAccess = false;
        private String bucket;
    }

    /**
     * pgvector configuration. The vector column is provisioned on the {@code chunks} table by
     * {@link SchemaInitializer} using {@code dims} dimensions and {@code distance} operator family.
     */
    @Data
    public static class PgVector {
        private int dims = 1024;             // bge-m3
        /** cosine | l2 | inner */
        private String distance = "cosine";
        /** hnsw | ivfflat */
        private String indexType = "hnsw";
        private int hnswM = 16;
        private int hnswEfConstruction = 64;
        private int ivfflatLists = 100;
    }

    @Data
    public static class HuggingFace {
        private String baseUrl;
        private String apiKey;
        private String embeddingModel;
        private long timeoutMs = 60000;
        private int maxRetries = 3;
    }

    @Data
    public static class Groq {
        private String baseUrl;
        private String apiKey;
        private String model;
        private long timeoutMs = 60000;
        private double temperature = 0.2;
        private int maxTokens = 1024;
    }

    @Data
    public static class Ocr {
        private String datapath;
        private String language = "eng";
        private int minTextLengthForSkipOcr = 200;
        private int dpi = 300;
    }

    @Data
    public static class Chunking {
        private int targetTokens = 380;
        private int maxTokens = 512;
        private int overlapTokens = 64;
        private int minTokens = 64;
        private boolean sentenceSplit = true;
    }

    @Data
    public static class Retrieval {
        private int vectorTopK = 30;
        private int keywordTopK = 30;
        private int finalTopK = 8;
        private double vectorWeight = 0.65;
        private double keywordWeight = 0.35;
    }

    @Data
    public static class Rerank {
        private boolean enabled = true;
        /** llm | heuristic */
        private String type = "llm";
        private int topK = 8;
    }

    @Data
    public static class Query {
        private int multiQueryCount = 3;
        private boolean expansionEnabled = true;
        private boolean rewriteEnabled = true;
    }
}
