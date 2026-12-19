# Getting started: run DocuMind locally

This guide walks you from a fresh checkout to a completed investigation on your machine. Run every command from the project root (the folder that contains `pom.xml`).

```mermaid
flowchart LR
    A[1. Install Java 21] --> B[2. Configure LLM credentials]
    B --> C[3. Verify the key<br/>gemini-smoke-test.sh]
    C --> D[4. Build and test<br/>./mvnw -B clean verify]
    D --> E[5. Start the app<br/>./mvnw spring-boot:run]
    E --> F[6. Check health and Swagger]
    F --> G[7. Upload documents]
    G --> H[8. Run an investigation]
    H --> I[9. Read the report and trace]
```

## 1. Prerequisites

| Requirement | Notes |
| --- | --- |
| Java 21 (JDK) | `java -version` must report 21. Tested with Temurin 21.0.11. |
| Maven | Not needed. Use the bundled wrapper, `./mvnw`. |
| An LLM API key | Google Gemini (default) or OpenAI. Not needed for the tests. |
| `curl`, `python3` | Only for the demo scripts. |
| Internet access | Only for LLM calls and the first Maven dependency download. |

## 2. Configure LLM credentials

The key is never hardcoded. It can be supplied through environment variables or the local `.env` file. Pick **one** option.

**Option A: interactive prompt (recommended).** You choose a provider and model, and type the key with input hidden. The values are written to `.env` (git-ignored, mode `600`).

```bash
./scripts/setup-env.sh
```

**Option B: export in the current shell.** Typing the key at the prompt keeps it out of shell history.

```bash
export LLM_PROVIDER=google-genai
export LLM_MODEL=gemini-3.5-flash-lite        # or gemini-helium (the default)
printf 'API key: '; read -rs LLM_API_KEY; echo; export LLM_API_KEY
```

**Option C: copy the template.**

```bash
cp .env.example .env     # then edit: KEY=value, no quotes
```

| Variable | Default | Notes |
| --- | --- | --- |
| `LLM_PROVIDER` | `google-genai` | `google-genai`, `openai` or `none`. With `none` the app starts but investigations fail with `503`. |
| `LLM_API_KEY` | (none) | Required unless `LLM_PROVIDER=none`. Startup fails fast if it is missing. |
| `LLM_MODEL` | `gemini-helium` / `gpt-5.4-mini` | Any chat model your key can access. |
| `LLM_TEMPERATURE` | `0.1` | Low temperature for more consistent structured output. |
| `LLM_TIMEOUT` | `90s` | Per LLM call. Raise it for slow "thinking" models. |
| `AGENT_MAX_ATTEMPTS` | `3` | Attempts per agent (first try plus retries). |
| `DOCUMIND_STORAGE_DIR` | `./data/uploads` | Where uploaded files are stored. |

> **Free-tier quotas.** On the free tier, `gemini-helium` allowed about 20 requests per day in our testing. Each investigation uses up to 3 LLM calls, so the quota runs out after roughly 6 investigations; after that the API returns `429` and DocuMind reports `LLM_UNAVAILABLE ... (rate limited or quota exhausted)`. `gemini-3.5-flash-lite` has a higher free quota and took 1.5–3 s per call in the demo runs.

`.env` is loaded from the **working directory** (`spring.config.import=optional:file:.env[.properties]`), which is why the app must be started from the project root. Real environment variables override `.env`.

## 3. Verify the key (optional, recommended)

```bash
./scripts/gemini-smoke-test.sh "Reply with OK"
```

This sends one request to the Gemini Interactions API. curl reads the key from a temporary header file, so the key never appears in the process list. A JSON response containing `"status":"completed"` means the key and model work.

## 4. Build and run the tests

```bash
./mvnw -B clean verify
```

Expected result: `Tests run: 66, Failures: 0, Errors: 0` and `BUILD SUCCESS`. The tests need no API key or network access, because they run with `LLM_PROVIDER=none` and a mocked `ChatModel`.

## 5. Start the application

Choose one of the following:

```bash
# a) Maven wrapper (development)
./mvnw spring-boot:run

# b) Executable jar
./mvnw -B -DskipTests package
java -jar target/documind-0.0.1-SNAPSHOT.jar

# c) Different port and storage directory
DOCUMIND_STORAGE_DIR=/tmp/documind/uploads java -jar target/documind-0.0.1-SNAPSHOT.jar --server.port=18080
```

**IntelliJ IDEA:** open `pom.xml` as a project. Under *File → Project Structure → Project*, set the SDK to a JDK 21 and the language level to 21. Then run `DocuMindApplication` with the working directory set to the project root.

Startup is complete when the log shows `Started DocuMindApplication in … seconds`.

## 6. Check that it is running

```bash
curl -s http://localhost:8080/actuator/health
# {"groups":["liveness","readiness"],"status":"UP"}
```

