#!/usr/bin/env bash
set -euo pipefail

# Safe headless Google Antigravity (`agy`) wrapper.
# Uses GEMINI_API_KEY headlessly so InstaBox never stalls waiting for browser OAuth.

JOB_ID="${1:-}"
PROMPT="${2:-}"
TIMEOUT_SEC="${AGY_TIMEOUT_SEC:-600}"
WORK_DIR="${WORK_DIR:-/data/video-editor}"
JOBS_DIR="${JOBS_DIR:-/data/jobs}"

if [ -z "${JOB_ID}" ] || [ -z "${PROMPT}" ]; then
  echo "Usage: $0 <job_id> <prompt>" >&2
  exit 2
fi

JOB_DIR="${JOBS_DIR}/${JOB_ID}"
mkdir -p "${JOB_DIR}"
LOG_FILE="${JOB_DIR}/antigravity.ndjson"

export PATH="${HOME}/.local/bin:${PATH}"
export VIDEO_EDITOR_JOBS_DIR="${JOBS_DIR}"
export VIDEO_EDITOR_TEMPLATES_DIR="${WORK_DIR}/templates/hyperframes"

if ! command -v agy >/dev/null 2>&1; then
  echo "ERROR: 'agy' CLI not found. Run infra/instabox/setup.sh first." >&2
  exit 127
fi

if [ -z "${GEMINI_API_KEY:-}" ]; then
  echo "ERROR: GEMINI_API_KEY is not set. Pass it via InstaBox Org Secrets or job environment." >&2
  exit 3
fi

# Run non-interactively with explicit mode and timeout to avoid headless stalls
cd "${WORK_DIR}"
agy -p "${PROMPT}" \
  --output-format stream-json \
  --print-timeout "${TIMEOUT_SEC}s" \
  --mode auto \
  >"${LOG_FILE}" 2>"${JOB_DIR}/antigravity.stderr.log"

echo "${LOG_FILE}"
