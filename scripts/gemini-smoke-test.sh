#!/usr/bin/env bash
# Verifies the Gemini API key by calling the Gemini Interactions API.
# Usage: ./scripts/gemini-smoke-test.sh ["prompt"]
# Reads LLM_API_KEY / LLM_MODEL / LLM_PROVIDER from the environment, falling back to the .env file.
set -euo pipefail

cd "$(dirname "$0")/.."

load_env_file() {
  local file="$1" key value
  [[ -f "$file" ]] || return 0
  while IFS='=' read -r key value || [[ -n "$key" ]]; do
    [[ "$key" =~ ^[A-Z_][A-Z0-9_]*$ ]] || continue
    value="${value%$'\r'}"
    # Real environment variables take precedence over .env (same rule as Spring Boot).
    if [[ -z "$(printenv "$key" || true)" ]]; then
      export "$key=$value"
    fi
  done < "$file"
}

json_escape() {
  local s="$1"
  s="${s//\\/\\\\}"
  s="${s//\"/\\\"}"
  s="${s//$'\n'/\\n}"
  s="${s//$'\r'/\\r}"
  s="${s//$'\t'/\\t}"
  printf '%s' "$s"
}

load_env_file ".env"

provider="${LLM_PROVIDER:-google-genai}"
if [[ "$provider" != "google-genai" ]]; then
  echo "LLM_PROVIDER is '$provider'; this smoke test only targets Gemini (google-genai). Aborting so a non-Gemini key is not sent to Google." >&2
  exit 1
fi
if [[ -z "${LLM_API_KEY:-}" ]]; then
  echo "LLM_API_KEY is not set. Run ./scripts/setup-env.sh or export LLM_API_KEY." >&2
  exit 1
fi

model="${LLM_MODEL:-gemini-helium}"
prompt="${1:-Explain how AI works in a few words}"
body="{\"model\": \"$(json_escape "$model")\", \"input\": \"$(json_escape "$prompt")\"}"

# The key is passed via a process-substitution header file, so it never appears in the process list.
curl -sS --fail-with-body --max-time 60 \
  "https://generativelanguage.googleapis.com/v1beta/interactions" \
  -H 'Content-Type: application/json' \
  -H @<(printf 'x-goog-api-key: %s\n' "$LLM_API_KEY") \
  -X POST \
  -d "$body"
echo
