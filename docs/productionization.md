# Productionizing DocuMind

DocuMind is currently a **proof of concept**. It is functionally complete and runs as a single instance on a laptop. This guide lists what has to change before it handles real, confidential documents for many users, roughly in priority order. Each section states the current state, the target, and concrete changes that fit the existing design.

| Area | Current state | Production target | Priority |
| --- | --- | --- | --- |
| Access control | None | OIDC plus document-level authorisation | P0 |
| Secrets | `.env` / environment variables | Secret manager with rotation | P0 |
| Data governance | Text sent to the LLM provider configured in `.env` | Approved provider and data classification policy | P0 |
| Persistence | In memory plus local files | PostgreSQL plus object storage | P0 |
| Execution | Synchronous HTTP | Asynchronous jobs, idempotent and resumable | P1 |
| Retrieval | BM25 | Hybrid BM25 plus vectors, OCR | P1 |
| Observability | Logs plus trace API | Metrics, distributed tracing, alerting, cost tracking | P1 |
| Quality | Structural and citation validators | Evaluation harness, semantic support checks, human review | P1 |
| Delivery | `java -jar` | Container, CI/CD, IaC, scanning | P1 |

## 1. Security and access control

**Current state:** every endpoint is anonymous. Anyone who can reach the port can upload, read, delete and investigate. Swagger UI is public.

- **Authentication.** Add `spring-boot-starter-oauth2-resource-server` and validate JWTs from the corporate IdP (OIDC). Reject anonymous calls except `/actuator/health`.
- **Authorisation.**
  - Roles: `READER` can investigate and read; `CONTRIBUTOR` can also upload; `ADMIN` can also delete and see all investigations.
  - Store an owner and an access-control list (ACL), or tenant ID, per document.
  - **Apply the ACL inside the Researcher.** Pass only permitted `documentIds` to `ResearchInput`, so evidence from documents the caller may not see can never be retrieved, cited or sent to the LLM.
  - Investigations inherit the caller's identity. Restrict `GET /api/investigations` to the caller's own items.
- **Swagger and OpenAPI.** Disable these in production (`springdoc.api-docs.enabled=false`, `springdoc.swagger-ui.enabled=false`) or put them behind authentication.
- **Transport.** TLS only (terminated at the ingress or load balancer), HSTS, and strict CORS. The API is server-to-server or same-origin.
- **Upload hardening.**
  - Keep the size limit and the extension/MIME allow-list (both exist today).
  - Add malware scanning (e.g. ClamAV or a cloud scanning service) before extraction.
  - Run Tika with a time limit and resource limits; consider a separate extraction worker to isolate parser exploits.
- **Rate limiting.** Limit per user and per tenant, for example with Bucket4j or at the API gateway, to protect the LLM quota and prevent cost abuse.
- **Prompt-injection defence in depth.**
  - Already in place: documents are marked as untrusted data in the prompts, the LLM can only reference evidence IDs created by code, and citations are verified against storage.
  - Add: strip or flag instruction-like patterns in passages, set output length limits, and never give agents tools with side effects without human approval.
- **Secrets.**
  - Move `LLM_API_KEY` to a secret manager (GCP Secret Manager, Vault, AWS Secrets Manager) and inject it at runtime. Rotate it regularly.
  - `SecretRedactor` already removes keys from errors, traces and logs. Keep the redaction tests.
  - **Before sharing or zipping the project folder, delete `.env`, `data/` and `target/`.** The folder is not a git repository, so `.gitignore` does not protect it.

## 2. Data governance and compliance

- **Classification gate.** Document passages and questions are sent to the configured LLM provider. Before processing confidential data:
  - use an enterprise-approved endpoint (e.g. Vertex AI in your own GCP project, Azure OpenAI or an internal gateway) with a no-training / zero-retention agreement;
  - block uploads above the permitted classification.
- **Data residency.** Pin the region of the LLM endpoint and of storage.
- **Retention.** Configurable retention for uploaded files, extracted text, investigations and traces, with scheduled purge jobs. Deleting a document must cascade to its chunks, its index entries and (optionally) the investigations that cite it.
- **Audit log.** Record an append-only event for who uploaded, deleted and investigated what, and when. The correlation ID already ties requests, logs and traces together; also persist it with the actor.
- **PII.** Optionally redact or pseudonymise PII before passages are sent to the LLM. Keep the original text for citation verification.

## 3. Persistence and storage

**Current state:** document metadata, chunks, the BM25 index, investigations and traces are in memory. Uploaded files are in `./data/uploads` and are re-indexed at startup. Everything except the files is lost on restart, and only one instance is possible.

| Data | Target store | Notes |
| --- | --- | --- |
| Original files | Object storage (GCS / S3 / Azure Blob) | Versioned and encrypted (CMEK if required) |
| Document metadata, chunks | PostgreSQL | Replace `DocumentRepository`; schema migrations with Flyway |
| Keyword index | PostgreSQL full-text search (`tsvector`) or OpenSearch | Replaces the in-memory BM25 behind the `DocumentRetriever` interface |
| Vector index | `pgvector` (or a managed vector DB) | See §4 |
| Investigations, reports, traces | PostgreSQL (JSONB for report and trace) | Replace `InvestigationRepository`; enables history, search and audit |

