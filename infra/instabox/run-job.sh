#!/usr/bin/env bash
set -euo pipefail

# Detached long-form job launcher designed for InstaBox's 600s exec limit.
# Transparently reports engine_used, renderer_used, skills_loaded, and fallback_reason.

JOB_ID="${1:-}"
TITLE="${2:-AI Edited Video}"
ASPECT="${3:-16:9}"
THEME="${4:-editorial-dark}"
MAX_CHUNK_SEC="${5:-90}"
VIDEO_TYPE="${6:-documentary}"
ENGINE="${EDITOR_ENGINE:-antigravity}"
ALLOW_FALLBACK="${ALLOW_FALLBACK:-true}"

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

SKILLS_JSON="$(python3 - "${WORK_DIR}/.agents/skills" <<'PY'
import json, sys
from pathlib import Path
root = Path(sys.argv[1])
skills = sorted(p.parent.name for p in root.glob("*/SKILL.md")) if root.exists() else []
print(json.dumps(skills))
PY
)"

ENGINE_USED="pending"
FALLBACK_REASON="null"

write_status() {
  local state="$1"
  local msg="$2"
  local pct="$3"
  local err="${4:-null}"
  local now
  now="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  local job_json msg_json err_json engine_json reason_json
  job_json="$(printf '%s' "${JOB_ID}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  msg_json="$(printf '%s' "${msg}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  engine_json="$(printf '%s' "${ENGINE_USED}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  err_json="null"
  if [ "${err}" != "null" ]; then
    err_json="$(printf '%s' "${err}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  fi
  reason_json="null"
  if [ "${FALLBACK_REASON}" != "null" ]; then
    reason_json="$(printf '%s' "${FALLBACK_REASON}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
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
  "engine_used": ${engine_json},
  "renderer_used": null,
  "fallback_reason": ${reason_json},
  "skills_loaded": ${SKILLS_JSON},
  "updated_at": "${now}",
  "chunks": []
}
EOF
  mv "${STATUS_FILE}.tmp" "${STATUS_FILE}"
}

write_status "planning" "Launching ${ENGINE} director (${VIDEO_TYPE})" 5

(
  set -euo pipefail
  export PATH="${HOME}/.local/bin:/usr/local/bin:${PATH}"
  export VIDEO_EDITOR_JOBS_DIR="${JOBS_DIR}"
  export VIDEO_EDITOR_TEMPLATES_DIR="${WORK_DIR}/templates/hyperframes"
  export WORK_DIR JOBS_DIR

  SKILL_LIST="$(python3 -c 'import json,sys; print(", ".join(json.loads(sys.argv[1])))' "${SKILLS_JSON}")"
  echo "=== JOB ${JOB_ID} | engine=${ENGINE} | type=${VIDEO_TYPE} | aspect=${ASPECT} | theme=${THEME} ==="
  echo "Loaded skills: ${SKILL_LIST}"

  # 1. Try requested engine first
  if [ "${ENGINE}" = "antigravity" ]; then
    if command -v agy >/dev/null 2>&1 && [ -n "${GEMINI_API_KEY:-}" ]; then
      PROMPT="You are editing job '${JOB_ID}' titled '${TITLE}' (video_type=${VIDEO_TYPE}, aspect=${ASPECT}, theme=${THEME}). Read the script at ${SCRIPT_FILE}. Follow AGENTS.md and apply the shared skills: ${SKILL_LIST}. Call video-editor MCP tools (parse_script, create_project, add_chapter, add_clip with varied kinds including title-card, kinetic-quote, lower-third, data-chart, comparison-split, stat-callout, chapter-roadmap, add_caption, generate_scene for all clips, and lint_project until error_count is 0). Do NOT render yet; leave project.json ready for chunked rendering."
      if "${WORK_DIR}/infra/instabox/antigravity-wrapper.sh" "${JOB_ID}" "${PROMPT}"; then
        if [ -f "${JOB_DIR}/project.json" ]; then
          ENGINE_USED="antigravity"
          echo "OK: Antigravity created project.json"
        else
          FALLBACK_REASON="Antigravity exited 0 without creating project.json"
        fi
      else
        STDERR_SNIP="$(tail -n 3 "${JOB_DIR}/antigravity.stderr.log" 2>/dev/null | tr '\n' ' ' || true)"
        FALLBACK_REASON="agy failed: ${STDERR_SNIP:-check antigravity.stderr.log}"
      fi
    else
      if ! command -v agy >/dev/null 2>&1; then
        FALLBACK_REASON="agy CLI not installed on InstaBox"
      else
        FALLBACK_REASON="GEMINI_API_KEY not set"
      fi
    fi
  elif [ "${ENGINE}" = "antigravity-sdk" ] && [ -f "${WORK_DIR}/infra/instabox/run-job-sdk.py" ]; then
    if python3 "${WORK_DIR}/infra/instabox/run-job-sdk.py" "${JOB_ID}" "${TITLE}" "${ASPECT}" "${THEME}"; then
      [ -f "${JOB_DIR}/project.json" ] && ENGINE_USED="antigravity-sdk" || FALLBACK_REASON="antigravity-sdk did not produce project.json"
    else
      FALLBACK_REASON="antigravity-sdk exited non-zero"
    fi
  elif [ "${ENGINE}" = "gemini-direct" ]; then
    ENGINE_USED="pending-gemini"
  else
    ENGINE_USED="bootstrap"
  fi

  # 2. If Antigravity couldn't produce project.json and GEMINI_API_KEY is available, run REAL Gemini + MCP director!
  if [ ! -f "${JOB_DIR}/project.json" ] && [ "${ENGINE}" != "bootstrap" ] && [ -n "${GEMINI_API_KEY:-}" ] && [ -f "${WORK_DIR}/infra/instabox/gemini-director.py" ]; then
    echo "Running gemini-director.py (real Gemini API + skills + video-editor-mcp)..."
    write_status "planning" "Editing with Gemini Director + all skills + MCP tools" 8
    if python3 "${WORK_DIR}/infra/instabox/gemini-director.py" "${JOB_ID}" "${TITLE}" "${ASPECT}" "${THEME}" "${VIDEO_TYPE}"; then
      ENGINE_USED="gemini-direct"
      echo "OK: gemini-director.py created project.json"
    else
      FALLBACK_REASON="${FALLBACK_REASON}; gemini-direct also failed (see worker.log)"
    fi
  fi

  # 3. Last resort fallback (only if ALLOW_FALLBACK=true)
  if [ ! -f "${JOB_DIR}/project.json" ]; then
    if [ "${ALLOW_FALLBACK}" != "true" ]; then
      write_status "failed" "Director engine failed (strict mode)" 0 "${FALLBACK_REASON}"
      exit 1
    fi
    ENGINE_USED="bootstrap-fallback"
    if [ "${FALLBACK_REASON}" = "null" ]; then
      FALLBACK_REASON="No AI director produced project.json"
    fi
    echo "WARN: Falling back to deterministic bootstrap. Reason: ${FALLBACK_REASON}"
    video-editor --jobs-dir "${JOBS_DIR}" --templates-dir "${WORK_DIR}/templates/hyperframes" \
      bootstrap --job-id "${JOB_ID}" --title "${TITLE}" --script-file "${SCRIPT_FILE}" \
      --aspect "${ASPECT}" --theme "${THEME}"
  fi

  write_status "linting" "Building missing scenes & linting (${ENGINE_USED})" 12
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
