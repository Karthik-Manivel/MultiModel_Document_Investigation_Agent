# DocuMind REST API reference

Base URL for local runs: `http://localhost:8080`. All request and response bodies are JSON, except the upload request, which is `multipart/form-data`. Timestamps are ISO-8601 UTC.

Machine-readable spec: [openapi.json](openapi.json) (OpenAPI 3.1.0, exported from `/v3/api-docs`). For interactive use, open the Swagger UI at `/swagger-ui.html`.

Successful investigation examples below were captured from a running instance on 2026-12-19 (model `gemini-3.5-flash-lite`). The explicit agent-failure example uses a deliberately invalid model; upload, validation and operational examples do not depend on an LLM call. Long passages are shortened with `…`.

## Contents

- [Conventions](#conventions)
- [Typical workflow](#typical-workflow)
- Documents: [upload](#post-apidocumentsupload) · [list](#get-apidocuments) · [get](#get-apidocumentsdocumentid) · [delete](#delete-apidocumentsdocumentid)
- Investigations: [run](#post-apiinvestigations) · [list](#get-apiinvestigations) · [get](#get-apiinvestigationsinvestigationid) · [trace](#get-apiinvestigationsinvestigationidtrace)
- [Operational endpoints](#operational-endpoints)
- [Errors](#errors)
- [Schemas](#schemas)

## Conventions

| Topic | Behaviour |
| --- | --- |
| Authentication | None. This is a local proof of concept; see [productionization.md](productionization.md#1-security-and-access-control). |
| Correlation ID | Send `X-Correlation-Id` (1–64 chars of `A-Z a-z 0-9 . _ -`) and it is echoed in the response header, in error bodies, in the trace (`correlationId`) and on every log line. Missing or invalid values are replaced with a random UUID. |
| IDs | Documents get `doc-` plus 12 hex characters. Investigations get `inv-` plus 12 hex characters. Evidence uses `E1…`, sub-questions `SQ1…`, findings `F1…`, conflicts `C1…` and gaps `G1…`; these are unique within one investigation. |
| Synchronous execution | `POST /api/investigations` returns only after all four agents have finished, which takes about 2–45 s. Set your client timeout to at least 120 s. |
| Nulls | Response records keep `null` fields (for example `pageCount: null` for DOCX). Error bodies omit `null` fields. |
| Ordering | `GET /api/documents` lists documents oldest first (by upload time). `GET /api/investigations` lists investigations most recent first. |

## Typical workflow

```mermaid
sequenceDiagram
    autonumber
    participant C as Client
    participant D as /api/documents
    participant I as /api/investigations
    C->>D: POST /upload (file=PDF)
    D-->>C: 201 {documentId: doc-dd1d…, chunkCount: 20, pageNumbersAvailable: true}
    C->>D: POST /upload (file=DOCX)
    D-->>C: 201 {documentId: doc-7fec…}
    C->>I: POST {question, maxSubQuestions, topK, documentIds}
    Note over I: Planner → Researcher → Analyst → Report Generator
    I-->>C: 200 {investigationId, status: COMPLETED, evidenceAssessment, report}
    C->>I: GET /{investigationId}/trace
    I-->>C: 200 {agents[4], history[], failure: null}
```

---

## Documents

### `POST /api/documents/upload`

Uploads one document, then extracts its text with Apache Tika, splits it into chunks (1,000 characters with 150 overlap, keeping PDF page boundaries) and indexes the chunks for BM25 search. Ingestion is synchronous, so a successful response already has the status `INDEXED`.

| Part | Type | Required | Rules |
| --- | --- | --- | --- |
| `file` | multipart file | yes | `.pdf`, `.docx` or `.txt`; non-empty; at most 20 MB (`documind.storage.max-file-size`). Both the extension and the content type Tika detects must be supported. Scanned PDFs that are only images are rejected (no OCR). |

```bash
curl -s -H 'X-Correlation-Id: demo-large-documents' \
  -F "file=@samples/large/zebp-annual-programme-review-fy2025.pdf" \
  http://localhost:8080/api/documents/upload
```

**201 Created**: `DocumentUploadResponse`

```json
{
  "documentId": "doc-dd1d29aaf520",
  "filename": "zebp-annual-programme-review-fy2025.pdf",
  "status": "INDEXED",
  "contentType": "application/pdf",
  "fileSize": 23201,
  "chunkCount": 20,
  "pageNumbersAvailable": true
}
```

| Field | Type | Description |
| --- | --- | --- |
| `documentId` | string | ID to use in other calls |
| `filename` | string | Original file name, sanitised: directory parts are stripped, characters other than `A-Z a-z 0-9 . _ space -` become `_`, and the name is limited to 200 characters |
| `status` | enum | `INDEXED` on success (`UPLOADED`, `PROCESSING`, `FAILED` are internal states) |
| `contentType` | string | MIME type detected by Tika |
| `fileSize` | integer | Bytes |
| `chunkCount` | integer | Number of indexed chunks |
| `pageNumbersAvailable` | boolean | `true` for PDFs; citations then carry real page numbers |

**Errors:** `400 INVALID_DOCUMENT` (empty file), `400 INVALID_REQUEST` (missing `file` part or not multipart), `413 FILE_TOO_LARGE`, `415 UNSUPPORTED_DOCUMENT_FORMAT`, `422 DOCUMENT_PROCESSING_FAILED` (corrupt file or no extractable text).

```json
{
  "timestamp": "2026-12-19T15:10:03.998055Z",
  "status": 415,
  "error": "Unsupported Media Type",
  "code": "UNSUPPORTED_DOCUMENT_FORMAT",
  "message": "Unsupported file type for 'tool.exe'. Supported formats: .pdf, .docx, .txt",
  "path": "/api/documents/upload",
  "correlationId": "6a4c4683-77f9-4c9a-9a85-8bc7c88d7dc1"
}
```

```json
{
  "timestamp": "2026-12-19T15:10:04.041281Z",
  "status": 400,
  "error": "Bad Request",
  "code": "INVALID_DOCUMENT",
  "message": "No file content received; send a non-empty multipart field 'file'",
  "path": "/api/documents/upload",
  "correlationId": "9b4e4057-ea6a-4b51-a1b4-d16ffca292f0"
}
```

### `GET /api/documents`

Lists every indexed document, oldest first by upload time. Returns `200` with `DocumentMetadata[]`.

```bash
curl -s http://localhost:8080/api/documents
```

```json
[
  {
    "documentId": "doc-dd1d29aaf520",
    "filename": "zebp-annual-programme-review-fy2025.pdf",
    "contentType": "application/pdf",
    "fileSize": 23201,
    "uploadedAt": "2026-12-19T15:09:03.867477Z",
    "status": "INDEXED",
    "pageNumbersAvailable": true,
    "pageCount": 14,
    "characterCount": 14131,
    "chunkCount": 20,
    "contentTruncated": false
  },
  {
    "documentId": "doc-7fec677a02f4",
    "filename": "zebp-independent-assurance-review.docx",
    "contentType": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
    "fileSize": 40897,
    "uploadedAt": "2026-12-19T15:09:04.071204Z",
    "status": "INDEXED",
    "pageNumbersAvailable": false,
    "pageCount": null,
    "characterCount": 9083,
    "chunkCount": 13,
    "contentTruncated": false
  }
]
```

| Field | Type | Description |
| --- | --- | --- |
| `uploadedAt` | timestamp | Upload (or re-index) time |
| `pageCount` | integer or null | PDF page count; `null` for DOCX/TXT |
| `characterCount` | integer | Extracted characters |
| `contentTruncated` | boolean | `true` if extraction stopped at 5,000,000 characters (`documind.storage.max-extracted-characters`) |

The other fields are the same as in the upload response.

### `GET /api/documents/{documentId}`

Returns the document's metadata plus the first 1,000 extracted characters, so you can check that extraction worked. Returns `200` with `DocumentDetailsResponse`, or `404 DOCUMENT_NOT_FOUND`.

```bash
curl -s http://localhost:8080/api/documents/doc-dd1d29aaf520
```

```json
{
  "metadata": {
    "documentId": "doc-dd1d29aaf520",
    "filename": "zebp-annual-programme-review-fy2025.pdf",
    "contentType": "application/pdf",
    "fileSize": 23201,
    "uploadedAt": "2026-12-19T15:09:03.867477Z",
    "status": "INDEXED",
    "pageNumbersAvailable": true,
    "pageCount": 14,
    "characterCount": 14131,
    "chunkCount": 20,
    "contentTruncated": false
  },
  "contentPreview": "FICTIONAL - NRTA ZEBP Annual Review FY2025 Page 1\n\nFICTIONAL DOCUMENT - created for the DocuMind demonstration. …"
}
```

### `DELETE /api/documents/{documentId}`

Deletes the stored file, its metadata and its chunks from the index. Returns `204 No Content` with an empty body, or `404 DOCUMENT_NOT_FOUND`. Investigations that already exist keep their copy of the evidence passages.

```bash
curl -s -o /dev/null -w '%{http_code}\n' -X DELETE -H 'X-Correlation-Id: docs-delete-example' \
  http://localhost:8080/api/documents/doc-9379f8894d1a
# 204   (response header: X-Correlation-Id: docs-delete-example)
```

Deleting the same document again:

```json
{
  "timestamp": "2026-12-19T15:10:03.663428Z",
  "status": 404,
  "error": "Not Found",
  "code": "DOCUMENT_NOT_FOUND",
  "message": "Document not found: doc-9379f8894d1a",
  "path": "/api/documents/doc-9379f8894d1a",
  "correlationId": "af044a6c-77c9-451c-a419-25340f657f6b"
}
```

---

## Investigations

### `POST /api/investigations`

Runs a complete investigation synchronously: Planner → Researcher → Analyst → Report Generator.

**Request body:** `InvestigationRequest`

| Field | Type | Required | Default | Rules | Meaning |
| --- | --- | --- | --- | --- | --- |
| `question` | string | yes | | not blank, ≤ 2000 chars | The investigation question |
| `maxSubQuestions` | integer | no | 5 | 1–10 | Upper limit on the planner's sub-questions |
| `topK` | integer | no | 5 | 1–20 | Passages retrieved per sub-question (before deduplication) |
| `documentIds` | string[] | no | all documents | ≤ 100; every ID must exist | Restricts retrieval to these documents |

```bash
curl -s -H 'Content-Type: application/json' -H 'X-Correlation-Id: demo-large-documents' \
  http://localhost:8080/api/investigations -d '{
  "question": "Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?",
  "maxSubQuestions": 5,
  "topK": 8,
  "documentIds": ["doc-dd1d29aaf520", "doc-7fec677a02f4"]
}'
```

**200 OK**: `InvestigationResponse`. This shortened example comes from the real run; the full body is in [demo/large-documents/04-investigation-response.json](demo/large-documents/04-investigation-response.json).

```json
{
  "investigationId": "inv-bd3a5f79c55b",
  "status": "COMPLETED",
  "question": "Is the Northbridge zero-emission bus programme on track …?",
  "evidenceAssessment": "SUFFICIENT",
  "durationMs": 7214,
  "traceUrl": "/api/investigations/inv-bd3a5f79c55b/trace",
  "report": {
    "question": "Is the Northbridge zero-emission bus programme on track …?",
    "executiveSummary": "The Northbridge zero-emission bus programme's status is subject to conflicting assessments regarding its schedule and budget, … [E3][E4][E5]. …",
    "investigationScope": "The investigation decomposed the question into 3 sub-question(s) and searched 2 document(s) (33 chunks) using local-bm25 retrieval; 12 evidence passage(s) from 2 document(s) were retrieved. …",
    "investigationQuestions": [
      {"subQuestionId": "SQ1", "question": "Is the Northbridge zero-emission bus programme currently on schedule and within its allocated budget?", "status": "CONFLICTING_EVIDENCE"},
      {"subQuestionId": "SQ2", "question": "What performance and reliability data are available for the new battery-electric bus fleet?", "status": "CONFLICTING_EVIDENCE"},
      {"subQuestionId": "SQ3", "question": "What are the primary remaining risks and challenges facing the Northbridge zero-emission bus programme?", "status": "ANSWERED"}
    ],
    "keyFindings": [
      {"findingId": "F2", "subQuestionId": "SQ2", "statement": "The mean distance between failures (MDBF) for the battery-electric fleet was 14,200 km, compared with 11,800 km for the replaced diesel buses.", "type": "FACT", "confidence": "HIGH", "citations": ["E5"]}
    ],
    "detailedAnalysis": "Regarding schedule and budget (SQ1), conflicting evidence exists. … [E3] … [E1][E4][E8] …",
    "conflicts": [
      {
        "conflictId": "C1",
        "subQuestionId": "SQ1",
        "description": "Whether the programme is on schedule and within its approved budget.",
        "sideA": {"statement": "The Programme Office assesses the programme remains on track to complete within the approved budget of 142.0 million USD and have all 150 buses in revenue service by December 2026.", "evidenceIds": ["E3"]},
        "sideB": {"statement": "The independent assurance review forecasts a completion cost of 147.6 million USD (5.6 million USD over budget) and states that all 150 buses are unlikely to be in revenue service before March 2027.", "evidenceIds": ["E1", "E4", "E8"]},
        "uncertaintyNote": "The Programme Office review and the Independent Assurance Review reach contradictory conclusions regarding final costs and schedule completion dates."
      }
    ],
    "evidenceGaps": [],
    "conclusion": "… significant discrepancies remain between internal and independent assessments of the programme's budget and schedule [E3][E4][E5][E11]. …",
    "evidenceAssessment": "SUFFICIENT",
    "sources": [
      {
        "evidenceId": "E5",
        "documentId": "doc-dd1d29aaf520",
        "documentName": "zebp-annual-programme-review-fy2025.pdf",
        "pageNumber": 7,
        "pageLabel": "Page 7",
        "chunkId": "doc-dd1d29aaf520-c0012",
        "passage": "FICTIONAL - NRTA ZEBP Annual Review FY2025 Page 7\n\n6. Fleet reliability and availability\nFleet availability in this review is the share of scheduled bus-hours …",
        "relevanceScore": 0.5509,
        "verified": true
      },
      {
        "evidenceId": "E4",
        "documentId": "doc-7fec677a02f4",
        "documentName": "zebp-independent-assurance-review.docx",
        "pageNumber": null,
        "pageLabel": "Page unavailable",
        "chunkId": "doc-7fec677a02f4-c0004",
        "passage": "Cost: the forecast at completion is understated. We estimate 147.6 million USD, …",
        "relevanceScore": 0.2766,
        "verified": true
      }
    ],
    "limitations": [
      "Evidence retrieval is keyword-based (BM25); passages that use different wording from the question may not have been retrieved.",
      "Page numbers are unavailable for some sources (for example DOCX or TXT files); those citations are marked 'Page unavailable'."
    ],
    "markdown": "# Investigation Report\n\n**Question:** …"
  }
}
```

Field details are in [InvestigationResponse and InvestigationReport](#investigationresponse-and-investigationreport).

**Insufficient evidence still returns 200.** When the documents cannot answer the question, the call still returns `200`. The response then has `evidenceAssessment: "INSUFFICIENT"`, no findings and no sources, and the report says so explicitly. Real example ([full response](demo/large-documents/insufficient-evidence/response.json)):

```json
{
  "investigationId": "inv-c9ce03900782",
  "status": "COMPLETED",
  "evidenceAssessment": "INSUFFICIENT",
  "report": {
    "executiveSummary": "The available evidence is insufficient to fully answer the investigation question. The retrieved passages did not support an answer to any of the 2 investigation sub-questions. No conclusions are drawn because they would not be supported by document evidence.",
    "investigationQuestions": [
      {"subQuestionId": "SQ1", "question": "How many hydrogen fuel-cell buses is Northbridge purchasing or ordering?", "status": "UNANSWERED"},
      {"subQuestionId": "SQ2", "question": "What is the agreed price per kilogram in the hydrogen supply contract?", "status": "UNANSWERED"}
    ],
    "keyFindings": [],
    "evidenceGaps": [
      {"gapId": "G1", "subQuestionId": "SQ1", "description": "No evidence was retrieved regarding the number of hydrogen fuel-cell buses Northbridge is purchasing or ordering."},
      {"gapId": "G2", "subQuestionId": "SQ2", "description": "The retrieved evidence discusses battery degradation, emissions, workforce risks, and programme costs, but contains no information on the price per kilogram in the hydrogen supply contract."}
    ],
    "sources": []
  }
}
```

**Errors:**

| HTTP | Code | When |
| --- | --- | --- |
| 400 | `INVALID_REQUEST` | Validation failed (`details` lists each field) or the JSON is malformed |
| 404 | `DOCUMENT_NOT_FOUND` | A `documentIds` entry does not exist (checked before any agent runs) |
| 422 | `NO_DOCUMENTS_AVAILABLE` | No documents have been uploaded |
| 422 | `INVALID_LLM_OUTPUT` / `AGENT_OUTPUT_INVALID` | An agent's LLM output was still unusable after all attempts |
| 503 | `LLM_UNAVAILABLE` / `LLM_TIMEOUT` | Provider not configured, auth/model/quota error, or timeout |

When an agent fails, the error body also contains `investigationId`, `failedAgent` and the trace URL. The failed investigation is stored, so you can inspect its trace.

```json
{
  "timestamp": "2026-12-19T15:10:44.656280Z",
  "status": 503,
  "error": "Service Unavailable",
  "code": "LLM_UNAVAILABLE",
  "message": "Investigation inv-3a06edf64369 failed: Investigation Planner failed: LLM call 'investigation-planning' failed with HTTP 404 (unknown model? check LLM_MODEL): Failed to generate content",
  "path": "/api/investigations",
  "correlationId": "demo-large-failure",
  "investigationId": "inv-3a06edf64369",
  "failedAgent": "Investigation Planner",
  "details": ["Execution trace: /api/investigations/inv-3a06edf64369/trace"]
}
```

Validation and other request errors captured from the same instance:

```json
{
  "timestamp": "2026-12-19T15:10:03.907122Z",
  "status": 400,
  "error": "Bad Request",
  "code": "INVALID_REQUEST",
  "message": "Request validation failed",
  "path": "/api/investigations",
  "correlationId": "dd560263-3e99-4f5b-a9a8-8896ec422677",
  "details": ["question: must not be blank", "topK: must be less than or equal to 20"]
}
```

```json
{
  "timestamp": "2026-12-19T15:10:03.952517Z",
  "status": 404,
  "error": "Not Found",
  "code": "DOCUMENT_NOT_FOUND",
  "message": "Document not found: doc-000000000000",
  "path": "/api/investigations",
  "correlationId": "1ddcb03b-17b3-4121-88d7-a15fb22588de"
}
```

```json
{
  "timestamp": "2026-12-19T15:10:52.682470Z",
  "status": 422,
  "error": "Unprocessable Content",
  "code": "NO_DOCUMENTS_AVAILABLE",
  "message": "No documents have been uploaded. Upload documents with POST /api/documents/upload first.",
  "path": "/api/investigations",
  "correlationId": "00ed7434-4e74-4e34-a680-0ccbbee4219d"
}
```

### `GET /api/investigations`

Returns summaries of the investigations held in memory (at most 200), most recent first. Failed investigations are included.

```json
[
  {
    "investigationId": "inv-bd3a5f79c55b",
    "status": "COMPLETED",
    "question": "Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?",
    "evidenceAssessment": "SUFFICIENT",
    "startedAt": "2026-12-19T15:09:04.268030Z",
    "durationMs": 7214
  },
  {
    "investigationId": "inv-70e6e80c12a9",
    "status": "COMPLETED",
    "question": "Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?",
    "evidenceAssessment": "PARTIALLY_SUFFICIENT",
    "startedAt": "2026-12-19T15:07:36.219212Z",
    "durationMs": 6686
  }
]
```

Both runs asked the same question. Run 1 (`inv-70e6e80c12a9`) used `topK=5` and an earlier build of the sample PDF, which had a longer page footer. It retrieved 11 passages and reported only the availability conflict (`PARTIALLY_SUFFICIENT`, 1 gap). Run 2 (`inv-bd3a5f79c55b`) used `topK=8`. It retrieved 12 passages, including the DOCX passages with the 147.6 M USD forecast and the March 2027 date, and reported both the budget/schedule conflict and the availability conflict. With keyword retrieval, a larger `topK` gives the Analyst more cross-document context, which is why the large-document demo defaults to `topK=8`.

### `GET /api/investigations/{investigationId}`

Returns the same `InvestigationResponse` as the `POST`. For a failed investigation, `report` and `evidenceAssessment` are `null` and `status` is `FAILED`. Unknown IDs return:

```json
{
  "timestamp": "2026-12-19T15:10:03.812197Z",
  "status": 404,
  "error": "Not Found",
  "code": "INVESTIGATION_NOT_FOUND",
  "message": "Investigation not found: inv-doesnotexist",
  "path": "/api/investigations/inv-doesnotexist",
  "correlationId": "b78241d9-4e7a-49d8-a48b-f44533992c18"
}
```

Investigations are held in memory only, so after a restart every earlier ID returns `404`.

### `GET /api/investigations/{investigationId}/trace`

Returns the execution trace: one entry per agent (always 4, in execution order) plus a timestamped history. It is available for both completed and failed investigations.

Successful run, shortened ([full trace](demo/large-documents/06-trace.json)):

```json
{
  "investigationId": "inv-bd3a5f79c55b",
  "correlationId": "demo-large-documents",
  "status": "COMPLETED",
  "startedAt": "2026-12-19T15:09:04.268030Z",
  "completedAt": "2026-12-19T15:09:11.482854Z",
  "totalDurationMs": 7214,
  "failure": null,
  "agents": [
    {
      "agent": "INVESTIGATION_PLANNER", "agentName": "Investigation Planner", "status": "SUCCESS",
      "startedAt": "2026-12-19T15:09:04.268199Z", "endedAt": "2026-12-19T15:09:05.832278Z", "durationMs": 1563,
      "inputSummary": "question=\"Is the Northbridge zero-emission bus programme on track …\", maxSubQuestions=5",
      "outputSummary": "3 sub-questions: SQ1 Is the Northbridge zero-emission bus programme currently on schedule and with... | SQ2 … | SQ3 …",
      "attempts": 1, "retryCount": 0, "failedAttempts": [], "errorCode": null, "errorMessage": null,
      "tokenUsage": {"promptTokens": 368, "completionTokens": 393, "totalTokens": 761},
      "warnings": []
    },
    {
      "agent": "EVIDENCE_RESEARCHER", "agentName": "Evidence Researcher", "status": "SUCCESS", "durationMs": 4,
      "inputSummary": "3 sub-questions, topK=8, documents=[doc-dd1d29aaf520, doc-7fec677a02f4]",
      "outputSummary": "12 evidence items from 2 documents (33 chunks searched); 3 of 3 sub-questions have evidence",
      "attempts": 1, "retryCount": 0, "failedAttempts": [], "tokenUsage": null, "warnings": []
    },
    {
      "agent": "EVIDENCE_ANALYST", "agentName": "Evidence Analyst", "status": "SUCCESS", "durationMs": 2918,
      "inputSummary": "3 sub-questions, 12 evidence items",
      "outputSummary": "SUFFICIENT: 6 findings, 2 conflicts, 0 gaps, 0 unanswered",
      "attempts": 1, "retryCount": 0, "failedAttempts": [], "tokenUsage": {"totalTokens": 4873}, "warnings": []
    },
    {
      "agent": "REPORT_GENERATOR", "agentName": "Report Generator", "status": "SUCCESS", "durationMs": 2726,
      "inputSummary": "SUFFICIENT analysis: 6 findings, 2 conflicts, 0 gaps, 12 evidence items",
      "outputSummary": "SUFFICIENT report: 6 key findings, 2 conflicts, 10 sources cited",
      "attempts": 1, "retryCount": 0, "failedAttempts": [],
      "tokenUsage": {"promptTokens": 4153, "completionTokens": 787, "totalTokens": 4940}, "warnings": []
    }
  ],
  "history": [
    {"timestamp": "2026-12-19T15:09:04.268188Z", "message": "Investigation created"},
    {"timestamp": "2026-12-19T15:09:04.268189Z", "message": "PLANNING: decomposing the question"},
    {"timestamp": "2026-12-19T15:09:05.832283Z", "message": "Plan created with 3 sub-questions"},
    {"timestamp": "2026-12-19T15:09:05.832287Z", "message": "RESEARCHING: retrieving evidence"},
    {"timestamp": "2026-12-19T15:09:05.836878Z", "message": "Retrieved 12 evidence passages; sub-questions without evidence: 0"},
    {"timestamp": "2026-12-19T15:09:05.836939Z", "message": "ANALYZING: analyzing evidence"},
    {"timestamp": "2026-12-19T15:09:08.755886Z", "message": "Evidence assessed as SUFFICIENT (2 conflicts, 0 gaps)"},
    {"timestamp": "2026-12-19T15:09:08.755946Z", "message": "REPORTING: generating report"},
    {"timestamp": "2026-12-19T15:09:11.482840Z", "message": "COMPLETED: report generated with 10 cited sources"}
  ]
}
```

In a failed run, the agent that failed has `status: FAILED` and its `failedAttempts` list contains entries such as `{attempt, errorCode, message, retryable, durationMs}`. The agents after it are `SKIPPED`, with `outputSummary: "Skipped because Investigation Planner failed"` ([full failed trace](demo/large-documents/agent-failure/trace.json)).

---

## Operational endpoints

| Method | Path | Description |
| --- | --- | --- |
| `GET` | `/actuator/health` | `{"groups":["liveness","readiness"],"status":"UP"}` |
| `GET` | `/actuator/info` | Application info |
| `GET` | `/v3/api-docs` | OpenAPI 3.1 JSON |
| `GET` | `/swagger-ui.html` | Swagger UI (redirects to `/swagger-ui/index.html`) |

## Errors

Every error has the same JSON shape (`ErrorResponse`). Fields that are `null` are left out.

| Field | Description |
| --- | --- |
| `timestamp` | When the error occurred |
| `status` / `error` | HTTP status code and reason |
| `code` | Stable DocuMind error code (see table) |
| `message` | Human-readable message. Secrets are redacted. |
| `path` | Request path |
| `correlationId` | Same value as the `X-Correlation-Id` header |
| `investigationId`, `failedAgent` | Only present when an investigation failed |
| `details` | Validation messages or the trace URL |

| Code | HTTP | Retry advice |
| --- | --- | --- |
| `INVALID_REQUEST` | 400 (or 405/415 for the wrong method or content type) | Fix the request |
| `INVALID_DOCUMENT` | 400 | Send a non-empty `file` part |
| `DOCUMENT_NOT_FOUND` | 404 | Check the ID with `GET /api/documents` |
| `INVESTIGATION_NOT_FOUND` | 404 | The ID is unknown, or the app restarted (investigations are in memory) |
| `NOT_FOUND` | 404 | Unknown endpoint |
| `FILE_TOO_LARGE` | 413 | Upload a file of 20 MB or less |
| `UNSUPPORTED_DOCUMENT_FORMAT` | 415 | Use PDF, DOCX or TXT |
| `DOCUMENT_PROCESSING_FAILED` | 422 | The file is corrupt or has no text layer |
| `NO_DOCUMENTS_AVAILABLE` | 422 | Upload a document first |
| `INVALID_LLM_OUTPUT` / `AGENT_OUTPUT_INVALID` | 422 | Retry the request; the agent already retried internally |
| `LLM_UNAVAILABLE` | 503 | Read the hint in `message`: quota (429), key (401/403) or model (404) |
| `LLM_TIMEOUT` | 503 | Retry, use a faster model, or raise `LLM_TIMEOUT` |
| `INTERNAL_ERROR` | 500 | Search the server logs for the `correlationId` |

## Schemas

### DocumentMetadata

`documentId`, `filename`, `contentType`, `fileSize`, `uploadedAt`, `status` (`UPLOADED|PROCESSING|INDEXED|FAILED`), `pageNumbersAvailable`, `pageCount` (nullable), `characterCount`, `chunkCount`, `contentTruncated`.

### InvestigationResponse and InvestigationReport

| Field | Type | Description |
| --- | --- | --- |
| `investigationId` | string | `inv-…` |
| `status` | enum | `COMPLETED` or `FAILED` once the call returns (`CREATED`, `PLANNING`, `RESEARCHING`, `ANALYZING`, `REPORTING` occur only while it runs) |
| `question` | string | The original question |
| `evidenceAssessment` | enum | `SUFFICIENT`, `PARTIALLY_SUFFICIENT` or `INSUFFICIENT` (see [specification](specification.md#83-evidence-assessment-rules)) |
| `durationMs` | integer | Total wall-clock time |
| `traceUrl` | string | Relative URL of the trace |
| `report.executiveSummary` | string | Short answer with inline citations `[E#]` |
| `report.investigationScope` | string | What was searched, with how many documents, chunks and passages |
| `report.investigationQuestions[]` | `{subQuestionId, question, status}` | `status` is `ANSWERED`, `CONFLICTING_EVIDENCE` or `UNANSWERED` |
| `report.keyFindings[]` | `{findingId, subQuestionId, statement, type, confidence, citations[]}` | `type` is `FACT` or `INTERPRETATION`; `confidence` is `HIGH`, `MEDIUM` or `LOW`; every finding has at least one valid citation |
| `report.detailedAnalysis` | string | Narrative with inline citations |
| `report.conflicts[]` | `{conflictId, subQuestionId, description, sideA, sideB, uncertaintyNote}` | Each side is `{statement, evidenceIds[]}` with at least one valid citation |
| `report.evidenceGaps[]` | `{gapId, subQuestionId, description}` | Missing or unverifiable information |
| `report.conclusion` | string | Conclusion, or an explicit "cannot answer" when the evidence is insufficient |
| `report.sources[]` | `SourceCitation` | Only evidence that is actually cited |
| `report.limitations[]` | string[] | Standard caveats about the method |
| `report.markdown` | string | The whole report rendered as Markdown |

### SourceCitation

| Field | Type | Description |
| --- | --- | --- |
| `evidenceId` | string | `E#`, assigned by the Researcher |
| `documentId`, `documentName` | string | Source document |
| `pageNumber` | integer or null | PDF page number; `null` for DOCX/TXT |
| `pageLabel` | string | `Page 7` or `Page unavailable` |
| `chunkId` | string | `<documentId>-c<NNNN>` |
| `passage` | string | The exact stored chunk text |
| `relevanceScore` | number 0–1 | Weighted share of the query terms found in the passage |
| `verified` | boolean | `true` when chunk, document, page and passage text all match the stored chunk |

### ExecutionTraceResponse

`investigationId`, `correlationId`, `status`, `startedAt`, `completedAt`, `totalDurationMs`, `failure` (`{failedAgent, errorCode, message}` or `null`), `agents[]` (`AgentExecutionTrace`) and `history[]` (`{timestamp, message}`).

`AgentExecutionTrace` contains: `agent` (`INVESTIGATION_PLANNER`, `EVIDENCE_RESEARCHER`, `EVIDENCE_ANALYST` or `REPORT_GENERATOR`), `agentName`, `status` (`SUCCESS`, `FAILED` or `SKIPPED`), `startedAt`, `endedAt`, `durationMs`, `inputSummary`, `outputSummary`, `attempts`, `retryCount`, `failedAttempts[]` (`{attempt, errorCode, message, retryable, durationMs}`), `errorCode`, `errorMessage`, `tokenUsage` (`{promptTokens, completionTokens, totalTokens}`, or `null` when the step made no LLM call), and `warnings[]`.
