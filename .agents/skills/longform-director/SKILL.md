---
name: longform-director
description: Plan professional long-form video edits (5–60+ minutes) from raw scripts — hook engineering, chapter arcs, visual pacing cadence, pattern interrupts, B-roll cues, and retention optimization.
---

# Long-Form Director Skill

Use this skill first whenever the user supplies a script for editing.

## 1. Narrative Structure
- **Hook (0:00 – 0:12):** Open immediately with the highest-tension question, surprising statistic, or visual payoff. Never start with "Hey guys, welcome back."
- **Promise & Roadmap (0:12 – 0:30):** Show what the viewer will learn/experience with a crisp animated title card or chapter preview strip.
- **Chapters (every 2–6 minutes):** Every chapter needs:
  - A clear animated chapter title card (2.5–4.0s)
  - A micro-hook summarizing why this chapter matters
  - Alternating visual beats (B-roll, kinetic quote, data chart, screen/diagram, lower-third)
  - A quick transition bridge into the next chapter
- **Payoff & Outro (final 20–30s):** Summarize the 3 biggest takeaways and end with a clean end-card leaving safe space.

## 2. Visual Pacing Cadence
- **Hook section:** Visual change every **2.5 – 4.0 seconds**.
- **Main body:** Visual change every **5.0 – 8.0 seconds** (hard cut, B-roll swap, zoom punch, lower-third, stat pop, or kinetic phrase).
- **Avoid static holds > 10 seconds** unless intentionally pausing for dramatic emphasis.

## 3. Tool Sequence
1. `parse_script` → inspect sections, word counts, and estimated seconds (assume ~150 words/min narration).
2. `create_project` → set resolution, fps (30fps default, 60fps for fast motion graphics), aspect ratio (`16:9` or `9:16`).
3. `add_chapter` → create explicit chapters aligned to script headings.
4. `add_clip` → populate primary video/graphic track with varied scene types (never repeat the same layout 3 times in a row).
5. `add_caption` → attach sentence/phrase captions synced to narration timing.
6. Hand off to `hyperframes-scenes`, `audio-mix-and-pacing`, `color-and-motion`, and `qa-linter`.
