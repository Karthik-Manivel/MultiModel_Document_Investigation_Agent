# DocuMind

Multi-agent document investigation system built with Java 21, Spring Boot and Spring AI.

You upload documents (PDF, DOCX, TXT) and ask an investigation question. Four specialised agents then plan the investigation, retrieve evidence, analyse it, and write a structured report. Every finding, every conflict and every narrative claim must cite document passages that the system has retrieved and verified. Citations that are invalid or unverified are removed, and a report without valid citations is rejected and retried. DocuMind surfaces conflicting evidence instead of hiding it, and it says so explicitly when the documents cannot answer the question. Every agent step is traced.

## Documentation

| Document | Contents |
| --- | --- |
| [docs/getting-started.md](docs/getting-started.md) | Step-by-step local setup: prerequisites, API key, build, run (CLI, jar, IntelliJ), first investigation, troubleshooting |
| [docs/api-reference.md](docs/api-reference.md) | Every endpoint, with real request/response examples, error codes and schemas |
| [docs/openapi.json](docs/openapi.json) | OpenAPI 3.1 specification exported from the running service (also served live at `/v3/api-docs`) |
| [docs/specification.md](docs/specification.md) | Service specification: requirements, design decisions, agent contracts, data model, state machines, assessment rules, failure matrix, mocked components and assumptions, traceability |
| [docs/productionization.md](docs/productionization.md) | What to change for production: security, data governance, persistence, retrieval, async execution, observability, evaluation, deployment, plus a roadmap |
| [docs/demo/large-documents/](docs/demo/large-documents/README.md) | **Demo evidence:** real API captures for a 14-page PDF + DOCX investigation with conflicts, an insufficient-evidence run and an agent failure |
| [samples/large/](samples/large/README.md) | The large fictional sample documents and the facts planted in them |

## Tech stack

| Component | Technology |
| --- | --- |
| Language | Java 21 |
| Framework | Spring Boot 4.2.1 (Spring Web MVC, Validation, Actuator) |
| LLM integration | Spring AI 2.1.1: Google GenAI (Gemini) or OpenAI |
| Document extraction | Apache Tika 4.0.0 (PDF, DOCX, TXT) via `spring-ai-tika-document-reader` |
| API documentation | springdoc-openapi 3.3.0 |
| Build | Maven (wrapper included) |
| Testing | JUnit 5, Mockito, AssertJ (`spring-boot-starter-*-test`) |

## Prerequisites

- Java 21
- No Maven install is needed. Use the included `./mvnw`.
- A Gemini (or OpenAI) API key for investigations. Tests and document upload work without one.
- `curl` and `python3` for the helper and demo scripts (optional).

For a full walkthrough, see [docs/getting-started.md](docs/getting-started.md).

## LLM credentials (environment variables)

API keys are never hardcoded. The application reads these variables:

| Variable | Required | Values / default |
| --- | --- | --- |
| `LLM_PROVIDER` | no | `google-genai` (Gemini, default), `openai`, or `none` (start without an LLM). Any other value fails startup. |
| `LLM_API_KEY` | yes, unless `LLM_PROVIDER=none` | Your Gemini or OpenAI API key |
| `LLM_MODEL` | no | Default `gemini-helium` (Gemini) or `gpt-5.4-mini` (OpenAI) |
| `LLM_TEMPERATURE` | no | Default `0.1` |

Use any one of these options to provide them:

**Option 1: interactive prompt (recommended).** The script asks for the provider, model, and API key, with the key input hidden. It saves them to `.env` (git-ignored, file mode `600`) and keeps any other settings already in that file.

```bash
./scripts/setup-env.sh
```

**Option 2: export in your shell** (works in zsh and bash; the key is not echoed or saved to shell history)

```bash
export LLM_PROVIDER=google-genai
export LLM_MODEL=gemini-helium
printf 'API key: '; read -rs LLM_API_KEY; echo; export LLM_API_KEY
```

**Option 3: copy the template** and edit it. Use `KEY=value` with no quotes.

```bash
cp .env.example .env
```

Notes:

- `.env` is loaded through `spring.config.import=optional:file:.env[.properties]`, relative to the working directory, so start the app from the project root.
- Real OS environment variables take precedence over values in `.env`.
- `.env`, `.env.*` (except `.env.example`), `*.pem`, `*.key`, and credential JSON files are listed in `.gitignore`.