The repository interfaces and the `DocumentRetriever` abstraction already separate storage from the agents, so this change does not touch agent logic.

## 4. Retrieval quality and scale

- **Hybrid retrieval.** Combine BM25 with embedding similarity (reciprocal rank fusion) to catch paraphrases. Keep the deterministic contract: the Researcher still returns verbatim stored chunks with code-assigned evidence IDs.
- **Re-ranking.** Optionally add a cross-encoder or LLM re-ranker over the top 30–50 candidates.
- **OCR.** Scanned PDFs currently yield no text. Add Tesseract (Tika OCR) or a cloud document-AI service, and flag OCR-derived text in the evidence metadata.
- **Structure-aware chunking.** Chunk by headings, tables and sections, and keep section titles as metadata for better citations. DOCX page numbers can be approximated from rendered output if needed.
- **Multilingual.** Language-specific analysers or stemming; the current stop-word list is English only.
- **Large collections.** Pre-filter by metadata (tenant, date, tags) before ranking; paginate the documents API.

## 5. Execution model, scaling and resilience

**Current state:** `POST /api/investigations` blocks for the whole pipeline (seconds to about a minute) and runs on one instance.

```mermaid
sequenceDiagram
    participant C as Client
    participant API as DocuMind API
    participant Q as Job queue
    participant W as Worker
    participant DB as PostgreSQL
    C->>API: POST /api/investigations (Idempotency-Key)
    API->>DB: insert CREATED
    API->>Q: enqueue investigationId
    API-->>C: 202 Accepted + Location
    W->>Q: poll
    W->>DB: PLANNING → RESEARCHING → ANALYZING → REPORTING (checkpoint after each agent)
    C->>API: GET /api/investigations/{id} (or SSE stream)
    API-->>C: status / partial trace / final report
```

- **Asynchronous jobs.**
  - Return `202 Accepted`. Run agents in workers fed from a queue (Pub/Sub, SQS, RabbitMQ or a Postgres-backed queue).
  - Stream progress to the client with Server-Sent Events, or let it poll.
  - Use `Idempotency-Key` to avoid duplicate runs.
- **Checkpointing.** Persist each agent's validated output, so a worker crash resumes from the last completed agent instead of starting over. The pipeline already has typed hand-offs, which makes this simple.
- **Stateless API instances.** After §3 the API holds no state and can scale horizontally behind a load balancer.
- **LLM quota management.**
  - Use a global rate limiter and concurrency cap per provider key.
  - Honour `Retry-After` on 429 responses. Today this is an exponential backoff of 1 s ×2 capped at 15 s, 3 attempts.
  - Add a circuit breaker (Resilience4j) so an outage fails fast.
- **Model fallback.** On `LLM_UNAVAILABLE` or a timeout, optionally switch to a secondary model or provider, and record it in the trace.
- **Parallel sub-questions.** Research is cheap. Analysis per sub-question group could run in parallel with a final merge step if latency matters.
- **Timeouts.** Set an overall deadline per investigation in addition to the 90 s per LLM call.

## 6. Quality and evaluation

**Current state:**
- validators enforce structure, limits and referential integrity;
- citations are verified to exist verbatim in storage;
- the evidence assessment is capped by coverage.

Citations are **not** checked for semantic support.

- **Golden evaluation set.** Build 50–200 representative questions over representative documents with expected findings, conflicts and the correct "insufficient" cases. Run them in CI against a pinned model and track:
  - sub-question coverage,
  - retrieval recall@K,
  - finding precision,
  - conflict detection rate,
  - false-sufficient rate,
  - citation support rate.
- **Semantic support check.** Add a verifier step, either an NLI model or a small LLM judge, that checks each `(statement, cited passage)` pair. Mark findings as `SUPPORTED`, `PARTIAL` or `UNSUPPORTED`, and demote or remove unsupported ones. This fits naturally as a validator after the Analyst.
- **Regression gates.** Fail the build when metrics drop below thresholds after a prompt, model or retrieval change. Version the prompt files (`src/main/resources/prompts/*.md`) and record the prompt version in the trace.
- **Human in the loop.** For high-stakes use, add a review state (`PENDING_REVIEW`) where a reviewer accepts or rejects findings and conflicts before the report is released. Store reviewer decisions as training and evaluation data.
- **Model pinning.** Pin exact model versions in production and validate new models against the golden set before switching.

## 7. Observability and cost

- **Metrics (Micrometer, exported to Prometheus or Cloud Monitoring):**
  - investigations by status;
  - per-agent duration, attempts and failures by error code;
  - LLM latency;
  - token usage by model;
  - evidence count, conflict count and assessment distribution.
