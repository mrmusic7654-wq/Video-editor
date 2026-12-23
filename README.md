# AI Video Editor (Android + Rust + HyperFrames + Antigravity + InstaBox)

An end-to-end **phone-only** automated long-form video editor. Paste a script on Android, and **Google Antigravity** (CLI `agy` or Python SDK) edits it using **shared skills**, **real Rust MCP tools**, and **deterministic HyperFrames HTML/CSS/JS scenes** rendered in resumable chunks on an **InstaBox** cloud Linux VM.

---

## Architecture

See [`ARCHITECTURE.md`](ARCHITECTURE.md) for the full end-to-end architecture diagram, InstaBox lifecycle state machine, detached setup/render model, error-handling matrix, and security roadmap.

```text
Android App (Kotlin + Jetpack Compose)
  ├── EncryptedSharedPreferences (INSTABOX_API_KEY, GEMINI_API_KEY)
  ├── InstaBoxClient (api.instabox.sh: exec, wake, binary file upload/download)
  └── Screens: Create • Jobs • Settings (One-Tap Cloud Box Setup)
           │
           ▼  (HTTPS REST API)
InstaBox Worker (Debian 13 • 4 vCPU • 8 GiB RAM • 20 GiB /data)
  ├── Antigravity CLI (`agy -p --output-format stream-json --mode auto`)
  │     ├── Shared Skills (.agents/skills/) — works in CLI & Antigravity 2.0
  │     └── MCP Config (.agents/mcp_config.json) ───────────┐
  │                                                          ▼
  └── Rust Video Engine (`crates/`) ◄───────────────────────┘
        ├── editor-mcp         (16 JSON-RPC 2.0 stdio MCP tools)
        ├── editor-core        (Timeline, script parser, chunker, QA linter)
        ├── editor-hyperframes (Deterministic window.__hf scenes + FFmpeg backend)
        └── editor-cli         (bootstrap, build-scenes, lint, chunks, render, status)
```

---

## 100% Phone-Only Setup (No Computer Required)

1. **Get your Android APK**
   - Open this repo on GitHub in your phone browser → **Actions** → **Android APK** → download **`ai-video-editor-debug-apk`** → unzip and tap `app-debug.apk` to install.
2. **Create 2 API Keys**
   - **InstaBox API key (`ibk_...`)** from [instabox.sh](https://instabox.sh) dashboard.
   - **Gemini API key** from Google AI Studio.
3. **Configure the App**
   - Open the app → **Settings** tab → paste both keys → tap **Setup Cloud Box (One-Tap)**.
   - This automatically creates/wakes your InstaBox Debian 13 box, installs FFmpeg, builds `video-editor` + `video-editor-mcp`, installs `agy`, and links `.agents/skills/` + `.agents/mcp_config.json`.
   - *(Tip: After setup finishes, save a **Snapshot** in the InstaBox dashboard so future boxes boot ready instantly.)*
4. **Create Your First Edit**
   - Go to **Create**, choose **16:9** or **9:16** and a visual theme, paste your script (use `# Headings` and `[VISUAL CUES]`), and tap **Edit & Render on InstaBox**.
   - Track chunk-by-chunk progress in **Jobs** and tap **Download MP4** when done.

---

## Shared Antigravity Skills (`.agents/skills/`)

Both **Antigravity CLI (`agy`)** and **Antigravity 2.0** (accessible via InstaBox's cloud desktop/VNC) share the exact same skills:

- `longform-director` — Hooks, chapters, retention pacing, B-roll rhythm
- `hyperframes-scenes` — Deterministic `window.__hf` HTML/CSS/JS templates
- `kinetic-captions` — Readability rules, safe margins, emphasis highlights
- `audio-mix-and-pacing` — Silence trimming, `-14 LUFS`, music ducking
- `color-and-motion` — 4 cohesive themes, Ken Burns, transition discipline
- `qa-linter` — Zero-error validation loop before rendering

---

## Real Rust MCP Tools (`video-editor-mcp`)

| Tool | Purpose |
|------|---------|
| `parse_script` | Split script into chapters, word counts, visual cues, and duration |
| `create_project` / `get_project` | Persist and inspect `project.json` |
| `add_chapter` | Add chapter markers |
| `add_clip` / `trim_clip` / `remove_clip` | Edit timeline tracks & transitions |
| `add_caption` | Add timed captions with accent highlight words |
| `add_audio_track` / `trim_silences` | Voiceover, ducked music, SFX, and silence rules |
| `generate_scene` / `write_custom_scene` | Hydrate or author `window.__hf` HyperFrames HTML |
| `lint_project` | Check overlaps, gaps, static holds, missing assets, banned timers |
| `plan_chunks` | Split long-form edits into resumable 90s chunks |
| `render_project` / `get_render_status` | Run resumable chunked render & poll `status.json` |

---

## Local Validation

```bash
node scripts/validate.mjs
bash -n infra/instabox/*.sh
python3 -m py_compile infra/instabox/run-job-sdk.py
cargo test --workspace
```

## Security Notes
- Never commit `GEMINI_API_KEY`, `INSTABOX_API_KEY`, or `.agents/settings.json`.
- If you ever distribute the Android APK publicly to other users, place a thin authenticated proxy server in front of `api.instabox.sh` instead of shipping keys directly on devices.