### Verify the Gemini key

```bash
./scripts/gemini-smoke-test.sh                       # default prompt
./scripts/gemini-smoke-test.sh "Explain RAG in one sentence"
```

This sends a request to the Gemini Interactions API (`v1beta/interactions`), using the key from the environment or `.env`. The key goes to curl through a temporary header file rather than as a command argument, so it never appears in the process list. The script refuses to run when `LLM_PROVIDER` is not `google-genai`, so a non-Gemini key is never sent to Google.

## Architecture

```mermaid
flowchart LR
    Client([REST client / Swagger UI]) -->|multipart upload| DC[DocumentController]
    Client -->|POST /api/investigations| IC[InvestigationController]
    DC --> DS[DocumentService]
    DS --> ST[(Local file storage)]
    DS --> TP[TikaDocumentParser<br/>page-aware extraction]
    TP --> CH[DocumentChunker]
    CH --> DR[(DocumentRepository<br/>in-memory)]
    CH --> RET[LocalDocumentRetriever<br/>BM25 index]
    IC --> IS[InvestigationService]
    IS --> ORC[InvestigationOrchestrator]
    ORC --> EX[AgentExecutor<br/>retries · traces · redaction]
    EX --> P[1. Investigation Planner]
    EX --> R[2. Evidence Researcher]
    EX --> A[3. Evidence Analyst]
    EX --> G[4. Report Generator]
    P & A & G --> LLM[SpringAiLlmClient<br/>Gemini / OpenAI]
    R --> RET
    G --> CV[CitationValidator]
    ORC --> IR[(InvestigationRepository<br/>reports + traces)]
```

| Package | Responsibility |
| --- | --- |
| `controller` | REST endpoints and `GlobalExceptionHandler` (uniform `ErrorResponse`) |
| `service` | Upload validation and the ingestion pipeline; investigation request defaults and validation |
| `document` | File storage, format detection, page-aware Tika extraction |
| `retrieval` | Chunking, tokenisation, BM25 retrieval |
| `llm` | Spring AI client, timeout, error classification, prompt templates, structured JSON parsing |
| `agent` | The four agents, their input records and LLM output contracts |
| `validation` | Plan, analysis and citation validators (deterministic guards around the LLM) |
| `orchestrator` | Sequential orchestration, shared `InvestigationContext`, retrying `AgentExecutor` |
| `report` | Markdown rendering of the final report |
| `trace` | Correlation-ID filter (`X-Correlation-Id` header ↔ log MDC) |

### Investigation sequence

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant O as Orchestrator
    participant P as Planner
    participant R as Researcher
    participant A as Analyst
    participant G as Report Generator
    participant L as LLM
    C->>O: InvestigationRequest(question, maxSubQuestions, topK, documentIds)
    O->>P: PlanningInput
    P->>L: planner prompt
    L-->>P: JSON plan
    P-->>O: InvestigationPlan (SQ1..SQn, validated, deduplicated)
    O->>R: ResearchInput(plan, topK, documentIds)
    Note over R: deterministic BM25, no LLM
    R-->>O: ResearchResult (evidence E1..En + per-SQ coverage)
    O->>A: AnalysisInput(plan, research)
    alt evidence found
        A->>L: analyst prompt with evidence (untrusted data)
        L-->>A: findings, conflicts, gaps, assessment
    else no evidence
        Note over A: LLM skipped, assessment INSUFFICIENT
    end
    A-->>O: EvidenceAnalysis (only valid evidence IDs kept)
    O->>G: ReportInput(plan, analysis)
    opt supported findings or conflicts exist
        G->>L: report prompt
        L-->>G: narrative sections
    end
    Note over G: citations sanitised and verified, sources built from cited evidence
    G-->>O: InvestigationReport (+ markdown)
    O-->>C: InvestigationResponse + traceUrl
