---
name: kinetic-captions
description: Design high-readability auto-captions, word-level emphasis highlights, and lower-third callouts for long-form 16:9 and vertical 9:16 videos.
---

# Kinetic Captions Skill

## Readability Rules
- **Max lines:** 2 lines on screen at a time.
- **Line length:** 32–42 characters per line for `16:9`; 18–26 characters per line for `9:16`.
- **Reading speed:** Target **14–18 characters/second** (never exceed 22 cps).
- **Display duration:** Minimum `1.0s`, maximum `6.0s` per caption cue.
- **Contrast:** Always render dark translucent backing pill or crisp text-shadow + stroke so text stays legible over bright footage.

## Highlighting Strategy
- Highlight at most **1–2 key words** per phrase in the project's accent color.
- Emphasize numbers, contrast words (*"but"*, *"never"*, *"first"*), and core nouns — never highlight filler words.
- Keep caption position strictly inside safe margins:
  - `16:9`: bottom inset `8–12%` from bottom edge.
  - `9:16`: bottom inset `18–24%` to avoid platform UI buttons.

## Tool Usage
Use `add_caption` for every spoken segment, ensuring zero timestamp overlap between consecutive captions.
