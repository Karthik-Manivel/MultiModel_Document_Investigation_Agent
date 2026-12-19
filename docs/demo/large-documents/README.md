# Demo evidence: large PDF + DOCX investigation

These files were captured from **real runs** of DocuMind against Gemini through the public REST API. Nothing in this folder was hand-edited. API keys never appear in responses or logs.

| Item | Value |
| --- | --- |
| Date | 2026-12-19 |
| Build | `documind-0.0.1-SNAPSHOT.jar` (`./mvnw -B clean verify`, 66 tests passing) |
| LLM | `LLM_PROVIDER=google-genai`, `LLM_MODEL=gemini-3.5-flash-lite`, temperature 0.1 |
| Inputs | [samples/large](../../../samples/large/README.md): a 14-page PDF (programme's own annual review) and a DOCX (independent assurance review). Both are fictional, with planted agreements, conflicts and gaps. |
| Command | `DEMO_TOP_K=8 ./scripts/demo-large-documents.sh http://localhost:<port>`; the files were copied here from the output directory. The script sends `X-Correlation-Id: demo-large-documents`. |

## Scenario A: successful investigation with conflicts (`inv-bd3a5f79c55b`)

**Question:** *Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?* (`maxSubQuestions` 5, `topK` 8)

| File | What it shows |
| --- | --- |
| [01-upload-pdf.json](01-upload-pdf.json), [01-upload-docx.json](01-upload-docx.json) | Upload responses. PDF: 20 chunks, `pageNumbersAvailable: true`. DOCX: 13 chunks, `false`. |
| [02-document-pdf.json](02-document-pdf.json), [02-document-docx.json](02-document-docx.json) | `GET /api/documents/{id}`: metadata (PDF 14 pages, 14,131 characters; DOCX 9,083 characters) plus a preview of the content |
| [03-investigation-request.json](03-investigation-request.json) | The exact request body |
| [04-investigation-response.json](04-investigation-response.json) | Full JSON response: plan, report, sources, trace |
| [05-report.md](05-report.md) | The report's `markdown` field, rendered |
| [06-trace.json](06-trace.json) | `GET /api/investigations/{id}/trace` |
| [07-application-log.txt](07-application-log.txt) | Server log lines for this investigation (correlation ID and investigation ID on every line) |

### Result

`COMPLETED` in **7,214 ms**; evidence assessment **SUFFICIENT**. Every sub-question has validated, cited evidence, and the documents disagree on two topics. See [specification §8.3](../../specification.md#83-evidence-assessment-rules) for why `SUFFICIENT` and conflicts can co-exist.

| Agent | Status | Duration | Tokens | Output summary (from the trace) |
| --- | --- | --- | --- | --- |
| Investigation Planner | SUCCESS (attempt 1/3) | 1,563 ms | 761 | 3 sub-questions (SQ1 budget/schedule, SQ2 reliability, SQ3 risks) |
| Evidence Researcher | SUCCESS | 4 ms | no LLM | 12 evidence items from 2 documents (33 chunks searched); 3 of 3 sub-questions have evidence |
| Evidence Analyst | SUCCESS | 2,918 ms | 4,873 | SUFFICIENT: 6 findings, 2 conflicts, 0 gaps, 0 unanswered |
| Report Generator | SUCCESS | 2,726 ms | 4,940 | SUFFICIENT report: 6 key findings, 2 conflicts, 10 sources cited |

**Conflicts detected across documents.** Each side cites passages from a different document:

| ID | Topic | Side A | Side B |
| --- | --- | --- | --- |
| C1 (SQ1) | Budget and schedule | On track: 142.0M budget, all 150 buses by December 2026 **[E3]** (PDF, page 2) | Forecast 147.6M (5.6M over budget), full fleet unlikely before March 2027 **[E1][E4][E8]** (DOCX) |
| C2 (SQ2) | Fleet availability | 91.3% using the Programme Office definition (partial days) **[E5]** (PDF, page 7) **[E8]** | 86.7% using the Board-approved full-day definition **[E4][E6]** (DOCX) |

**Findings** (all `FACT`, `HIGH`):
- F1: 91.3% availability [E5][E8].
- F2: MDBF 14,200 km vs 11,800 km diesel [E5].
- F3: failure causes [E5].
- F4: 3.1% battery loss, based on **only 20 buses (T1)** [E10].
- F5: ridership +4.2% and 86% satisfaction [E11].
- F6: risk register [E12].

**Citations:** PDF sources show real page numbers (Page 1, 2, 7, 9, 11). DOCX sources show `Page unavailable`, because DOCX has no fixed pages. Each source lists the document, chunk, relevance and verbatim passage.

Excerpt from [05-report.md](05-report.md):

```markdown
### C2 (SQ2): What the true fleet availability percentage is for April to September 2025.

- **Side A:** Average fleet availability was 91.3 percent using the Programme Office definition which counts partial operational days. [E5][E8]
- **Side B:** Average fleet availability was 86.7 percent using the Board-approved KPI definition which requires a bus to operate its entire scheduled service day. [E4][E6]
- **Uncertainty:** The discrepancy stems from whether partial-day availability is included or excluded in the calculation.
```

Execution history from [06-trace.json](06-trace.json):

```
2026-12-19T15:09:04.268188Z  Investigation created
2026-12-19T15:09:04.268189Z  PLANNING: decomposing the question
2026-12-19T15:09:05.832283Z  Plan created with 3 sub-questions
2026-12-19T15:09:05.832287Z  RESEARCHING: retrieving evidence
2026-12-19T15:09:05.836878Z  Retrieved 12 evidence passages; sub-questions without evidence: 0
2026-12-19T15:09:05.836939Z  ANALYZING: analyzing evidence
2026-12-19T15:09:08.755886Z  Evidence assessed as SUFFICIENT (2 conflicts, 0 gaps)
2026-12-19T15:09:08.755946Z  REPORTING: generating report
2026-12-19T15:09:11.482840Z  COMPLETED: report generated with 10 cited sources
```

### What it did not catch (honest review)

Compare this with the planted facts in [samples/large/README.md](../../../samples/large/README.md#planted-facts):
- The emissions caveat (9,650 t, unverified, outdated grid factor) did not appear as a separate gap.
- The battery-sample caveat appears inside F4 rather than as a gap.
- The PDF's 139.8M forecast was summarised through the PDF's "142.0M budget" statement, not quoted directly.

LLM analysis is not deterministic. An earlier run of the same question with `topK` 5 (`inv-70e6e80c12a9`, not kept) was assessed `PARTIALLY_SUFFICIENT` with only the availability conflict and one gap: fewer passages per sub-question meant less to compare. See [specification §10](../../specification.md#assumptions).

## Scenario B: insufficient evidence (`inv-c9ce03900782`)

Folder: [insufficient-evidence/](insufficient-evidence/). Files: [request](insufficient-evidence/request.json), [response](insufficient-evidence/response.json), [report](insufficient-evidence/report.md), [trace](insufficient-evidence/trace.json).

**Question:** *How many hydrogen fuel-cell buses will Northbridge buy, and what price per kilogram was agreed in the hydrogen supply contract?* Neither document covers this.

| Agent | Status | Duration | Notes |
| --- | --- | --- | --- |
| Planner | SUCCESS | 1,077 ms | 2 sub-questions |
| Researcher | SUCCESS | 2 ms | 3 keyword-matched passages for SQ2, none for SQ1. Warning: `No evidence found for SQ1: …` |
| Analyst | SUCCESS | 1,256 ms | The LLM judged the 3 passages irrelevant → **INSUFFICIENT: 0 findings, 0 conflicts, 2 gaps, 2 unanswered** |
| Report Generator | SUCCESS | 1 ms | **No LLM call.** Warning: `No supported findings; report narrative generated deterministically without the LLM` |

The investigation was `COMPLETED` (HTTP 200) in 2,339 ms, with both sub-questions `UNANSWERED` and 0 sources. The report says:

> The available evidence is insufficient to fully answer the investigation question. The retrieved passages did not support an answer to any of the 2 investigation sub-questions. No conclusions are drawn because they would not be supported by document evidence.

Gap G2 shows why retrieved does not mean supported: *"The retrieved evidence discusses battery degradation, emissions, workforce risks, and programme costs, but contains no information on the price per kilogram in the hydrogen supply contract."*

## Scenario C: agent failure (`inv-3a06edf64369`)

Folder: [agent-failure/](agent-failure/). Files: [request](agent-failure/request.json), [response](agent-failure/response.json), [trace](agent-failure/trace.json), [log](agent-failure/log-excerpt.txt).

A second instance was started with `LLM_MODEL=gemini-model-that-does-not-exist` to simulate a misconfigured or retired model.

- **HTTP 503** `LLM_UNAVAILABLE`: `"Investigation inv-3a06edf64369 failed: Investigation Planner failed: LLM call 'investigation-planning' failed with HTTP 404 (unknown model? check LLM_MODEL): Failed to generate content"`. Also `"failedAgent": "Investigation Planner"` and a link to the trace in `details`.
- **Trace:**
  - Planner `FAILED` after 1 attempt. `failedAttempts[0]` = `{errorCode: LLM_UNAVAILABLE, retryable: false, durationMs: 421}`. HTTP 404 is permanent, so it is not retried.
  - Researcher, Analyst and Report Generator are `SKIPPED`.
- **Log** (correlation ID `demo-large-failure`):

```
2026-12-19T20:40:44.653+05:30  WARN 53936 --- [io-18086-exec-4] [demo-large-failure] [inv-3a06edf64369] c.documind.orchestrator.AgentExecutor    : Agent Investigation Planner attempt 1/3 failed [LLM_UNAVAILABLE]: LLM call 'investigation-planning' failed with HTTP 404 (unknown model? check LLM_MODEL): Failed to generate content
2026-12-19T20:40:44.653+05:30 ERROR 53936 --- [io-18086-exec-4] [demo-large-failure] [inv-3a06edf64369] c.documind.orchestrator.AgentExecutor    : Agent Investigation Planner failed after 1 attempt(s) in 422 ms: LLM call 'investigation-planning' failed with HTTP 404 (unknown model? check LLM_MODEL): Failed to generate content
```

The failed investigation is kept. Its trace above has `"status": "FAILED"` and a `failure` block (`failedAgent`, `errorCode`, `message`), and it is also returned by `GET /api/investigations/inv-3a06edf64369`. Retry behaviour for transient errors (429/5xx/timeouts/invalid output) is covered by the automated tests `exhaustedRetriesFailWithEveryAttemptRecorded` and `reportWithoutValidCitationsFailsAfterRetriesWithTraceOfAttempts`.

## Reproduce

```bash
./mvnw -B clean package
java -jar target/documind-0.0.1-SNAPSHOT.jar        # with LLM_API_KEY in .env or the environment
DEMO_TOP_K=8 ./scripts/demo-large-documents.sh      # writes to target/demo-large by default
```

Expect different wording and possibly different counts. Compare the output against the planted facts rather than against this exact text.