```

## Agents

Each agent implements `Agent<I, O>`, which has a name, an `execute` method, and input/output summaries for the trace. Agents never call one another. The orchestrator passes typed records between them and records every handoff in the shared `InvestigationContext`.

| Agent | Input → Output | LLM | Responsibility and guards |
| --- | --- | --- | --- |
| **Investigation Planner** | `PlanningInput(question, maxSubQuestions)` → `InvestigationPlan` | yes | Identifies the intent and objectives, then splits the question into sub-questions with search keywords. `InvestigationPlanValidator` removes near-duplicates (Jaccard ≥ 0.8), enforces the limit, assigns `SQ1…` and rejects empty plans. |
| **Evidence Researcher** | `ResearchInput(plan, topK, documentIds)` → `ResearchResult` | no | Runs a BM25 search for each sub-question (sub-question text plus its keywords), applies the `min-relevance` threshold, merges duplicate chunks, assigns `E1…`, and records `NO_EVIDENCE` sub-questions as warnings. |
| **Evidence Analyst** | `AnalysisInput(plan, research)` → `EvidenceAnalysis` | yes, only if evidence exists | Produces findings (FACT / INTERPRETATION + confidence HIGH / MEDIUM / LOW), conflicts (side A vs side B, each with citations), evidence gaps and the overall assessment. `EvidenceAnalysisValidator` drops unknown evidence IDs, requires citations on both sides of a conflict, adds gaps for unanswered sub-questions, and caps the assessment by evidence coverage. |
| **Report Generator** | `ReportInput(plan, analysis)` → `InvestigationReport` | yes, only if findings or conflicts exist | Writes the narrative sections. `CitationValidator` normalises `[E1, E3]` to `[E1][E3]`, removes unknown IDs, and checks that every cited source exists (document, chunk, page, exact passage). If the narrative cites nothing valid, the step is retried. Sources are built only from evidence that is actually cited. The insufficient-evidence wording is enforced deterministically. |

### Evidence assessment

| Value | Meaning |
| --- | --- |
| `SUFFICIENT` | Every sub-question is covered by at least one validated, cited finding or conflict. Conflicts can still exist: they are reported, not resolved. |
| `PARTIALLY_SUFFICIENT` | Some sub-questions are unanswered, or the analyst rated the evidence lower than full coverage would allow (for example because of material gaps) |
| `INSUFFICIENT` | No sub-question has supported evidence. The report says so and draws no conclusions. |

The analyst's assessment is capped by coverage: the LLM cannot claim `SUFFICIENT` when sub-questions have no evidence. A warning is added to the trace when the assessment is lowered. Always read the `conflicts` array and the `CONFLICTING_EVIDENCE` sub-question statuses as well as the assessment. The exact rules are in [specification §8.3](docs/specification.md#83-evidence-assessment-rules).

## Design decisions

| Decision | Why |
| --- | --- |
| **Central orchestrator with a fixed sequential pipeline** (Planner → Researcher → Analyst → Report Generator) | Investigation has a natural order. A fixed pipeline with typed hand-offs is deterministic, easy to trace and easy to test. Agents never call each other. |
| **Deterministic Researcher (BM25, no LLM)** | Evidence must be real. Passages are verbatim stored chunks with code-assigned IDs, so evidence cannot be invented. No embeddings model or vector DB is needed. |
| **LLM used only for planning, analysis and narrative; structure assembled by code** | Question statuses, findings, conflicts, sources and Markdown are built deterministically from validated data |
| **Validators around every LLM step** | They enforce structure, limits and referential integrity. Invalid output is retried, not trusted. |
| **No LLM call when there is nothing to ground** | The insufficient-evidence path is deterministic, so it cannot hallucinate |
| **Gemini via Spring AI, OpenAI or `none` selectable** | A standard abstraction; the provider is switched by configuration only |
| **Retries owned by `AgentExecutor`** | Every attempt and backoff is visible in the trace |
| **In-memory repositories + local file storage; synchronous API** | Zero-setup proof of concept. See [productionization](docs/productionization.md) for the production design. |

Alternatives that were considered, and their consequences, are listed in [specification §6.1](docs/specification.md#61-design-decisions).

## Resilience and failure handling

```mermaid
flowchart TD
    S[AgentExecutor.execute] --> T{attempt succeeds?}
    T -->|yes| OK[AgentTrace SUCCESS<br/>attempts, retryCount, tokens, warnings]
    T -->|no| C{retryable?<br/>timeout · 429 · 5xx · malformed JSON · invalid output}
    C -->|yes, attempts left| B[exponential backoff<br/>1s ×2, max 15s] --> T
    C -->|no, or exhausted| F[AgentTrace FAILED<br/>failedAttempts with redacted messages]
    F --> SK[downstream agents marked SKIPPED]
    SK --> R[Investigation FAILED, saved with trace<br/>HTTP error with investigationId + failedAgent]
