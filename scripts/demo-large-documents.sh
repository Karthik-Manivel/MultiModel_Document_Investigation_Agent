#!/usr/bin/env bash
# Large-document demo: uploads the fictional ZEBP annual programme review (14-page PDF) and the independent
# assurance review (DOCX), runs one investigation through the REST API, and saves every request and response.
#
# Usage:  scripts/demo-large-documents.sh [base-url]          (default: http://localhost:8080)
# Env:    DEMO_OUTPUT_DIR  output directory (default: target/demo-large)
#         DEMO_QUESTION    override the investigation question
#         DEMO_TOP_K       passages retrieved per sub-question, 1-20 (default: 8)
#         DEMO_MAX_SUB_QUESTIONS  sub-questions the planner may create, 1-10 (default: 5)
# Needs:  curl, python3, and a running DocuMind instance with a real LLM_PROVIDER / LLM_API_KEY.
#
# Output files:
#   01-upload-pdf.json, 01-upload-docx.json        POST /api/documents/upload responses
#   02-document-pdf.json, 02-document-docx.json    GET  /api/documents/{id} (metadata + preview)
#   03-investigation-request.json                  body sent to POST /api/investigations
#   04-investigation-response.json                 POST /api/investigations response (or error body)
#   05-report.md                                   report.markdown from the response
#   06-trace.json                                  GET  /api/investigations/{id}/trace
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PDF="$ROOT/samples/large/zebp-annual-programme-review-fy2025.pdf"
DOCX="$ROOT/samples/large/zebp-independent-assurance-review.docx"
OUT="${DEMO_OUTPUT_DIR:-$ROOT/target/demo-large}"
QUESTION="${DEMO_QUESTION:-Is the Northbridge zero-emission bus programme on track to finish within budget and on schedule, how reliable is the new battery-electric fleet, and what are the main remaining risks?}"
TOP_K="${DEMO_TOP_K:-8}"
MAX_SUB_QUESTIONS="${DEMO_MAX_SUB_QUESTIONS:-5}"
CORRELATION_ID="demo-large-documents"
mkdir -p "$OUT"

pretty() { python3 -c 'import json,sys; print(json.dumps(json.load(sys.stdin), indent=2, ensure_ascii=False))'; }
field() { python3 -c "import json,sys; print(json.load(open(sys.argv[1])).get(sys.argv[2]) or '')" "$1" "$2"; }

curl -sf "$BASE_URL/actuator/health" >/dev/null || { echo "DocuMind is not reachable at $BASE_URL" >&2; exit 1; }

upload() {
  local file="$1" name="$2" status
  status=$(curl -s -o "$OUT/01-upload-$name.raw" -w '%{http_code}' -H "X-Correlation-Id: $CORRELATION_ID" \
    -F "file=@$file" "$BASE_URL/api/documents/upload")
  pretty < "$OUT/01-upload-$name.raw" > "$OUT/01-upload-$name.json" && rm "$OUT/01-upload-$name.raw"
  if [[ "$status" != "201" ]]; then
    echo "Upload of $(basename "$file") failed with HTTP $status:" >&2; cat "$OUT/01-upload-$name.json" >&2; exit 1
  fi
  local id; id=$(field "$OUT/01-upload-$name.json" documentId)
  curl -s "$BASE_URL/api/documents/$id" | pretty > "$OUT/02-document-$name.json"
  python3 - "$OUT/02-document-$name.json" <<'PY' >&2
import json, sys
d = json.load(open(sys.argv[1]))["metadata"]
print(f"  uploaded {d['filename']} -> {d['documentId']} ({d['status']}, {d['chunkCount']} chunks, "
      f"pages: {d.get('pageCount') or 'n/a'}, {d['characterCount']} characters)")
PY
  echo "$id"
}

echo "Uploading large sample documents to $BASE_URL"
PDF_ID=$(upload "$PDF" pdf)
DOCX_ID=$(upload "$DOCX" docx)

python3 - "$QUESTION" "$MAX_SUB_QUESTIONS" "$TOP_K" "$PDF_ID" "$DOCX_ID" > "$OUT/03-investigation-request.json" <<'PY'
import json, sys
print(json.dumps({"question": sys.argv[1], "maxSubQuestions": int(sys.argv[2]), "topK": int(sys.argv[3]),
                  "documentIds": [sys.argv[4], sys.argv[5]]}, indent=2))
PY

echo
echo "Investigating: $QUESTION"
STATUS=$(curl -s -o "$OUT/04-investigation-response.raw" -w '%{http_code}' -H 'Content-Type: application/json' \
  -H "X-Correlation-Id: $CORRELATION_ID" --data-binary "@$OUT/03-investigation-request.json" \
  "$BASE_URL/api/investigations")
pretty < "$OUT/04-investigation-response.raw" > "$OUT/04-investigation-response.json"
rm "$OUT/04-investigation-response.raw"
echo "HTTP $STATUS"

INVESTIGATION_ID=$(field "$OUT/04-investigation-response.json" investigationId)
if [[ -n "$INVESTIGATION_ID" ]]; then
  curl -s "$BASE_URL/api/investigations/$INVESTIGATION_ID/trace" | pretty > "$OUT/06-trace.json"
fi

python3 - "$OUT" <<'PY'
import json, sys
out = sys.argv[1]
d = json.load(open(f"{out}/04-investigation-response.json"))
if not d.get("report"):
    print(json.dumps(d, indent=2))
    sys.exit(0)
r = d["report"]
open(f"{out}/05-report.md", "w").write(r["markdown"])
print(f"investigationId: {d['investigationId']}  status: {d['status']}  assessment: {d['evidenceAssessment']}  "
      f"duration: {d['durationMs']} ms")
print(f"sub-questions: {len(r['investigationQuestions'])}  key findings: {len(r['keyFindings'])}  "
      f"conflicts: {len(r['conflicts'])}  gaps: {len(r['evidenceGaps'])}  sources: {len(r['sources'])}")
for c in r["conflicts"]:
    print(f"  conflict {c['conflictId']}: {c['description']}")
t = json.load(open(f"{out}/06-trace.json"))
for a in t["agents"]:
    tokens = (a.get("tokenUsage") or {}).get("totalTokens", "-")
    print(f"  agent {a['agentName']:<22} {a['status']:<8} {a['durationMs']:>6} ms  attempts {a['attempts']}  tokens {tokens}")
PY

echo
echo "Saved evidence to $OUT"
[[ "$STATUS" == "200" ]]
