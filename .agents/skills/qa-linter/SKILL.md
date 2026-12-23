---
name: qa-linter
description: Run automated quality checks across timeline, pacing, captions, HyperFrames determinism, safe margins, missing media, and audio levels before rendering.
---

# QA Linter Skill

**Never trigger a final render before passing `lint_project`.**

## Checks to Verify & Fix
1. **Errors (must be 0):**
   - Overlapping video clips on the same track.
   - Overlapping caption cues.
   - Zero or negative clip durations (`end_sec <= start_sec`).
   - Missing local media files referenced by clips or audio tracks.
   - Invalid scene HTML missing `window.__hf.seek` or containing banned wall-clock calls (`setTimeout`/`setInterval`).
2. **Warnings (fix whenever practical):**
   - Static visual holds exceeding `12.0s` without a cut or motion graphic.
   - Caption reading speed above `22 chars/sec` or length > `84 chars`.
   - Timeline gaps with black screen between consecutive video clips.
   - Audio track loudness/gain outside safe bounds (risk of clipping or inaudibility).
   - Missing hook clip in the first `10s` or missing chapter structure for videos > `3 min`.

## Fix Loop
Call `lint_project` → patch flagged clips/captions/scenes → call `lint_project` again until `error_count == 0`.
