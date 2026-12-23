# End-to-End Architecture — AI Video Editor

This document defines the production end-to-end architecture for running a **100% phone-only**, long-form AI video editor powered by **Android**, **InstaBox (`api.instabox.sh`)**, **Google Antigravity (`agy` / SDK)**, **Rust MCP tools**, and **HyperFrames**.

---

## 1. System Topology

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                       ANDROID APP (Control Client)                      │
│  Kotlin • Jetpack Compose • EncryptedSharedPreferences • OkHttp         │
│                                                                         │
│  • SettingsStore (encrypted keys, machineId, branch, engine)            │
│  • JobStore (persisted job list across app restarts)                    │
│  • InstaBoxClient (typed JSON, lifecycle state machine, retry/backoff)  │
│  • JobController (setup, sync, upload, launch, poll, logs, download)    │
│  • UI: Create • Jobs (live logs + play/share) • Settings (cloud setup)  │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │ HTTPS REST (X-API-Key: ibk_...)
                                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                    INSTABOX API (api.instabox.sh)                       │
│  • GET  /v1/machines                (list, never wakes)                 │
│  • GET  /v1/machines/{id}           (inspect state, autoSuspendedAt)    │
│  • POST /v1/machines                (202 + operation; Idempotency-Key)  │
│  • POST /v1/machines/{id}/wake      (200 + machine; body {})            │
│  • POST /v1/machines/{id}/resume    (202 + operation; Idempotency-Key)  │
│  • POST /v1/machines/{id}/start     (202 + operation; Idempotency-Key)  │
│  • GET  /v1/operations/{id}?wait=20s (long-poll lifecycle completion)   │
│  • PUT  /v1/machines/{id}/files?path=...           (binary upload)      │
│  • GET  /v1/machines/{id}/files/content?path=...   (binary download)    │
│  • POST /v1/machines/{id}/exec      (auto-wakes; max 600s per call)     │
│  • PUT/DELETE /v1/machines/{id}/activity-leases/{taskId} (prevent idle) │
└────────────────────────────────────┬────────────────────────────────────┘
                                     │ Firecracker microVM (Debian 13)
                                     ▼
