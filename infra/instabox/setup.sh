#!/usr/bin/env bash
set -euo pipefail

# One-shot bootstrap for an InstaBox Debian 13 (agent-browser) machine.
# Run once (or triggered automatically from the Android app's "Setup Cloud Box" button),
# then take a snapshot in InstaBox for instant cold starts.

REPO_URL="${REPO_URL:-https://github.com/mrmusic7654-wq/Video-editor.git}"
REPO_BRANCH="${REPO_BRANCH:-arena/9eb5e323-video-editor}"
WORK_DIR="${WORK_DIR:-/data/video-editor}"
JOBS_DIR="${JOBS_DIR:-/data/jobs}"

echo "==> [1/6] Preparing persistent directories under /data"
mkdir -p "${WORK_DIR}" "${JOBS_DIR}" "${HOME}/.gemini/config" "${HOME}/.gemini/antigravity-cli"

echo "==> [2/6] Installing FFmpeg & build essentials (if missing)"
if ! command -v ffmpeg >/dev/null 2>&1; then
  sudo apt-get update -qq
  sudo DEBIAN_FRONTEND=noninteractive apt-get install -y -qq ffmpeg curl git ca-certificates jq
else
  echo "    ffmpeg already installed: $(ffmpeg -version | head -n 1)"
fi

echo "==> [3/6] Cloning / updating repository (${REPO_BRANCH})"
if [ -d "${WORK_DIR}/.git" ]; then
  git -C "${WORK_DIR}" fetch origin "${REPO_BRANCH}"
  git -C "${WORK_DIR}" checkout "${REPO_BRANCH}"
  git -C "${WORK_DIR}" pull --ff-only origin "${REPO_BRANCH}" || true
else
  git clone --branch "${REPO_BRANCH}" --depth 1 "${REPO_URL}" "${WORK_DIR}"
fi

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

echo "==> [5/6] Installing Antigravity CLI (agy) & linking shared skills + MCP config"
if ! command -v agy >/dev/null 2>&1; then
  curl -fsSL https://antigravity.google/cli/install.sh | bash || echo "WARN: agy install failed; retry manually or set GEMINI_API_KEY."
  export PATH="${HOME}/.local/bin:${PATH}"
fi

cp "${WORK_DIR}/.agents/mcp_config.json" "${HOME}/.gemini/config/mcp_config.json"
mkdir -p "${HOME}/.agents"
ln -sfn "${WORK_DIR}/.agents/skills" "${HOME}/.agents/skills"

# Configure headless Gemini provider settings without overwriting existing custom keys
SETTINGS_FILE="${HOME}/.gemini/antigravity-cli/settings.json"
if [ ! -f "${SETTINGS_FILE}" ]; then
  cp "${WORK_DIR}/.agents/settings.example.json" "${SETTINGS_FILE}"
fi

echo "==> [6/6] Checking optional HyperFrames CLI"
if command -v node >/dev/null 2>&1; then
  echo "    Node.js detected: $(node --version) (HyperFrames CLI available via npx hyperframes)"
else
  echo "    Node.js not found — FFmpeg renderer fallback will be used."
fi

echo ""
echo "✅ InstaBox setup complete!"
echo "   - Binaries: /usr/local/bin/video-editor, /usr/local/bin/video-editor-mcp"
echo "   - Skills:   ${HOME}/.agents/skills -> ${WORK_DIR}/.agents/skills"
echo "   - MCP:      ${HOME}/.gemini/config/mcp_config.json"
echo "   - Jobs dir: ${JOBS_DIR}"
echo "   TIP: Save an InstaBox snapshot now so future boxes boot ready-to-render."