- **Distributed tracing (OpenTelemetry):** one span per agent and per LLM call, linked to the existing correlation ID.
- **Structured JSON logs** that include `correlationId` and `investigationId`. Never log passages or prompts at INFO in production.
- **Cost tracking:** multiply the token usage per call (already captured) by the model price. Set budgets and alerts per tenant.
- **Alerts:**
  - `LLM_UNAVAILABLE` rate,
  - p95 investigation latency,
  - retry exhaustion rate,
  - a sudden rise in `INSUFFICIENT` (which can indicate retrieval or extraction regressions),
  - 5xx rate.
- **Dashboards and runbooks:** see §10.

## 8. Build, deployment and supply chain

- **Container.** Build with `./mvnw spring-boot:build-image` (Buildpacks) or a multi-stage Dockerfile on a Java 21 JRE base. Run as non-root with a read-only file system except a temp directory.
- **Runtime.** Cloud Run or Kubernetes. Configure liveness and readiness on `/actuator/health/liveness` and `/actuator/health/readiness`, and graceful shutdown (`server.shutdown=graceful`).
- **Configuration.** Use environment-specific profiles. Keep all thresholds in `application.yml` as they are now, externalised per environment.
- **CI/CD.**
  - `./mvnw -B clean verify` (unit and integration tests, no network);
  - golden-set evaluation (§6);
  - dependency and CVE scanning (OWASP Dependency-Check or Snyk), SBOM generation (CycloneDX) and container scanning;
  - secret scanning;
  - signed images;
  - progressive rollout.
- **Infrastructure as code.** Terraform for storage buckets, the database, secrets, service accounts with least privilege, and networking.

## 9. API evolution

- Version the API (`/api/v1/...`) and publish `docs/openapi.json` from CI.
- Add pagination and filtering to the list endpoints.
- Add `DELETE /api/investigations/{id}` and export endpoints for Markdown, PDF and JSON.
- Use problem details (RFC 9457) as the error format. The current `ErrorResponse` maps almost one-to-one.

## 10. Operations runbook (starter)

| Symptom | Likely cause | Action |
| --- | --- | --- |
| Many `503 LLM_UNAVAILABLE` with "(rate limited or quota exhausted)" | Provider quota exhausted (e.g. `gemini-helium` free tier ≈ 20 requests/day) | Raise the quota, switch `LLM_MODEL`, enable fallback |
| `503` with "(check LLM_API_KEY)" | Key revoked or rotated | Update the secret and restart or reload |
| `503` with "(unknown model? check LLM_MODEL)" | Model renamed or retired | Update `LLM_MODEL` |
| `422 INVALID_LLM_OUTPUT` / `AGENT_OUTPUT_INVALID` spikes | Model or prompt drift | Check the trace `failedAttempts`, pin the model, run the golden set |
| Sudden rise in `INSUFFICIENT` reports | Extraction failure (scanned PDFs), retrieval regression, wrong `documentIds` | Check `characterCount` and `chunkCount` of documents; check the researcher warnings in the trace |
| Investigation is slow | LLM latency | Check per-agent `durationMs` in the trace; consider a faster model or async execution |

Every response carries `X-Correlation-Id`. Search the logs for it to see the complete agent-by-agent story.

## 11. Production readiness checklist

- [ ] OIDC authentication and role-based authorisation; document ACLs enforced in the Researcher
- [ ] Swagger disabled or protected; TLS; CORS restricted; rate limits
- [ ] Secret manager; no `.env` in images or archives; key rotation
- [ ] Approved LLM endpoint with a data-processing agreement; data classification gate
- [ ] PostgreSQL + Flyway, object storage, retention and purge jobs, audit log
- [ ] Asynchronous execution with checkpoints, idempotency, overall deadline
- [ ] Circuit breaker, quota-aware rate limiting, model fallback
- [ ] Metrics, OpenTelemetry tracing, dashboards, alerts, cost budgets
- [ ] Golden evaluation set in CI; semantic citation support check; model pinning
- [ ] Container image scanned and signed; SBOM; IaC; staged rollout
- [ ] Runbook reviewed; on-call ownership defined

## 12. Roadmap

```mermaid
flowchart LR
    subgraph P1["Phase 1 - Secure foundation"]
        A1[OIDC + RBAC + ACLs]
        A2[Secret manager]
        A3[PostgreSQL + object storage]
        A4[Container + CI/CD]
    end
    subgraph P2["Phase 2 - Scale and operate"]
        B1[Async jobs + checkpoints]
        B2[Metrics / OTel / cost]
        B3[Circuit breaker + model fallback]
        B4[Retention + audit]
    end
    subgraph P3["Phase 3 - Better answers"]
        C1[Hybrid BM25 + pgvector]
        C2[OCR + structure-aware chunking]
        C3[Golden-set evaluation]
        C4[Semantic citation verification]
    end
    subgraph P4["Phase 4 - Collaboration"]
        D1[Human-in-the-loop review]
        D2[Parallel sub-question analysis]
        D3[Dynamic re-planning / delegation]
        D4[Web UI, MCP tools]
    end
    P1 --> P2 --> P3 --> P4
```

Throughout every phase, keep the core guarantees:
- evidence is retrieved by code and quoted verbatim;
- the LLM can only cite IDs that exist;
- every agent step is validated and traced;
- the system says "insufficient" rather than guessing.
