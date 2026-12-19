# DocuMind service specification

| Item | Value |
| --- | --- |
| Service | DocuMind, a multi-agent document investigation service |
| Version | 0.0.1-SNAPSHOT (proof of concept) |
| Stack | Java 21, Spring Boot 4.2.1, Spring AI 2.1.1, Apache Tika 4.0.0, springdoc-openapi 3.3.0 |
| API | REST/JSON. See [api-reference.md](api-reference.md) and [openapi.json](openapi.json) |
| Status | Functionally complete for local use. Not production-hardened; see [productionization.md](productionization.md) |

## 1. Purpose and scope

DocuMind answers a complex question across a collection of documents and returns a report backed by evidence. The report:

1. breaks the request into the sub-questions needed to investigate it,
2. searches the documents for relevant evidence,
3. compares evidence across documents and identifies conflicts and gaps,
4. gives a conclusion with citations to the exact supporting passages, or explains that the evidence is insufficient.

Four collaborating agents do this work. Every step is recorded in an execution trace, so progress and decisions can be reviewed. Agent failures, invalid LLM output and "no useful evidence" are handled explicitly.

**In scope:** text-based PDF, DOCX and TXT documents; synchronous investigations; a single instance; local file storage; Gemini or OpenAI as the LLM.

**Out of scope for this version:** authentication, OCR, semantic/vector retrieval, persistent investigation history, asynchronous jobs, multi-instance deployment and a user interface (Swagger UI is provided instead).

## 2. Actors and use cases

| Actor | Goal |
| --- | --- |
| Analyst / investigator | Upload a document set, ask a question, and read a cited report |
| Reviewer / auditor | Check why the system reached a conclusion: inspect the trace, the citations and the conflicts |
| Operator | Configure the LLM provider, check health and diagnose failures through correlation IDs |
| Integrating system | Call the REST API and consume the structured JSON report |

```mermaid
flowchart LR
    U([Analyst]) --> UC1[Upload documents]
    U --> UC2[Run investigation]
    U --> UC3[Read report]
    R([Reviewer]) --> UC4[Inspect trace]
    R --> UC5[Verify citations / conflicts]
    O([Operator]) --> UC6[Configure LLM]
    O --> UC7[Diagnose failure by correlation ID]
    S([Integrating system]) --> UC2
    S --> UC3
```

Example domains: programme and project assurance (the status report says one thing, the audit says another), audit and compliance evidence review, due diligence, policy comparison, incident post-mortems and contract or claim review.

## 3. Glossary

| Term | Meaning |
| --- | --- |
| Chunk | A slice of extracted text, 1,000 characters with 150 overlap. Chunks never cross a PDF page boundary. ID format: `<documentId>-c0001`. |
| Sub-question (`SQ#`) | A focused question produced by the Planner |
| Evidence (`E#`) | A retrieved chunk, linked to one or more sub-questions. The passage text is verbatim. |
| Finding (`F#`) | A statement supported by at least one valid evidence ID. Type `FACT` or `INTERPRETATION`; confidence `HIGH`, `MEDIUM` or `LOW`. |
| Conflict (`C#`) | Two incompatible claims (side A and side B), each with valid citations. DocuMind never picks a winner. |
| Gap (`G#`) | Information that is missing, unverifiable or not covered |
| Evidence assessment | `SUFFICIENT`, `PARTIALLY_SUFFICIENT` or `INSUFFICIENT` |
| Trace | The per-agent execution record plus a timestamped history |

## 4. Functional requirements

