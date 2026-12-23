---
name: audio-mix-and-pacing
description: Configure narration loudness, background music ducking, silence trimming, jump-cuts, and clean audio fades for professional broadcast-ready sound.
---

# Audio Mix & Pacing Skill

## Target Loudness Standards
- **YouTube / Web Long-Form:** `-14 LUFS` integrated, `-1.0 dBTP` true peak.
- **Narration voice:** `-16` to `-14 LUFS`, clear presence without clipping.
- **Background music under speech:** Duck down to `-24` to `-28 dB` relative to voice during narration, smoothly lifting back up by `+6` to `+10 dB` during chapter bumpers or silent B-roll.
- **SFX (whoosh, pop, riser):** `-18` to `-12 dB`, brief (< 0.8s), aligned precisely to visual transition frames.

## Silence & Filler Trimming
- Detect dead air longer than **0.55s** below `-38 dB` (configure via `trim_silences`).
- Keep **0.08–0.12s** of natural breathing room around cuts so speech never sounds robotic.
- Always apply tiny **10–25ms audio crossfades** at edit points to prevent clicks/pops.

## Tool Usage
- `add_audio_track` — register voiceover, music bed, or SFX with gain, fade-in/out, and ducking flag.
- `trim_silences` — record silence-removal cut rules in the project timeline for FFmpeg processing.
