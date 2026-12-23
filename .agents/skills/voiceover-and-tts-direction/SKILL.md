---
name: voiceover-and-tts-direction
description: Prepare scripts for natural, expressive narration — conversational pacing, breath pauses, emphasis cues, pronunciation clarity, and timing sync.
---

# Voiceover & TTS Direction Skill

## Making Scripts Sound Human
- Break long written sentences (> 22 words) into crisp spoken beats.
- Strip stage directions (`[SHOW: ...]`, `[B-ROLL: ...]`, markdown `#` hashes) before sending text to TTS.
- Spell out awkward symbols/abbreviations when needed (`API` stays `API`, `fps` -> `frames per second` if clearer for general viewers).
- Use punctuation intentionally: periods create firm pauses, em-dashes create short dramatic beats.

## Timing Alignment
- Estimate narration speed at **145–160 words/min** for explainers, **130–145 wpm** for documentaries, **165–185 wpm** for Shorts.
- When an actual `narration.mp3` file is present, fit total clip timeline duration to the measured audio length so video never cuts speech short or trails silently.
