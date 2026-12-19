#!/usr/bin/env bash
# DocuMind demo: uploads the sample documents and runs the three demonstration scenarios
# (successful investigation, conflicting evidence, insufficient evidence) against a running instance.
#
# Usage: scripts/demo.sh [base-url]      (default: http://localhost:8080)
# Requires: curl, python3 (for pretty-printing). The app must run with a real LLM_PROVIDER/LLM_API_KEY.
set -euo pipefail

BASE_URL="${1:-http://localhost:8080}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SAMPLES="$ROOT/samples"
OUT="${DEMO_OUTPUT_DIR:-$ROOT/target/demo}"
mkdir -p "$OUT"

json_field() { python3 -c "import json,sys; d=json.load(sys.stdin); print(d.get('$1') or '')"; }

curl -sf "$BASE_URL/actuator/health" >/dev/null || { echo "DocuMind is not reachable at $BASE_URL" >&2; exit 1; }

upload() {
  local file="$1" response
  response=$(curl -s -F "file=@$file" "$BASE_URL/api/documents/upload")
  echo "  uploaded $(basename "$file") -> $(echo "$response" | json_field documentId) ($(echo "$response" | json_field status))" >&2
  echo "$response" | json_field documentId
}

investigate() {
  local name="$1" body="$2" status
  echo
  echo "=== Scenario: $name"
  status=$(curl -s -o "$OUT/$name.json" -w '%{http_code}' -H 'Content-Type: application/json' \
    -H "X-Correlation-Id: demo-$name" -d "$body" "$BASE_URL/api/investigations")
  echo "HTTP $status - full response: $OUT/$name.json"
  python3 - "$OUT/$name.json" "$OUT/$name.md" <<'PY'
import json, sys
d = json.load(open(sys.argv[1]))
if "report" not in d or d["report"] is None:
    print(json.dumps(d, indent=2)); sys.exit(0)
r = d["report"]
open(sys.argv[2], "w").write(r["markdown"])
print(f"investigationId: {d['investigationId']}  status: {d['status']}  assessment: {d['evidenceAssessment']}  duration: {d['durationMs']} ms")
print(f"key findings: {len(r['keyFindings'])}  conflicts: {len(r['conflicts'])}  gaps: {len(r['evidenceGaps'])}  sources: {len(r['sources'])}")
print("executive summary:", r["executiveSummary"])
print(f"markdown report: {sys.argv[2]}")
print(f"trace: {d['traceUrl']}")
PY
}

echo "Uploading sample documents to $BASE_URL"
MIGRATION_A=$(upload "$SAMPLES/migration/microservices-migration-assessment.txt")
MIGRATION_B=$(upload "$SAMPLES/migration/architecture-review-notes.txt")
CONFLICT_A=$(upload "$SAMPLES/conflict/project-status-report.txt")
CONFLICT_B=$(upload "$SAMPLES/conflict/independent-audit-report.pdf")
UNRELATED=$(upload "$SAMPLES/unrelated/office-relocation-memo.txt")

investigate success "{\"question\":\"What are the technical and financial risks of migrating a monolithic application to microservices?\",\"maxSubQuestions\":4,\"topK\":4,\"documentIds\":[\"$MIGRATION_A\",\"$MIGRATION_B\"]}"

investigate conflict "{\"question\":\"How long did the customer accounts migration take, and did it stay within budget?\",\"maxSubQuestions\":3,\"topK\":4,\"documentIds\":[\"$CONFLICT_A\",\"$CONFLICT_B\"]}"

investigate insufficient "{\"question\":\"What were the company's carbon emission reduction targets for 2025?\",\"maxSubQuestions\":3,\"topK\":3,\"documentIds\":[\"$UNRELATED\"]}"
