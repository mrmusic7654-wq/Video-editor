#!/usr/bin/env bash
set -euo pipefail

# One-shot bootstrap for an InstaBox Debian 13 (agent-browser) machine.
# Writes atomic progress JSON to /data/setup-status.json so Android can poll safely
# without hitting InstaBox's 600s exec timeout.

REPO_URL="${REPO_URL:-https://github.com/mrmusic7654-wq/Video-editor.git}"
REPO_BRANCH="${REPO_BRANCH:-arena/9eb5e323-video-editor}"
WORK_DIR="${WORK_DIR:-/data/video-editor}"
JOBS_DIR="${JOBS_DIR:-/data/jobs}"
STATUS_FILE="${SETUP_STATUS_FILE:-/data/setup-status.json}"

mkdir -p "$(dirname "${STATUS_FILE}")" "${WORK_DIR}" "${JOBS_DIR}" "${HOME}/.gemini/config" "${HOME}/.gemini/antigravity-cli"

write_setup_status() {
  local state="$1"
  local step="$2"
  local pct="$3"
  local msg="$4"
  local err="${5:-null}"
  local now
  now="$(date -u +%Y-%m-%dT%H:%M:%SZ)"
  local msg_json err_json step_json
  step_json="$(printf '%s' "${step}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  msg_json="$(printf '%s' "${msg}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  err_json="null"
  if [ "${err}" != "null" ]; then
    err_json="$(printf '%s' "${err}" | python3 -c 'import json,sys; print(json.dumps(sys.stdin.read()))')"
  fi
  cat >"${STATUS_FILE}.tmp" <<EOF
{
  "state": "${state}",
  "step": ${step_json},
  "progress_pct": ${pct},
  "message": ${msg_json},
  "error": ${err_json},
  "updated_at": "${now}"
}
EOF
  mv "${STATUS_FILE}.tmp" "${STATUS_FILE}"
}

on_error() {
  local rc=$?
  local line="${1:-unknown}"
  write_setup_status "failed" "error" 0 "Setup failed at line ${line} (exit ${rc})" "See /data/setup.log for details"
  exit "${rc}"
}
trap 'on_error $LINENO' ERR

write_setup_status "running" "1/6 dirs" 8 "Preparing persistent directories under /data"
echo "==> [1/6] Preparing persistent directories under /data"

write_setup_status "running" "2/6 ffmpeg" 20 "Checking and installing FFmpeg + utilities"
echo "==> [2/6] Installing FFmpeg & build essentials (if missing)"
if ! command -v ffmpeg >/dev/null 2>&1 || ! command -v jq >/dev/null 2>&1 || ! command -v git >/dev/null 2>&1; then
  sudo apt-get update -qq
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq ffmpeg curl git ca-certificates jq python3
else
  echo "    ffmpeg already installed: $(ffmpeg -version | head -n 1)"
fi

write_setup_status "running" "3/6 repo" 36 "Syncing repository (${REPO_BRANCH})"
echo "==> [3/6] Cloning / updating repository (${REPO_BRANCH})"
if [ -d "${WORK_DIR}/.git" ]; then
  git -C "${WORK_DIR}" fetch origin "${REPO_BRANCH}"
  git -C "${WORK_DIR}" checkout "${REPO_BRANCH}"
  git -C "${WORK_DIR}" pull --ff-only origin "${REPO_BRANCH}" || true
else
  git clone --branch "${REPO_BRANCH}" --depth 1 "${REPO_URL}" "${WORK_DIR}"
fi

write_setup_status "running" "4/6 rust" 55 "Building Rust video engine & MCP server (first run takes a few minutes)"
echo "==> [4/6] Building Rust video engine & MCP server"
if ! command -v cargo >/dev/null 2>&1; then
  echo "    Installing Rust toolchain via rustup..."
  curl --proto '=https' --tlsv1.2 -sSf https://sh.rustup.rs | sh -s -- -y --profile minimal
  # shellcheck disable=SC1091
  source "${HOME}/.cargo/env"
fi

cargo build --release --manifest-path "${WORK_DIR}/Cargo.toml"
sudo cp "${WORK_DIR}/target/release/video-editor-mcp" /usr/local/bin/video-editor-mcp
sudo cp "${WORK_DIR}/target/release/video-editor" /usr/local/bin/video-editor
sudo chmod +x /usr/local/bin/video-editor-mcp /usr/local/bin/video-editor

write_setup_status "running" "5/6 antigravity" 82 "Installing Antigravity CLI (agy) & linking shared skills + MCP"
echo "==> [5/6] Installing Antigravity CLI (agy) & linking shared skills + MCP config"
if ! command -v agy >/dev/null 2>&1; then
  curl -fsSL https://antigravity.google/cli/install.sh | bash || echo "WARN: agy install failed; retry manually or inspect /data/setup.log."
  export PATH="${HOME}/.local/bin:${PATH}"
fi

cp "${WORK_DIR}/.agents/mcp_config.json" "${HOME}/.gemini/config/mcp_config.json"
mkdir -p "${HOME}/.agents"
ln -sfn "${WORK_DIR}/.agents/skills" "${HOME}/.agents/skills"

SETTINGS_FILE="${HOME}/.gemini/antigravity-cli/settings.json"
if [ ! -f "${SETTINGS_FILE}" ]; then
  cp "${WORK_DIR}/.agents/settings.example.json" "${SETTINGS_FILE}"
fi

write_setup_status "running" "6/6 verify" 94 "Verifying tools and HyperFrames environment"
echo "==> [6/6] Checking optional HyperFrames CLI"
if command -v node >/dev/null 2>&1; then
  echo "    Node.js detected: $(node --version) (HyperFrames CLI available via npx hyperframes)"
else
  echo "    Node.js not found — FFmpeg renderer fallback will be used."
fi

chmod +x "${WORK_DIR}/infra/instabox/"*.sh "${WORK_DIR}/infra/instabox/run-job-sdk.py" "${WORK_DIR}/infra/instabox/gemini-director.py" "${WORK_DIR}/infra/instabox/render-scene.mjs" || true

if command -v chromium >/dev/null 2>&1 || command -v google-chrome >/dev/null 2>&1; then
  echo "    Chromium detected — real HyperFrames HTML/CSS/JS rendering enabled!"
else
  echo "    INFO: Chromium not found on PATH; attempting install for HyperFrames rendering..."
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq chromium || true
fi

write_setup_status "completed" "done" 100 "Cloud box is ready to edit & render!"
echo ""
echo "✅ InstaBox setup complete!"
echo "   - Binaries: /usr/local/bin/video-editor, /usr/local/bin/video-editor-mcp"
echo "   - Skills:   ${HOME}/.agents/skills -> ${WORK_DIR}/.agents/skills"
echo "   - MCP:      ${HOME}/.gemini/config/mcp_config.json"
echo "   - Jobs dir: ${JOBS_DIR}"