```

- Spring AI's own retry is disabled (`spring.ai.retry.max-attempts: 1`), so every attempt is visible in DocuMind's trace.
- LLM calls run with a timeout (`LLM_TIMEOUT`, default 90 s). Provider errors are classified: 408/504 → `LLM_TIMEOUT`; 429/5xx → retryable; other 4xx (bad key, unknown model) → permanent, with a hint.
- Malformed JSON and schema violations (`StructuredOutputParser` + Jakarta validation) are retryable `INVALID_LLM_OUTPUT` / `AGENT_OUTPUT_INVALID` failures.
- Secrets (API keys, bearer tokens) are redacted from error messages, traces and logs (`SecretRedactor`).
- Retrieved passages are placed in prompts as **untrusted data**. Prompts tell the model to ignore instructions inside documents, and validators accept only evidence IDs that exist.

## Configuration

All settings are in `src/main/resources/application.yml`.

| Variable / property | Default | Purpose |
| --- | --- | --- |
| `LLM_PROVIDER` | `google-genai` | `google-genai`, `openai` or `none` |
| `LLM_API_KEY` | (none) | Provider API key (env or `.env` only) |
| `LLM_MODEL` | `gemini-helium` / `gpt-5.4-mini` | Chat model |
| `LLM_TEMPERATURE` | `0.1` | Sampling temperature |
| `LLM_TIMEOUT` | `90s` | Timeout per LLM call |
| `AGENT_MAX_ATTEMPTS` | `3` | Attempts per agent (initial + retries) |
| `DOCUMIND_STORAGE_DIR` | `./data/uploads` | Where uploaded files are stored (git-ignored) |
| `documind.retrieval.chunk-size` / `chunk-overlap` | `1000` / `150` | Chunking, in characters |
| `documind.retrieval.default-top-k` | `5` | Passages per sub-question |
| `documind.retrieval.min-relevance` | `0.25` | Minimum weighted query-term coverage for a passage to count as evidence |
| `documind.investigation.default-max-sub-questions` | `5` | Planner limit |
| `documind.storage.max-file-size` | `20MB` | Upload limit (413 above) |

> **Model choice:**
> - Slow "thinking" models can exceed `LLM_TIMEOUT`. In testing, `gemini-4-hydrogen` took about 70 s to answer a one-word prompt, so planner calls timed out. If you use a slow model, raise `LLM_TIMEOUT`.
> - `gemini-helium` answers in under 1 s, but its free tier allows only about 20 requests per day. An investigation makes up to 3 LLM calls, plus retries.
> - `gemini-3.5-flash-lite` took about 1.5–3 s per call and was used for the [large-document demo](docs/demo/large-documents/README.md).
> - A `429 ... (rate limited or quota exhausted)` error means you should switch `LLM_MODEL` or wait.

## Run

```bash
./scripts/setup-env.sh          # once: stores provider, model and key in .env (key hidden)
./mvnw spring-boot:run          # from the project root, so .env is found
# or: ./mvnw -B clean package && java -jar target/documind-0.0.1-SNAPSHOT.jar
```

- Swagger UI: <http://localhost:8080/swagger-ui.html>
- OpenAPI JSON: <http://localhost:8080/v3/api-docs>
- Health: <http://localhost:8080/actuator/health>

If `LLM_API_KEY` is missing, startup fails fast. With `LLM_PROVIDER=none` the app starts and documents can be uploaded, but investigations return `503 LLM_UNAVAILABLE` (the trace shows the Planner as FAILED and the other agents as SKIPPED).

On startup, documents in the storage directory are re-indexed, so earlier uploads survive a restart. Investigations do not; they are kept in memory only.

IntelliJ setup, a different port, a separate storage directory and troubleshooting are covered in [docs/getting-started.md](docs/getting-started.md).

## REST API

The full reference, with real request and response examples for every endpoint and error, is in [docs/api-reference.md](docs/api-reference.md). The machine-readable specification is [docs/openapi.json](docs/openapi.json).

| Method | Path | Description |
| --- | --- | --- |
| `POST` | `/api/documents/upload` | Multipart `file` (PDF/DOCX/TXT). `201` with `DocumentUploadResponse` |
| `GET` | `/api/documents` | List documents |
| `GET` | `/api/documents/{documentId}` | Metadata + content preview |
| `DELETE` | `/api/documents/{documentId}` | Remove the document and its index entries (`204`) |
| `POST` | `/api/investigations` | Run an investigation synchronously. Returns the report |
| `GET` | `/api/investigations` | Investigation summaries, most recent first |
| `GET` | `/api/investigations/{investigationId}` | Investigation details, including the report |
| `GET` | `/api/investigations/{investigationId}/trace` | Execution trace |

Every response carries an `X-Correlation-Id` header. Send your own value to correlate requests with logs.

```bash
curl -F "file=@samples/migration/microservices-migration-assessment.txt" http://localhost:8080/api/documents/upload
```

```json
{"documentId":"doc-a38e522b96d1","filename":"microservices-migration-assessment.txt","status":"INDEXED",
 "contentType":"text/plain","fileSize":2484,"chunkCount":3,"pageNumbersAvailable":false}
