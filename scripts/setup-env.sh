#!/usr/bin/env bash
# Prompts for the LLM provider, model and API key, and stores them in the git-ignored .env file.
# The API key is read with hidden input and is never echoed or passed as a command-line argument.
set -euo pipefail

cd "$(dirname "$0")/.."
readonly ENV_FILE=".env"
readonly MANAGED_KEYS_REGEX='^(LLM_PROVIDER|LLM_MODEL|LLM_API_KEY)='

if [[ ! -t 0 ]]; then
  echo "This script is interactive; run it from a terminal." >&2
  exit 1
fi

read -r -p "LLM provider [google-genai (Gemini) | openai] (default: google-genai): " provider
provider="${provider:-google-genai}"
case "$provider" in
  google-genai|gemini) provider="google-genai"; default_model="gemini-helium" ;;
  openai) default_model="gpt-5.4-mini" ;;
  *) echo "Unsupported provider '$provider'. Use google-genai or openai." >&2; exit 1 ;;
esac

read -r -p "Model (default: $default_model): " model
model="${model:-$default_model}"
if [[ ! "$model" =~ ^[A-Za-z0-9._:/-]+$ ]]; then
  echo "Invalid model name '$model'." >&2
  exit 1
fi

read -r -s -p "API key (input hidden): " api_key
echo
if [[ -z "$api_key" ]]; then
  echo "API key must not be empty." >&2
  exit 1
fi
if [[ ! "$api_key" =~ ^[A-Za-z0-9._-]+$ ]]; then
  echo "API key contains unexpected characters (whitespace, quotes or backslashes are not allowed)." >&2
  exit 1
fi

umask 077
tmp_file="$(mktemp "${ENV_FILE}.XXXXXX")"
trap 'rm -f "$tmp_file"' EXIT

# Keep any unrelated settings already present in .env; replace only the LLM_* entries.
if [[ -f "$ENV_FILE" ]]; then
  grep -Ev "$MANAGED_KEYS_REGEX" "$ENV_FILE" > "$tmp_file" || true
fi
{
  echo "LLM_PROVIDER=$provider"
  echo "LLM_MODEL=$model"
  echo "LLM_API_KEY=$api_key"
} >> "$tmp_file"

chmod 600 "$tmp_file"
mv "$tmp_file" "$ENV_FILE"
trap - EXIT

echo "Saved LLM_PROVIDER=$provider, LLM_MODEL=$model and LLM_API_KEY=****${api_key: -4} to $ENV_FILE (mode 600, git-ignored)."
