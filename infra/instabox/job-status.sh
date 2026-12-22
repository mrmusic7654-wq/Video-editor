#!/usr/bin/env bash
set -euo pipefail

JOB_ID="${1:-}"
JOBS_DIR="${JOBS_DIR:-/data/jobs}"
JOB_DIR="${JOBS_DIR}/${JOB_ID}"
STATUS_FILE="${JOB_DIR}/status.json"
PID_FILE="${JOB_DIR}/worker.pid"

if [ -z "${JOB_ID}" ]; then
  echo '{"error":"missing job_id"}' >&2
  exit 2
fi

if [ ! -f "${STATUS_FILE}" ]; then
  echo "{\"job_id\":\"${JOB_ID}\",\"state\":\"queued\",\"phase_message\":\"Waiting to start\",\"progress_pct\":0,\"total_chunks\":0,\"completed_chunks\":0,\"output_mp4\":null,\"error\":null,\"chunks\":[]}"
  exit 0
fi

cat "${STATUS_FILE}"
if [ -f "${PID_FILE}" ]; then
  PID="$(cat "${PID_FILE}" || true)"
  if [ -n "${PID}" ] && ! kill -0 "${PID}" 2>/dev/null; then
    echo "<!-- worker_exited pid=${PID} -->" >&2
  fi
fi