┌─────────────────────────────────────────────────────────────────────────┐
│                 INSTABOX WORKER (/data Persistent Disk)                 │
│  4 vCPU • 8 GiB RAM • 20 GiB /data • Preinstalled Node/Rust/Chromium    │
│                                                                         │
│  /data/video-editor/                                                    │
│    ├── .agents/skills/        (6 shared skills: CLI + Antigravity 2.0)  │
│    ├── .agents/mcp_config.json                                          │
│    ├── templates/hyperframes/ (runtime.js, base.css, 5 HTML templates)  │
│    └── infra/instabox/        (setup.sh, run-job.sh, status, logs)      │
│                                                                         │
│  /data/setup-status.json & /data/setup.log  (detached setup progress)   │
│                                                                         │
│  /data/jobs/<job_id>/                                                   │
│    ├── script.txt             (uploaded from phone)                     │
│    ├── project.json           (timeline, chapters, clips, captions)     │
│    ├── scenes/*.html          (deterministic window.__hf scenes)        │
│    ├── chunks/chunk_XXXX.mp4  (resumable 90s segments)                  │
│    ├── status.json            (atomic JSON progress snapshot)           │
│    ├── worker.log             (stdout/stderr of detached worker)        │
│    ├── antigravity.ndjson     (stream-json agent trace)                 │
│    └── output.mp4             (final concatenated broadcast MP4)        │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## 2. Machine Lifecycle State Machine (`ensureRunning`)

Every mutating call (`setup`, `upload`, `submitJob`, `poll`, `download`) passes through `InstaBoxClient.ensureRunning(apiKey, machineId)`:

| Observed State | Action | Follow-up |
|---|---|---|
| `running` | Ready immediately | Proceed |
| `paused` / `suspended` with `autoSuspendedAt != null` | `POST /v1/machines/{id}/wake` (`{}`) | Synchronous 200 → re-check |
| `paused` / `suspended` with `autoSuspendedAt == null` | `POST /v1/machines/{id}/resume` (`Idempotency-Key`) | Poll `GET /v1/operations/{opId}?wait=20s` |
| `stopped` | `POST /v1/machines/{id}/start` (`Idempotency-Key`) | Poll `GET /v1/operations/{opId}?wait=20s` |
| `starting` / `resuming` / `pausing` / `stopping` / `creating` | Wait 3s | Re-poll up to timeout |
| HTTP `409` `machine_cooldown` | Wait `retryAfterSeconds` (capped) | Retry safely |
| HTTP `503` `host_unavailable` with `retryable: true` | Exponential backoff | Retry up to 3x |

---

## 3. Detached Execution Model (Beating the 600s `exec` Cap)

InstaBox `POST /v1/machines/{id}/exec` caps at **600 seconds**. Long operations **never** block inside one `exec` call:

1. **One-Tap Cloud Box Setup (`setup.sh`)**
   - Android runs `setup.sh` in the **background** (`nohup ... > /data/setup.log 2>&1 < /dev/null &`).
   - `setup.sh` writes atomic progress to `/data/setup-status.json` across 6 stages (`dirs`, `ffmpeg`, `repo`, `rust`, `antigravity`, `ready`).
   - Android polls `/data/setup-status.json` + tail of `/data/setup.log` every 4s.
   - Zero risk of a 10-minute Rust build timing out mid-way.

2. **Long-Form Video Edit & Render (`run-job.sh`)**
   - Android uploads `script.txt` via binary `PUT /v1/machines/{id}/files`.
   - Android optionally acquires an activity lease (`PUT /v1/machines/{id}/activity-leases/{jobId}`) to guard against idle pauses during long renders.
   - Android triggers detached `run-job.sh` (returns immediately in < 2s with PID).
   - Worker pipeline:
     1. **Antigravity Director** (`agy -p --output-format stream-json --mode auto --print-timeout 600s`) uses shared `.agents/skills/` + `video-editor-mcp` to build `project.json`, generate `window.__hf` HTML scenes, and run `lint_project`.
     2. **Safety Fallback:** If `agy` exits non-zero or leaves no `project.json`, deterministic `video-editor bootstrap` builds a valid starter edit so jobs still complete cleanly.
     3. **Scene Build & QA Lint:** Materializes missing scenes and runs `lint`.
     4. **Resumable Chunk Render:** Splits timeline into 90s chunks (`chunk_0000.mp4`, ...). Skips already-rendered non-empty chunks if resumed after interruption.
     5. **Concat & Loudnorm:** Merges chunks with FFmpeg (`-movflags +faststart`, `-14 LUFS` if narration track present) into `output.mp4`.
   - Android polls `status.json` (and releases the activity lease once `completed` or `failed`).
   - User can inspect **`worker.log`** directly inside the app, **Download MP4**, or **Play / Share** it via `FileProvider`.

---

## 4. Typed JSON & Error Contract

Never assume flat primitive fields in InstaBox responses. `InstaBoxClient` uses safe helpers (`strOrNull()`, `intOrNull()`, `boolOrNull()`, `objOrNull()`, `arrOrNull()`) so nested objects (e.g., `template: { id, name }` or `error: { code, message, retryAfterSeconds }`) never throw `is not a JsonPrimitive`.

Structured error mapping:
- `missing_key` / `malformed_key` / `invalid_key` / `expired_key` / `revoked_key` → Prompt user to check/rotate `INSTABOX_API_KEY`
- `missing_scope` → Tell user which API key scope is missing
- `machine_cooldown` → Show wait countdown and retry automatically
- `machine_not_running` → Trigger `ensureRunning()` automatically
- `no_capacity` / `rate_limited` → Respect `retryAfterSeconds`

---

## 5. Persistence & Recovery (Phone-Only)

- **Android `SettingsStore`:** `EncryptedSharedPreferences` (AES-256-GCM) holds `INSTABOX_API_KEY`, `GEMINI_API_KEY`, `machineId`, `repoBranch`, `engine`.
- **Android `JobStore`:** Persists job summaries locally in `SharedPreferences` so closing the app never loses active jobs.
- **Cloud Sync (`Sync from Cloud`):** Queries `/data/jobs/*/status.json` in one fast `exec` call so even reinstalling the app recovers all previous jobs and MP4 outputs.

---

## 6. Security & Future Multi-User Path

- **Personal build (current):** Keys live exclusively on the user's phone in `EncryptedSharedPreferences`. Never committed to GitHub.
- **Public / multi-user roadmap:** Introduce a thin stateless backend (Cloudflare Worker / VPS / Fly.io) holding `INSTABOX_API_KEY` & billing quotas, issuing per-user JWTs to Android so no platform secret ever ships in an APK.
- **Optional Google Drive archive:** Export finished `output.mp4` + `project.json` off the 20 GiB `/data` persistent disk for long-term storage.