```

```bash
curl -H 'Content-Type: application/json' -H 'X-Correlation-Id: my-run-1' http://localhost:8080/api/investigations -d '{
  "question": "What are the technical and financial risks of migrating a monolithic application to microservices?",
  "maxSubQuestions": 4,
  "topK": 4,
  "documentIds": ["doc-a38e522b96d1", "doc-c2984a4827e7"]
}'
```

`maxSubQuestions` (1–10), `topK` (1–20) and `documentIds` are optional. Without `documentIds`, all documents are searched.

The response has the form `{investigationId, status, question, evidenceAssessment, durationMs, traceUrl, report}`. The `report` contains `executiveSummary`, `investigationScope`, `investigationQuestions`, `keyFindings`, `detailedAnalysis`, `conflicts`, `evidenceGaps`, `conclusion`, `evidenceAssessment`, `sources`, `limitations` and a rendered `markdown` version. Each source looks like this:

```json
{"evidenceId":"E2","documentId":"doc-04f3e1d762f5","documentName":"independent-audit-report.pdf","pageNumber":2,
 "pageLabel":"Page 2","chunkId":"doc-04f3e1d762f5-c0002","passage":"The audit found that total spending ...","relevanceScore":0.83,"verified":true}
```

### Errors

All errors use one format:

```json
{"timestamp":"…","status":503,"error":"Service Unavailable","code":"LLM_TIMEOUT",
 "message":"Investigation inv-60fe92bc4b6f failed: Investigation Planner failed: LLM call 'investigation-planning' exceeded the 90 s timeout (documind.llm.timeout)",
 "path":"/api/investigations","correlationId":"demo-success","investigationId":"inv-60fe92bc4b6f",
 "failedAgent":"Investigation Planner","details":["Execution trace: /api/investigations/inv-60fe92bc4b6f/trace"]}