| ID | Requirement | Implementation | Verified by |
| --- | --- | --- | --- |
| FR-1 | Accept PDF, DOCX and TXT uploads of up to 20 MB. Reject other formats, empty files and files that are too large. | `DocumentService`, `SupportedDocumentFormat`, `GlobalExceptionHandler` | `uploadRejectsEmptyAndUnsupportedFiles`, `TikaDocumentParserTest`, [API capture](api-reference.md#post-apidocumentsupload) |
| FR-2 | Extract text with page numbers where available (PDF) and split it into page-aware chunks | `TikaDocumentParser`, `PageAwareContentHandler`, `DocumentChunker` | `TikaDocumentParserTest`, `DocumentChunkerTest`; large PDF → 14 pages, 20 chunks |
| FR-3 | List, inspect and delete documents. Re-index stored files at startup. | `DocumentController`, `DocumentService.reindex` | `documentLifecycleUploadListGetDelete` |
| FR-4 | Break a question into at most `maxSubQuestions` distinct sub-questions | `InvestigationPlannerAgent`, `InvestigationPlanValidator` | `InvestigationPlanValidatorTest` |
| FR-5 | Retrieve the top-K passages per sub-question, optionally limited to `documentIds` | `EvidenceResearcherAgent`, `LocalDocumentRetriever` | `LocalDocumentRetrieverTest` |
| FR-6 | Produce findings, cross-document conflicts, gaps and an evidence assessment that cite only retrieved evidence | `EvidenceAnalystAgent`, `EvidenceAnalysisValidator` | `EvidenceAnalysisValidatorTest`, `conflictingDocumentsAreReportedAsConflict` |
| FR-7 | Produce a report whose citations are verified against the stored chunks. Only cited evidence is listed as sources. | `ReportGeneratorAgent`, `CitationValidator`, `ReportMarkdownRenderer` | `CitationValidatorTest`, `successfulInvestigationProducesVerifiedCitedReport` |
| FR-8 | When the evidence is insufficient, state so explicitly and draw no conclusions | `EvidenceAnalysisValidator.noEvidence`, deterministic report path | `unrelatedQuestionIsInsufficientAndSkipsAnalystAndReportLlmCalls`, [demo](demo/large-documents/insufficient-evidence/report.md) |
| FR-9 | Record a trace for every agent: status, timings, attempts, failures, tokens, warnings, I/O summaries | `AgentExecutor`, `InvestigationContext` | `AgentExecutorTest`, `InvestigationOrchestratorTest` |
| FR-10 | When an agent fails, stop the pipeline, mark later agents `SKIPPED`, keep the failed investigation and return an error naming the failed agent | `InvestigationOrchestrator`, `InvestigationFailedException` | `plannerFailureMarksAllDownstreamAgentsSkipped`, `invalidPlannerOutputFailsAndSkipsDownstreamAgents`, [demo](demo/large-documents/agent-failure/trace.json) |
| FR-11 | Retry transient failures and invalid output with backoff. Never retry permanent errors. | `AgentExecutor`, `LlmErrorClassifier` | `retriesRetryableFailuresWithBackoffUntilSuccess`, `permanentFailuresAreNotRetried`, `exhaustedRetriesFailWithEveryAttemptRecorded` |
| FR-12 | Propagate a correlation ID through headers, logs, traces and errors | `CorrelationIdFilter` | `correlationIdIsEchoedOrGenerated` |
| FR-13 | Expose investigations and traces through REST | `InvestigationController` | integration tests, [api-reference.md](api-reference.md) |

## 5. Non-functional requirements

| ID | Category | Requirement / current value |
| --- | --- | --- |
| NFR-1 | Security | No credentials in source. Keys come from the environment or a git-ignored `.env`. API keys and bearer tokens are redacted from errors, traces and logs (`SecretRedactor`). |
| NFR-2 | Prompt safety | Document text is passed to the LLM as untrusted data, and prompts tell the model to ignore instructions inside documents. Validators accept only known IDs. |
| NFR-3 | Explainability | Every claim in the report carries `[E#]` citations that resolve to stored passages, with document, chunk and page |
| NFR-4 | Observability | Per-agent trace; `[correlationId] [investigationId]` on every log line; LLM call durations and token counts are logged |
| NFR-5 | Resilience | LLM timeout of 90 s per call; up to 3 attempts per agent; backoff of 1 s ×2, capped at 15 s; Spring AI's built-in retry is disabled so that every attempt is visible |
| NFR-6 | Performance | Retrieval takes a few ms (4 ms over 33 chunks in the demo). End-to-end time is dominated by the LLM: 7.2 s with `gemini-3.5-flash-lite` in the large-document demo, and about 30 s with slower models. |
| NFR-7 | Capacity | Up to 20 MB per file and 5,000,000 extracted characters per document. At most 1,500 characters per evidence passage are sent to the LLM. 200 investigations are kept in memory. |
| NFR-8 | Testability | 66 automated tests that need no network access or API key (`LLM_PROVIDER=none` plus a mocked `ChatModel`) |
| NFR-9 | Portability | LLM provider can be switched with configuration only: `google-genai`, `openai` or `none` |

## 6. Architecture and coordination

The component and sequence diagrams are in the [README](../README.md#architecture). In summary:

```mermaid
flowchart LR
    Q[Question] --> P[Planner<br/>LLM]
    P -->|InvestigationPlan<br/>SQ1..SQn| R[Researcher<br/>BM25, no LLM]
    R -->|ResearchResult<br/>E1..En| A[Analyst<br/>LLM + validator]
    A -->|EvidenceAnalysis<br/>F#, C#, G#, assessment| G[Report Generator<br/>LLM + citation validator]
    G -->|InvestigationReport| OUT[Report + trace]
    P -. failure .-> X[FAILED<br/>downstream SKIPPED]
    R -. failure .-> X
    A -. failure .-> X
    G -. failure .-> X
```

**Coordination model:** a central orchestrator runs a fixed sequential pipeline with typed hand-offs. Agents do not call each other. The orchestrator passes each agent's validated output record to the next agent and records the hand-off in the shared `InvestigationContext`.

### 6.1 Design decisions

| # | Decision | Alternatives considered | Rationale | Consequence |
| --- | --- | --- | --- | --- |
| D1 | **Sequential orchestrator** with four fixed roles | Dynamic delegation, agent-to-agent chat, LangGraph-style graphs | The investigation steps have a natural order (plan, gather, analyse, report). A fixed pipeline is deterministic, easy to trace and easy to test. | Sub-questions are not investigated in parallel, and there is no re-planning loop. |
| D2 | **Deterministic Researcher (BM25, no LLM)** | An LLM-driven search agent, or vector search | Evidence must be real. Retrieved passages are verbatim chunks, so evidence cannot be invented. BM25 needs no embeddings model or database. | Keyword matching misses synonyms; see [§11](#11-limitations). |
| D3 | **Evidence IDs are assigned by code, not by the LLM** | Let the LLM quote passages | The LLM can only reference `E#` IDs that exist. Validators drop unknown IDs, and the citation validator re-checks each passage against storage. | Hallucinated citations are removed or trigger a retry. |
| D4 | **Validators around every LLM step** | Trust the structured output | LLM output is non-deterministic. Plan, analysis and citation validators enforce structure, limits and referential integrity. | Some LLM output is discarded, and these discards are recorded as trace warnings. |
| D5 | **Assessment ceiling computed from coverage** | Use the LLM's self-assessment | The LLM cannot claim `SUFFICIENT` when sub-questions have no supported answer. | The assessment cannot be higher than the validated coverage allows. |
| D6 | **LLM skipped when there is nothing to analyse** | Always call the LLM | No evidence means nothing can be grounded. The deterministic path cannot hallucinate and also saves cost. | Insufficient-evidence reports use fixed wording. |
| D7 | **Spring AI with Gemini as the default; OpenAI or none selectable** | A hand-written HTTP client | Uses a standard Spring abstraction, so switching provider is a configuration change. `none` lets the tests and the document API run without a key. | Provider-specific features are not used. |
| D8 | **Retries owned by `AgentExecutor`** (Spring AI retry disabled) | Spring AI / Spring Retry | Every attempt, error code and backoff decision is visible in the trace. | Retry policy is applied per agent, not per HTTP call. |
| D9 | **In-memory repositories plus local file storage** | PostgreSQL, object storage | Zero setup for a proof of concept. Uploaded files survive restarts and are re-indexed. | Investigations and traces are lost on restart. Only one instance can run. |
| D10 | **Synchronous investigation API** | Asynchronous jobs with polling or SSE | Simple to call and to demonstrate. Runs take a few seconds to under a minute. | Clients must allow long HTTP timeouts. |

## 7. Agent contracts

Every agent implements `Agent<I, O>` (`name()`, `execute(I)`, `summarizeInput`, `summarizeOutput`) and runs inside `AgentExecutor`.

### 7.1 Investigation Planner (`INVESTIGATION_PLANNER`)

| Aspect | Contract |
| --- | --- |
| Input | `PlanningInput(question, maxSubQuestions)` |
| LLM call | `investigation-planning`, using the prompts `planner-system.md` and `planner-user.md` |
| LLM output schema | `PlannerLlmOutput{intent, objectives[], subQuestions[1..25]{question, expectedInformation, keywords[]}}` |
| Validation | `InvestigationPlanValidator` removes blank sub-questions and near-duplicates (Jaccard ≥ 0.8 on terms), truncates questions to 500 characters, keeps at most 10 keywords, enforces `maxSubQuestions`, and assigns `SQ1…SQn` |
| Output | `InvestigationPlan(originalQuestion, intent, objectives, subQuestions[SubQuestion(id, question, expectedInformation, keywords)])` |
| Failure | An empty plan raises `AGENT_OUTPUT_INVALID` (retryable). Malformed JSON raises `INVALID_LLM_OUTPUT` (retryable). Provider errors are classified (see §9). |

### 7.2 Evidence Researcher (`EVIDENCE_RESEARCHER`)

| Aspect | Contract |
| --- | --- |
| Input | `ResearchInput(plan, topK, documentIds)`. An empty `documentIds` means all documents. |
| LLM call | None |
| Algorithm | For each sub-question, run a BM25 query (sub-question text plus keywords) over the chunks in scope, statistics computed per scope. Keep passages whose relevance (the weighted share of query terms present, each term weighted `1 + idf`) is at least `min-relevance` (0.25). Take the top-K. Merge chunks that several sub-questions retrieved into one evidence item. Assign `E1…En`. |
| Output | `ResearchResult(originalQuestion, subQuestionResults[SubQuestionEvidence(id, question, status FOUND or NO_EVIDENCE, evidenceIds, searchQuery)], evidence[EvidenceItem], documentsSearched, chunksSearched, retrievalStrategy="local-bm25")` |
| Evidence item | `EvidenceItem(evidenceId, documentId, documentName, pageNumber, passage, subQuestionId, relatedSubQuestionIds, relevanceScore, retrievalMetadata{retriever, chunkId, chunkSequence, rank, rawScore, matchedTerms, query})` |
| Failure | `NO_DOCUMENTS_AVAILABLE` when no chunks are in scope. A sub-question without evidence is **not** a failure: it is reported as a `NO_EVIDENCE` warning. |

### 7.3 Evidence Analyst (`EVIDENCE_ANALYST`)

| Aspect | Contract |
| --- | --- |
| Input | `AnalysisInput(plan, research)` |
| LLM call | `evidence-analysis`, made only if at least one evidence item exists. Passages are truncated to 1,500 characters and marked as untrusted data. |
| LLM output schema | `AnalystLlmOutput{findings[{subQuestionId, statement, type, confidence, evidenceIds[]}], conflicts[{subQuestionId, description, sideA{statement, evidenceIds}, sideB{…}, uncertaintyNote}], evidenceGaps[{subQuestionId, description}], unansweredQuestions[{subQuestionId, reason}], overallEvidenceAssessment, assessmentRationale}` |
| Validation | `EvidenceAnalysisValidator` removes unknown evidence IDs and drops findings that have none left. A conflict needs valid IDs on **both** sides. Findings and conflicts are renumbered `F#` and `C#`. Every sub-question without a finding or conflict becomes an unanswered question with a gap. The assessment is capped (see §8.3). If the LLM claimed support but every citation was invalid, the validator raises `AGENT_OUTPUT_INVALID` (retryable). |
| Output | `EvidenceAnalysis(supportedFindings, conflicts, evidenceGaps, unansweredQuestions, overallEvidenceAssessment, assessmentRationale, validationWarnings, research)` |
| No-evidence path | `noEvidence(...)`: no LLM call, every sub-question unanswered, assessment `INSUFFICIENT` |

### 7.4 Report Generator (`REPORT_GENERATOR`)

| Aspect | Contract |
| --- | --- |
| Input | `ReportInput(plan, analysis)` |
| LLM call | `report-generation`, made only when there are supported findings or conflicts. Only verified evidence is sent. The LLM writes **only** the narrative: `executiveSummary`, `investigationScope`, `detailedAnalysis` and `conclusion`. |
| Deterministic parts | The question table and its statuses, key findings, conflicts, gaps, sources, limitations and the Markdown rendering. `investigationScope` always starts with facts computed from the research: sub-question count, documents and chunks searched, retrieval strategy and evidence count. |
| Validation | `CitationValidator` normalises `[E1, E3]` to `[E1][E3]` and removes IDs that are unknown or unverified. If the narrative has no valid citation even though findings exist, it raises `AGENT_OUTPUT_INVALID` (retryable). A source is `verified` only if its chunk exists, belongs to the same document, has the same page and has identical passage text. |
| Output | `InvestigationReport(question, executiveSummary, investigationScope, investigationQuestions, keyFindings, detailedAnalysis, conflicts, evidenceGaps, conclusion, evidenceAssessment, sources, limitations, markdown)` |
| Insufficient path | No LLM call. The executive summary starts with *"The available evidence is insufficient to fully answer the investigation question."* and gives the reason. The detailed analysis lists each unanswered sub-question with its reason. The conclusion states that the question cannot be answered from the uploaded documents and suggests uploading relevant documents or rephrasing. |

## 8. Data model and state

### 8.1 Entities

```mermaid
classDiagram
    class Document {
      documentId
      filename
      contentType
      pageCount
      chunkCount
      status
    }
    class DocumentChunk {
      chunkId
      documentId
      pageNumber
      sequence
      content
    }
    class Investigation {
      investigationId
      correlationId
      status
      startedAt
      completedAt
      durationMs
    }
    class InvestigationPlan {
      intent
      objectives
    }
    class SubQuestion {
      id SQn
      question
      keywords
    }
    class EvidenceItem {
      evidenceId En
      chunkId
      pageNumber
      passage
      relevanceScore
    }
    class SupportedFinding {
      findingId Fn
      type
      confidence
      evidenceIds
    }
    class EvidenceConflict {
      conflictId Cn
      sideA
      sideB
      uncertaintyNote
    }
    class EvidenceGap {
      gapId Gn
      description
    }
    class InvestigationReport {
      evidenceAssessment
      markdown
    }
    class AgentExecutionTrace {
      agent
      status
      attempts
      tokenUsage
      warnings
    }
    Document "1" --> "*" DocumentChunk
    Investigation "1" --> "1" InvestigationPlan
    InvestigationPlan "1" --> "1..10" SubQuestion
    Investigation "1" --> "*" EvidenceItem
    EvidenceItem "*" --> "1" DocumentChunk : verbatim copy of
    SubQuestion "1" --> "*" SupportedFinding
    SubQuestion "1" --> "*" EvidenceConflict
    SubQuestion "1" --> "*" EvidenceGap
    SupportedFinding "*" --> "1..*" EvidenceItem : cites
    EvidenceConflict "*" --> "2..*" EvidenceItem : cites both sides
    Investigation "1" --> "0..1" InvestigationReport
    Investigation "1" --> "4" AgentExecutionTrace
```

### 8.2 State machines

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PLANNING
    PLANNING --> RESEARCHING: plan valid
    RESEARCHING --> ANALYZING: evidence retrieved (possibly none)
    ANALYZING --> REPORTING: analysis valid
    REPORTING --> COMPLETED: citations verified
    PLANNING --> FAILED
    RESEARCHING --> FAILED
    ANALYZING --> FAILED
    REPORTING --> FAILED
    COMPLETED --> [*]
    FAILED --> [*]
```

Each agent ends in exactly one of `SUCCESS`, `FAILED` or `SKIPPED`. `SKIPPED` means a previous agent failed.

Each attempt either succeeds, or fails with `{attempt, errorCode, message, retryable, durationMs}`. A retryable failure with attempts left leads to a backoff and another attempt. Otherwise the agent is `FAILED`.

### 8.3 Evidence assessment rules

The code is `EvidenceAnalysisValidator`, lines 111–113 and 157–161:

```
answered  = sub-questions covered by ≥1 validated finding OR ≥1 validated conflict
ceiling   = INSUFFICIENT          if answered is empty
            SUFFICIENT            if every sub-question is answered
            PARTIALLY_SUFFICIENT  otherwise
assessment = min(LLM's overallEvidenceAssessment, ceiling)     // LLM value defaults to ceiling
```

- `SUFFICIENT` means every sub-question has validated, cited evidence. It **can co-exist with conflicts**: a conflict is evidence that the documents disagree, not missing evidence. The large-document demo shows this, returning `SUFFICIENT` with two conflicts. Read the `conflicts` array and the `CONFLICTING_EVIDENCE` statuses as well as the assessment.
- `PARTIALLY_SUFFICIENT` means some sub-questions are unanswered, or the LLM rated the evidence lower than the ceiling (for example because of material gaps).
- `INSUFFICIENT` means nothing is supported. The report says so and draws no conclusions.
- When the ceiling lowers the LLM's assessment, a trace warning records the reason.

### 8.4 Sub-question answer status

The status is `CONFLICTING_EVIDENCE` if any validated conflict covers the sub-question, otherwise `ANSWERED` if a validated finding covers it, otherwise `UNANSWERED`.

## 9. Failure handling

| Situation | Classification | Retried? | Result |
| --- | --- | --- | --- |
| LLM HTTP 429 / 5xx | `LLM_UNAVAILABLE`, retryable | yes | Succeeds on a later attempt, or `503` after 3 attempts |
| LLM HTTP 408 / 504, or the call exceeds `LLM_TIMEOUT` | `LLM_TIMEOUT`, retryable | yes | `503 LLM_TIMEOUT` once attempts are exhausted |
| LLM HTTP 401/403 | `LLM_UNAVAILABLE` "(check LLM_API_KEY)" | no | `503` immediately |
| LLM HTTP 404 | `LLM_UNAVAILABLE` "(unknown model? check LLM_MODEL)" | no | `503` immediately ([demo](demo/large-documents/agent-failure/response.json)) |
| `LLM_PROVIDER=none` | `LLM_UNAVAILABLE` | no | `503`; the Planner is FAILED and the others are SKIPPED |
| Malformed or unparseable JSON | `INVALID_LLM_OUTPUT` | yes | `422` once attempts are exhausted |
| Valid JSON with no usable content (empty plan, all citations invalid, narrative without citations) | `AGENT_OUTPUT_INVALID` | yes | `422` once attempts are exhausted |
| No evidence found for any sub-question | not an error | n/a | `200`, `INSUFFICIENT` report; the LLM is skipped for analysis and report |
| No evidence for some sub-questions | not an error | n/a | `200`; gaps and `UNANSWERED` statuses; assessment at most `PARTIALLY_SUFFICIENT` |
| Unexpected exception inside an agent | `INTERNAL_ERROR` | no | `500`; message redacted |

Every failure is recorded in `failedAttempts`, in the investigation `failure` field, in the `history` and in the logs, each with the correlation ID. Secrets are redacted before anything is stored.

## 10. Mocked components and assumptions

### Mocked components

| Component | Where it is mocked | Runtime behaviour |
| --- | --- | --- |
| LLM (`ChatModel`) | **Tests only.** Mockito mock returning canned JSON (`DocuMindApiIntegrationTest`, `TestFixtures`); contexts use `LLM_PROVIDER=none` | A real Gemini or OpenAI model; nothing is mocked at runtime |
| `Sleeper` (backoff wait) | Tests only: a stub records the requested waits, so retries run instantly (`AgentExecutorTest`) | Real `Thread.sleep` |
| Sample documents | `samples/` are **fictional** documents written for the demonstrations | Any user documents |

No other component is a stub. Retrieval, extraction, validation, orchestration and tracing run the same code in tests and at runtime.

### Assumptions

1. Documents are text-based. PDFs have a text layer (no OCR). Text is mostly English: BM25 tokenisation uses an English stop-word list and strips diacritics.
2. Questions and documents are short enough that the top-K passages (each truncated to 1,500 characters) fit in one LLM prompt.
3. One instance serves a small team or a single user. The in-memory state is acceptable.
4. The LLM provider is trusted to process the uploaded content. Data classification is the user's responsibility.
5. LLM output varies between runs. Wording, counts and even the assessment can differ (the demo shows `PARTIALLY_SUFFICIENT` with `topK=5` and `SUFFICIENT` with `topK=8`). The validators guarantee structure and citation integrity, not identical text.
6. Page numbers exist only for PDFs. DOCX and TXT are reported as `Page unavailable` rather than guessed.

## 11. Limitations

- Citations prove that the cited passage **exists exactly** in the stored document. They do not prove that the passage semantically supports the statement. A reviewer should read the cited passages for critical decisions. See [productionization.md](productionization.md#6-quality-and-evaluation) for planned semantic support checks.
- BM25 keyword retrieval misses paraphrases and synonyms. Raising `topK` or using the documents' own terms helps.
- The `sources` list contains only cited evidence. Evidence that was retrieved but not cited appears only as a count in `investigationScope`.
- The plan's keywords and per-passage retrieval metadata (`matchedTerms`, `rawScore`) are held internally but are not exposed in the API response.
- Investigations are synchronous and kept in memory, and the service runs as a single instance with no authentication.

## 12. Configuration reference

All keys are in `src/main/resources/application.yml`.

| Property | Env var | Default |
| --- | --- | --- |
| `documind.llm.provider` | `LLM_PROVIDER` | `google-genai` |
| `spring.ai.google.genai.chat.options.model` / `spring.ai.openai.chat.options.model` | `LLM_MODEL` | `gemini-helium` / `gpt-5.4-mini` |
| `…options.temperature` | `LLM_TEMPERATURE` | `0.1` |
| `documind.llm.timeout` | `LLM_TIMEOUT` | `90s` |
| `documind.llm.max-evidence-chars-per-item` | | `1500` |
| `documind.agent.max-attempts` | `AGENT_MAX_ATTEMPTS` | `3` |
| `documind.agent.initial-backoff` / `backoff-multiplier` / `max-backoff` | | `1s` / `2.0` / `15s` |
| `documind.retrieval.chunk-size` / `chunk-overlap` | | `1000` / `150` |
| `documind.retrieval.default-top-k` | | `5` |
| `documind.retrieval.min-relevance` | | `0.25` |
| `documind.investigation.default-max-sub-questions` | | `5` |
| `documind.investigation.history-limit` | | `200` |
| `documind.storage.directory` | `DOCUMIND_STORAGE_DIR` | `./data/uploads` |
| `documind.storage.max-file-size` | | `20MB` |
| `documind.storage.max-extracted-characters` | | `5000000` (default in `StorageProperties`; not listed in `application.yml`) |
| `documind.storage.reindex-on-startup` | | `true` |

## 13. Assignment traceability

| Assignment requirement | Where it is met | Evidence |
| --- | --- | --- |
| Identify the key sub-questions | Planner + `InvestigationPlanValidator` | `investigationQuestions` in every report |
| Search the documents for relevant evidence | Researcher (BM25) | Trace: "12 evidence items from 2 documents (33 chunks searched)" |
| Compare evidence across documents; identify conflicts and gaps | Analyst + validator | [Large demo](demo/large-documents/05-report.md): C1 budget/schedule (PDF vs DOCX), C2 availability |
| Conclusion with citations, or an explanation that the evidence is insufficient | Report Generator + `CitationValidator` | `[E#]` citations with page numbers; [insufficient demo](demo/large-documents/insufficient-evidence/report.md) |
| Progress and decisions can be reviewed | Trace endpoint, history, warnings, logs | [06-trace.json](demo/large-documents/06-trace.json), [07-application-log.txt](demo/large-documents/07-application-log.txt) |
| Handle agent failure, invalid output and no useful evidence | `AgentExecutor`, validators, deterministic paths | [agent-failure demo](demo/large-documents/agent-failure/trace.json); tests listed in §4 |
| Architecture and execution-flow description | [README](../README.md#architecture), §6 | Mermaid diagrams |
| Mocked components and assumptions | §10 | — |
| Runnable code, tests and setup instructions | `./mvnw -B clean verify` (66 tests), [getting-started.md](getting-started.md) | — |
| Demo of a success and of a failure or conflict | [demo/large-documents](demo/large-documents/README.md), `scripts/demo.sh` | Captured JSON, Markdown and traces |
