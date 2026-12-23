---
name: hyperframes-scenes
description: Author deterministic, frame-accurate HTML/CSS/JS video scenes compatible with HyperFrames and the window.__hf seek clock protocol.
---

# HyperFrames Scene Authoring Skill

Every visual scene is a self-contained HTML file rendered frame-by-frame by headless Chromium + FFmpeg.

## Mandatory Deterministic Clock Contract (`window.__hf`)
A scene MUST include `runtime.js` (or expose the exact `window.__hf` API):
- `window.__hf.duration` — scene duration in seconds (float).
- `window.__hf.fps` — target frames per second.
- `window.__hf.seek(timeSeconds)` — synchronously updates all DOM styles, CSS transforms, SVG offsets, and captions for the exact frame at `timeSeconds` (`0 <= timeSeconds <= duration`).
- `window.__hf.ready` — Promise resolving once fonts, images, and layout are loaded.

## Strict Rules
- **NEVER** rely on wall-clock timers: no `setTimeout`, `setInterval`, `Date.now()`, or uncontrolled `requestAnimationFrame` loops for animation state.
- Use CSS custom properties or inline transform/opacity calculated strictly as a pure function of `t = timeSeconds`.
- Drive easing with the helpers from `runtime.js`: `clamp`, `progress(t, start, end)`, `easeOutCubic`, `easeInOutQuart`, `springOut`.
- Match exact canvas dimensions (`1920x1080` for `16:9`, `1080x1920` for `9:16`) with `overflow: hidden`.
- Embed safe typography fallbacks (`Inter`, `system-ui`, `sans-serif`) so offline/headless Chromium never fails font loading.
- Prefer GPU-friendly properties (`transform`, `opacity`, `clip-path`) over layout-thrashing properties (`top`, `left`, `width` animations).

## Available Templates
Use `generate_scene` with one of these built-in templates:
- `title-card` — Chapter openers and main hooks with animated eyebrow, headline, accent bar, and subtle grain/glow background.
- `kinetic-quote` — Word-by-word emphasis reveal synced across the clip duration.
- `lower-third` — Speaker name, role, or factoid callout sliding in/out smoothly.
- `data-chart` — Animated horizontal/vertical bar comparison with numeric count-up.
- `broll-kenburns` — Media/still image backdrop with smooth scale+pan Ken Burns motion and optional bottom captions.
