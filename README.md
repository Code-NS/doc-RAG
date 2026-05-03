# RAG Platform (Java / Spring Boot)

Production-grade Retrieval-Augmented-Generation platform implemented **entirely in Java**.

## Stack

- **Java 21 + Spring Boot 3.3**
- **Postgres on Supabase** (Spring Data JPA + JdbcTemplate for vector ops)
- **pgvector** — vector storage and ANN search (HNSW, cosine) directly in Postgres
- **AWS S3** (or any S3-compatible: R2, Wasabi, LocalStack, Supabase Storage S3 API)
- OCR: **Tess4J** with image preprocessing (denoise, binarize, upscale) + OpenNLP language detection
- Embeddings: **Hugging Face** Inference API (`BAAI/bge-m3`, 1024-dim)
- LLM: **Groq** Chat Completions (`llama-3.1-8b-instant`)
- Cache: **Redis** with **Caffeine** in-memory fallback
- Async: **Kafka** with **`ExecutorService`** fallback
- Hybrid retrieval: pgvector cosine ANN  +  Postgres FTS / BM25-style `ts_rank_cd`
- Observability: Micrometer + Prometheus, Brave tracing, JSON logs, MDC correlation IDs

## Pipelines

### V1 — Unstructured + Vector RAG
1. Upload → S3
2. Detect file type (PDF / DOCX) — PDF text extraction with **OCR fallback** (per page)
3. Image preprocessing → Tesseract OCR for scanned pages
4. Semantic chunking (paragraph + sentence aware) with overlap
5. Persist chunks to Postgres
6. Embed with `bge-m3`, write into `chunks.embedding` (pgvector)
7. Query → query optimization (rewrite + expand + multi-query) → hybrid retrieval → re-rank → Groq answer (with **SSE streaming**)

### V2 — Structured / Vector-less RAG
1. Upload → S3
2. PageIndex-style structured extraction (heading detection)
3. Persist hierarchical sections in `structured_data` table
4. Query → Postgres FTS over heading+body, optional page filter → re-rank → Groq answer

## Run

### Option A — Supabase + AWS S3 (production-ish)

```bash
cp .env.example .env
# fill DB_URL/DB_USERNAME/DB_PASSWORD with Supabase pooler credentials
# fill AWS_* and S3_BUCKET
# fill HF_API_KEY and GROQ_API_KEY

docker compose up -d redis kafka          # local Redis + Kafka only
mvn spring-boot:run
```

The `pgvector` extension is enabled automatically on first boot via `SchemaInitializer`. Make sure the Postgres role has `CREATE EXTENSION` privileges (Supabase users do by default).

### Option B — Fully local (offline dev)

```bash
docker compose up -d                       # postgres + redis + kafka
# DB_URL=jdbc:postgresql://localhost:5432/postgres?sslmode=disable
# point S3 at LocalStack or use a pre-created AWS sandbox bucket
mvn spring-boot:run
```

Tesseract language data must be present at `TESS_DATA_PATH` (e.g. `brew install tesseract tesseract-lang`).

## API surface

### V1 (vector RAG)
- `POST /api/v1/upload` (multipart) → returns `documentId`, async pipeline started
- `POST /api/v1/query` → JSON answer with citations + metrics
- `POST /api/v1/query/stream` → Server-Sent Events: `meta` event then `token` deltas then `done`
- `GET  /api/v1/documents/{id}` → status

### V2 (structured RAG)
- `POST /api/v2/upload`
- `POST /api/v2/query`     (supports `documentId` + `pageNumber` filters)
- `GET  /api/v2/documents/{id}`

### Cross-cutting
- `DELETE /api/document/{id}` → clears S3 object, Postgres rows (chunks/extracted_text/structured_data/metadata), pgvector embeddings, and the cached query namespace.
- `GET /actuator/health`, `GET /actuator/prometheus`
- OpenAPI UI: `/swagger-ui.html`

## Project layout

```
com.rag.platform
├── client/        # HF, Groq HTTP clients (WebClient)
├── config/        # Spring config beans (S3Config, SchemaInitializer, etc.)
├── controller/    # REST controllers
├── dto/           # request/response DTOs
├── entity/        # JPA entities
├── exception/     # error handling
├── observability/ # MDC filter, Micrometer recorder
├── pipeline/      # async orchestration (Kafka + Executor)
├── ranking/       # BM25, re-rankers
├── repository/    # Spring Data repositories
├── retrieval/     # vector / keyword / hybrid / structured retrievers
├── service/       # core domain services (incl. S3StorageService, VectorIndexService)
└── util/          # PDF, DOCX, image, tokens, language
```

## Hard requirements compliance

| Requirement                              | Implementation                                                |
| ---------------------------------------- | ------------------------------------------------------------- |
| 100% Java                                | All modules in `src/main/java`                                |
| AWS S3 via Java SDK                      | `S3StorageService` (AWS SDK v2)                               |
| Supabase Postgres via JPA                | `*Repository` + entities                                      |
| pgvector for vectors                     | `VectorIndexService` + `VectorRetriever` (JdbcTemplate)       |
| OCR via Tess4J                           | `OcrService` + `ImagePreprocessor`                            |
| HF embeddings (`bge-m3`)                 | `HuggingFaceClient`                                           |
| Groq LLM (`llama-3.1-8b-instant`)        | `GroqClient` + `LlmService`                                   |
| Hybrid search (vector + BM25-like)       | `HybridRetriever` + `BM25Scorer`                              |
| Query optimization                       | `QueryOptimizationService` (rewrite / expand / multi-query)   |
| Re-ranking                               | `LlmReRanker` + `HeuristicReRanker`                           |
| Streaming                                | SSE via `SseEmitter` + Groq `Flux` stream                     |
| Caching                                  | `RedisCacheService` / `InMemoryCacheService`                  |
| Async                                    | `KafkaPipelineRunner` / `ExecutorPipelineRunner`              |
| Observability                            | `CorrelationIdFilter`, Micrometer, Prometheus, JSON logs      |

See inline JavaDoc inside each class for design notes.