```

| Code | HTTP | When |
| --- | --- | --- |
| `INVALID_REQUEST` | 400 | Bean-validation failures (e.g. blank question), malformed JSON |
| `INVALID_DOCUMENT` | 400 | Empty or missing upload |
| `DOCUMENT_NOT_FOUND` / `INVESTIGATION_NOT_FOUND` | 404 | Unknown IDs (including unknown `documentIds` in a request) |
| `FILE_TOO_LARGE` | 413 | Larger than `max-file-size` |
| `UNSUPPORTED_DOCUMENT_FORMAT` | 415 | Extension or detected content type is not PDF/DOCX/TXT |
| `DOCUMENT_PROCESSING_FAILED` | 422 | Corrupt file or no extractable text |
| `NO_DOCUMENTS_AVAILABLE` | 422 | Investigation started with no documents |
| `INVALID_LLM_OUTPUT` / `AGENT_OUTPUT_INVALID` | 422 | LLM output still unusable after all retries |
| `LLM_UNAVAILABLE` / `LLM_TIMEOUT` | 503 | No provider configured, auth/model errors, timeouts |
| `INTERNAL_ERROR` | 500 | Unexpected error (message redacted) |

## Citation integrity

1. Evidence IDs (`E1…`) are assigned by the deterministic Researcher, not by the LLM.
2. The Analyst's findings and conflicts keep only IDs that exist. A finding with no valid citation is dropped. If the model claimed support but every citation was invalid, the step is retried.
3. The Report Generator sanitises the narrative: unknown `[E9]` references are removed and lists such as `[E1, E3]` are normalised.
4. Before a source is listed, `CitationValidator` re-checks it against the repository: the chunk exists, it belongs to that document, the page matches, and the passage text matches exactly.
5. The sources section lists only evidence that is actually cited. Page labels come from the PDF (`Page 2`). DOCX/TXT show `Page unavailable` rather than an invented number.

## Execution tracing

`GET /api/investigations/{id}/trace` returns the investigation status, `correlationId`, total duration, any failure, a timestamped `history` (PLANNING → RESEARCHING → ANALYZING → REPORTING → COMPLETED/FAILED), and one entry per agent. Each agent entry contains:

```json
{"agent":"EVIDENCE_RESEARCHER","agentName":"Evidence Researcher","status":"SUCCESS","durationMs":1,
 "inputSummary":"2 sub-questions, topK=4, documents=[doc-7d822cc1a198, doc-a5f5a634a512]",
 "outputSummary":"2 evidence items from 2 documents (3 chunks searched); 1 of 2 sub-questions have evidence",
 "attempts":1,"retryCount":0,"failedAttempts":[],"errorCode":null,"errorMessage":null,"tokenUsage":null,
 "warnings":["No evidence found for SQ2: Did the customer accounts migration stay within its allocated budget?"]}