| URL | Purpose |
| --- | --- |
| <http://localhost:8080/swagger-ui.html> | Interactive API (Swagger UI) |
| <http://localhost:8080/v3/api-docs> | OpenAPI 3.1 JSON (a snapshot is saved in [openapi.json](openapi.json)) |
| <http://localhost:8080/actuator/health> | Liveness/readiness |

## 7. Upload documents

PDF, DOCX and TXT files up to 20 MB are accepted. PDFs must contain a text layer: scanned PDFs that are only images are rejected, because there is no OCR.

```bash
curl -s -F "file=@samples/large/zebp-annual-programme-review-fy2025.pdf" http://localhost:8080/api/documents/upload
curl -s -F "file=@samples/large/zebp-independent-assurance-review.docx" http://localhost:8080/api/documents/upload
```

Each upload returns a `documentId`, for example `doc-dd1d29aaf520`. You will need these IDs in the next step.

## 8. Run an investigation

```bash
curl -s -H 'Content-Type: application/json' -H 'X-Correlation-Id: my-first-run' \
  http://localhost:8080/api/investigations -d '{
    "question": "Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?",
    "maxSubQuestions": 5,
    "topK": 8,
    "documentIds": ["<pdf-document-id>", "<docx-document-id>"]
  }' > investigation.json
```

The call is synchronous and returns when the report is ready. Expect 5–45 seconds, depending on the model.

To print just the readable report:

```bash
python3 -c "import json; print(json.load(open('investigation.json'))['report']['markdown'])"
```

## 9. Inspect the trace

```bash
curl -s http://localhost:8080/api/investigations/<investigationId>/trace | python3 -m json.tool
```

The trace shows, for each of the four agents, the status, duration, attempts, failed attempts, token usage and warnings. See [api-reference.md](api-reference.md#get-apiinvestigationsinvestigationidtrace).

## One-command demos

```bash
./scripts/demo.sh                        # 3 scenarios: success, conflict, insufficient evidence (small samples)
./scripts/demo-large-documents.sh        # 14-page PDF + DOCX, saves every request/response
```

Both scripts accept a base URL (default `http://localhost:8080`). `demo-large-documents.sh` writes its output to `target/demo-large/` by default; set `DEMO_OUTPUT_DIR` to change this. The committed results of one run are in [demo/large-documents/](demo/large-documents/README.md).

## Data and persistence

| Data | Where | Survives restart? |
| --- | --- | --- |
| Uploaded files | `DOCUMIND_STORAGE_DIR` as `<documentId>__<filename>` | Yes. They are re-indexed at startup (`reindex-on-startup: true`). |
| Chunk index, metadata | In memory | Rebuilt from the files at startup |
| Investigations and traces | In memory (last 200, oldest evicted) | **No**. After a restart, `GET /api/investigations/{id}` returns `404`. |

To reset everything, stop the app and delete `data/uploads/`.

## Stopping the app

Press `Ctrl+C` in the terminal that is running the app, or stop the run configuration in your IDE.

## Troubleshooting

| Symptom | Cause | Fix |
| --- | --- | --- |
| Startup fails: `Incomplete Google GenAI configuration: Provide 'api-key' for Gemini API …` | `LLM_API_KEY` is empty or missing (also happens when the app is not started from the project root, so `.env` is not found) | Run `./scripts/setup-env.sh`, or start the app from the project root |
| Startup fails: `must be one of: google-genai (Gemini), openai, none` | Typo in `LLM_PROVIDER` | Use `google-genai`, `openai` or `none` |
| `503 LLM_UNAVAILABLE … (rate limited or quota exhausted)` | HTTP 429 from the provider | Wait for the quota to reset or switch `LLM_MODEL` (for example `gemini-3.5-flash-lite`) |
| `503 LLM_UNAVAILABLE … (check LLM_API_KEY)` | HTTP 401/403 | Use a valid key for the chosen provider |
| `503 LLM_UNAVAILABLE … (unknown model? check LLM_MODEL)` | HTTP 404 | Fix the model name (example: [agent-failure demo](demo/large-documents/agent-failure/response.json)) |
| `503 LLM_TIMEOUT` | The model is slower than `LLM_TIMEOUT` | Use a faster model or set `LLM_TIMEOUT=180s` |
| `422 NO_DOCUMENTS_AVAILABLE` | No documents have been uploaded | Upload at least one document first |
| `422 DOCUMENT_PROCESSING_FAILED` | Corrupt file, or a PDF without a text layer | Use a text-based PDF, DOCX or TXT |
| `413 FILE_TOO_LARGE` | File is larger than 20 MB | Split the file or raise `documind.storage.max-file-size` |
| IntelliJ: `Cannot compile module 'documind' configured for JVM target 5` | The IDE module language level is not set | Set the project SDK and language level to 21, then reload the Maven project |
| `Port 8080 was already in use` | Another instance is running | Stop it or use `--server.port=18080` |
| Investigation found nothing although the topic is in the document | BM25 is keyword-based | Rephrase using the document's own terms, or raise `topK` |
