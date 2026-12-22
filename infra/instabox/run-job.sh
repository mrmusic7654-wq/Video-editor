#!/usr/bin/env bash
set -euo pipefail

# Detached long-form job launcher designed for InstaBox's 600s exec limit.
# Returns immediately with {"started": true, "job_id": "...", "pid": ...}.
# Poll progress using job-status.sh <job_id>.

JOB_ID="${1:-}"
TITLE="${2:-AI Edited Video}"
ASPECT="${3:-16:9}"
THEME="${4:-editorial-dark}"
MAX_CHUNK_SEC="${5:-90}"
ENGINE="${EDITOR_ENGINE:-antigravity}"

WORK_DIR="${WORK_DIR:-/data/video-editor}"
JOBS_DIR="${JOBS_DIR:-/data/jobs}"
JOB_DIR="${JOBS_DIR}/${JOB_ID}"

if [ -z "${JOB_ID}" ]; then
  echo '{"error":"missing job_id"}' >&2
  exit 2
fi

SCRIPT_FILE="${JOB_DIR}/script.txt"
if [ ! -f "${SCRIPT_FILE}" ]; then
  echo '{"error":"missing script.txt in job directory"}' >&2
  exit 2
fi

mkdir -p "${JOB_DIR}"
STATUS_FILE="${JOB_DIR}/status.json"
RUN_LOG="${JOB_DIR}/worker.log"
PID_FILE="${JOB_DIR}/worker.pid"

write_status() {
  local state="$1"
  local msg="$2"
  local pct="$3"
  local err="${4:-null}"
  local now
  now="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  local job_json msg_json err_json
  job_json="$(printf '%s' "${JOB_ID}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  msg_json="$(printf '%s' "${msg}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  err_json="null"
  if [ "${err}" != "null" ]; then
    err_json="$(printf '%s' "${err}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  fi
  cat >"${STATUS_FILE}.tmp" <<EOF
{
  "job_id": ${job_json},
  "state": "${state}",
  "phase_message": ${msg_json},
  "progress_pct": ${pct},
  "total_chunks": 0,
  "completed_chunks": 0,
  "output_mp4": null,
  "error": ${err_json},
  "updated_at": "${now}",
  "chunks": []
}
EOF
  mv "${STATUS_FILE}.tmp" "${STATUS_FILE}"
}

write_status "planning" "Launching ${ENGINE} director pipeline" 5

(
  set -euo pipefail
  export PATH="${HOME}/.local/bin:/usr/local/bin:${PATH}"
  export VIDEO_EDITOR_JOBS_DIR="${JOBS_DIR}"
  export VIDEO_EDITOR_TEMPLATES_DIR="${WORK_DIR}/templates/hyperframes"

  if [ "${ENGINE}" = "antigravity" ] && command -v agy >/dev/null 2>&1 && [ -n "${GEMINI_API_KEY:-}" ]; then
    PROMPT="You are editing job '${JOB_ID}' titled '${TITLE}' (aspect=${ASPECT}, theme=${THEME}). Read the script at ${SCRIPT_FILE}. Follow AGENTS.md and use the shared skills (longform-director, hyperframes-scenes, kinetic-captions, audio-mix-and-pacing, color-and-motion, qa-linter). Call video-editor MCP tools to parse_script, create_project, add chapters/clips/captions, generate_scene for all clips, and lint_project until error_count is 0. Do NOT render yet; leave project.json ready for chunked rendering."
    "${WORK_DIR}/infra/instabox/antigravity-wrapper.sh" "${JOB_ID}" "${PROMPT}" || {
      echo "WARN: Antigravity edit pass failed, falling back to deterministic bootstrap."
      video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
        bootstrap --job-id "${JOB_ID}" --title "${TITLE}" --script-file "${SCRIPT_FILE}" \
        --aspect "${ASPECT}" --theme "${THEME}"
    }
  elif [ "${ENGINE}" = "antigravity-sdk" ] && [ -f "${WORK_DIR}/infra/instabox/run-job-sdk.py" ]; then
    python3 "${WORK_DIR}/infra/instabox/run-job-sdk.py" "${JOB_ID}" "${TITLE}" "${ASPECT}" "${THEME}"
  else
    video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
      bootstrap --job-id "${JOB_ID}" --title "${TITLE}" --script-file "${SCRIPT_FILE}" \
      --aspect "${ASPECT}" --theme "${THEME}"
  fi

  # Ensure project.json exists even if agent exited early
  if [ ! -f "${JOB_DIR}/project.json" ]; then
    video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
      bootstrap --job-id "${JOB_ID}" --title "${TITLE}" --script-file "${SCRIPT_FILE}" \
      --aspect "${ASPECT}" --theme "${THEME}"
  fi

  write_status "linting" "Building missing scenes and running QA lint" 12
  video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
    build-scenes --job-id "${JOB_ID}"
  video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
    lint --job-id "${JOB_ID}" || echo "WARN: Lint reported issues; continuing to render."

  video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
    render --job-id "${JOB_ID}" --max-chunk-sec "${MAX_CHUNK_SEC}"
) >"${RUN_LOG}" 2>&1 &

PID=$!
echo "${PID}" >"${PID_FILE}"

echo "{\"started\":true,\"job_id\":\"${JOB_ID}\",\"pid\":${PID},\"engine\":\"${ENGINE}\"}"