```

Log lines include `[correlationId] [investigationId]`, for example:

```
WARN ... [demo-success] [inv-60fe92bc4b6f] c.documind.orchestrator.AgentExecutor : Agent Investigation Planner attempt 1/3 failed [LLM_TIMEOUT, retryable]: ...
```

## Demonstration scenarios

Sample documents live in `samples/`. `scripts/demo.sh` uploads them and runs scenarios 1–3 against a running instance. Scenario 4 uses `scripts/demo-large-documents.sh`. Both scripts need `curl`, `python3` and a real LLM key.

```bash
./scripts/demo.sh                          # default http://localhost:8080
./scripts/demo.sh http://localhost:18081   # another instance
```

The script prints a summary for each scenario. Full JSON and markdown reports go to `target/demo/` (override with `DEMO_OUTPUT_DIR`). Below are results from a live run with `gemini-helium`. The exact wording varies between LLM runs.

### 1. Successful investigation

Documents: `migration/microservices-migration-assessment.txt` and `migration/architecture-review-notes.txt`.
Question: *What are the technical and financial risks of migrating a monolithic application to microservices?*

```
investigationId: inv-2f6547ed1f99  status: COMPLETED  assessment: PARTIALLY_SUFFICIENT  duration: 30328 ms
key findings: 10  conflicts: 0  gaps: 4  sources: 3
```

The planner produced four sub-questions. All of them were answered with cited findings, for example:

> **F7** (SQ3, FACT, HIGH confidence) Running the monolith and new services in parallel during the strangler-fig migration is estimated to increase cloud infrastructure spending by approximately 35 percent for the duration of the migration. [E3]

The analyst reported gaps such as missing total migration budget and duration, so it rated the evidence `PARTIALLY_SUFFICIENT` rather than overclaiming. (Another run rated the same question `SUFFICIENT`, with 8 findings and 4 sources.)

### 2. Conflicting evidence

Documents: `conflict/project-status-report.txt` (six months, 1.2 M USD, within budget) and `conflict/independent-audit-report.pdf` (two pages: twelve months; 1.9 M USD against a 1.3 M USD budget).
Question: *How long did the customer accounts migration take, and did it stay within budget?*

```
investigationId: inv-7b48c1828d1a  status: COMPLETED  assessment: PARTIALLY_SUFFICIENT  duration: 29074 ms
key findings: 5  conflicts: 3  gaps: 4  sources: 3
```

> The Programme Management Office's Project Status Report states that the migration was completed within six months on schedule and cost 1.2 million USD, remaining within the approved budget [E1]. In contrast, Internal Audit's Independent Audit Report states that the migration required twelve months and cost 1.9 million USD, exceeding the 1.3 million USD approved budget [E2][E3].

Conflicts are listed with both sides and their citations. Neither side is chosen as correct. The affected sub-questions get the status `CONFLICTING_EVIDENCE`, and PDF sources carry real page numbers (`independent-audit-report.pdf - Page 2`).

### 3. Insufficient evidence

Document: `unrelated/office-relocation-memo.txt`.
Question: *What were the company's carbon emission reduction targets for 2025?*

```
investigationId: inv-45925d0d385a  status: COMPLETED  assessment: INSUFFICIENT  duration: 4929 ms
key findings: 0  conflicts: 0  gaps: 2  sources: 0
```

> The available evidence is insufficient to fully answer the investigation question. No relevant passages were found in the 1 searched document(s) for any of the 2 investigation sub-questions. No conclusions are drawn because they would not be supported by document evidence.

Only the planner calls the LLM. The Researcher records `NO_EVIDENCE` for each sub-question, and the Analyst and Report Generator run deterministically, so nothing can be hallucinated. Each of these steps is a visible warning in the trace.

### 4. Large PDF + DOCX investigation (recorded demo evidence)

Documents:
- [samples/large/zebp-annual-programme-review-fy2025.pdf](samples/large/zebp-annual-programme-review-fy2025.pdf): 14 pages, 20 chunks, the programme's own annual review.
- [samples/large/zebp-independent-assurance-review.docx](samples/large/zebp-independent-assurance-review.docx): 13 chunks, an independent assurance review.

Both are fictional, with planted agreements, conflicts and gaps, which are [documented here](samples/large/README.md#planted-facts).

```bash
./scripts/demo-large-documents.sh          # uploads both, investigates, saves 01-…06-*.json/md to target/demo-large
```

Question: *Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?* (`topK` 8, `gemini-3.5-flash-lite`)

```
investigationId: inv-bd3a5f79c55b  status: COMPLETED  assessment: SUFFICIENT  duration: 7214 ms
sub-questions: 3  evidence: 12 (33 chunks searched)  key findings: 6  conflicts: 2  gaps: 0  sources: 10
```

| Conflict | Side A (PDF) | Side B (DOCX) |
| --- | --- | --- |
| C1 budget/schedule | On track: 142.0M, all 150 buses by December 2026 [E3] (Page 2) | Forecast 147.6M (5.6M over), full fleet unlikely before March 2027 [E1][E4][E8] |
| C2 availability | 91.3% under the programme definition (partial days) [E5] (Page 7) | 86.7% under the Board-approved full-day definition [E4][E6] |

PDF citations carry real page numbers (Page 2, 7, 9, 11). DOCX citations say `Page unavailable`.

The full request, response, Markdown report, trace and server log are in **[docs/demo/large-documents/](docs/demo/large-documents/README.md)**. That folder also has the insufficient-evidence run on the same documents (a hydrogen-bus question → `INSUFFICIENT`, deterministic report).

### 5. Agent failure

The same request was sent to an instance started with `LLM_MODEL=gemini-model-that-does-not-exist`:

```
HTTP 503  code: LLM_UNAVAILABLE  failedAgent: Investigation Planner
message: Investigation inv-3a06edf64369 failed: Investigation Planner failed: LLM call 'investigation-planning' failed with HTTP 404 (unknown model? check LLM_MODEL): Failed to generate content
trace:   INVESTIGATION_PLANNER FAILED (1 attempt, retryable=false) · EVIDENCE_RESEARCHER SKIPPED · EVIDENCE_ANALYST SKIPPED · REPORT_GENERATOR SKIPPED
```

A permanent error (404) is not retried. Transient errors (429/5xx/timeout/invalid output) are retried up to 3 times with backoff. This is covered by tests and shown in [docs/demo/large-documents/agent-failure/](docs/demo/large-documents/agent-failure/trace.json).

## Testing

```bash
./mvnw test             # unit + integration tests
./mvnw -B clean verify  # full build
```

Tests need no API credentials and make no network calls. Spring contexts run with `LLM_PROVIDER=none`, and integration tests replace the `ChatModel` with a Mockito mock that returns canned JSON. They cover:

- ingestion: TXT/DOCX/PDF with page numbers
- chunking and BM25 retrieval
- the plan, analysis and citation validators
- structured-output parsing
- retry/skip behaviour in the executor and orchestrator
- end-to-end success, conflict, insufficient-evidence and failure scenarios through the REST API

## Mocked components and assumptions

| Component | Mocked? |
| --- | --- |
| LLM (`ChatModel`) | **Only in tests.** A Mockito mock returns canned JSON, and contexts use `LLM_PROVIDER=none`. At runtime a real Gemini or OpenAI model is called. |
| Backoff `Sleeper` | Only in tests: a stub records the requested waits, so retries run instantly |
| Sample documents | **Fictional.** All documents in `samples/` were written for the demonstrations. |
| Everything else | Not mocked. Extraction, chunking, BM25 retrieval, validators, orchestration, tracing and the REST layer run the same code in tests and at runtime. |

Assumptions:
- Documents are text-based. PDFs need a text layer, since there is no OCR.
- Text is mainly English: the stop-word list is English.
- The top-K passages fit in one prompt.
- A single instance runs with in-memory state.
- The configured LLM provider is allowed to see the uploaded content.
- LLM output varies between runs. Validators guarantee structure and citation integrity, not identical wording.

Details are in [specification §10](docs/specification.md#10-mocked-components-and-assumptions).

## Known limitations

- **In-memory state.** The chunk index, investigations and traces are lost on restart. Uploaded files are re-indexed from disk.
- **Keyword retrieval.** BM25 has no synonyms or semantic matching, so evidence phrased differently from the question may be missed (this is stated in each report's limitations).
- **Synchronous investigations.** `POST /api/investigations` blocks until the report is ready: roughly 5–45 s, depending on the model.
- **Sequential sub-questions.** There is no parallel or dynamic delegation.
- **Page numbers.** Only PDFs have page numbers. DOCX and TXT citations show `Page unavailable`.
- **Upload status.** Ingestion is synchronous, so the upload response returns `INDEXED` (not `UPLOADED`).
- **Single instance, no authentication.** This is intended as a local proof of concept.
- **Variable LLM output.** Finding counts and assessments can vary between runs. Validators guarantee structure and citation integrity, not identical wording.
- **Citation checks are about existence, not meaning.** Every cited passage is verified to exist verbatim in the stored document, but the system does not check that the passage semantically supports the statement. Review the cited passages before making critical decisions.

## Future enhancements

| Area | Enhancement |
| --- | --- |
| Storage | PostgreSQL persistence and investigation history (Flyway); object storage for files |
| Retrieval | pgvector / embedding-based retrieval, hybrid BM25 + vector with re-ranking, OCR for scanned PDFs, structure-aware chunking |
| Execution | Asynchronous investigations (202 + polling/SSE), checkpoint/resume per agent, parallel sub-question analysis |
| Agents | Dynamic delegation and re-planning when evidence is missing, a semantic citation-verifier agent, human-in-the-loop review |
| Integration | MCP tools, web-research agent, React/Angular dashboard |
| Operations | Docker image, Google Cloud Run / Kubernetes deployment, metrics and OpenTelemetry, cost tracking |

## Productionization

DocuMind is a proof of concept. Before using it with real, confidential documents:

1. **Security:** OIDC authentication, role-based access, document-level ACLs enforced in the Researcher, Swagger disabled, rate limits.
2. **Secrets and data governance:** a secret manager instead of `.env`; an approved LLM endpoint with a data-processing agreement; a data classification gate; retention and audit logs.
3. **Persistence and scale:** PostgreSQL + object storage, stateless instances, async jobs, circuit breaker and model fallback.
4. **Quality:** a golden evaluation set in CI, semantic support checks for citations, model pinning.
5. **Operations:** container + CI/CD with dependency and image scanning, metrics, tracing, alerts and runbooks.

The detailed guide, checklist and phased roadmap are in [docs/productionization.md](docs/productionization.md).

## Security

- No credentials are in the repository: keys come only from environment variables or the git-ignored `.env`.
- API keys and bearer tokens are redacted from errors, traces and logs.
- Document text is treated as untrusted prompt data.
- **Before sharing or zipping this folder, delete `.env`, `data/` and `target/`.** The project is not a git repository, so `.gitignore` does not protect files that are copied or archived.
