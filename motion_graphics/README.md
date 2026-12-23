# Motion Graphics — Kurzgesagt-style demo

A small, **code-only** vector/motion-graphics animation rendered entirely with
Python (PIL + NumPy + imageio/ffmpeg). No video clips or image assets are used;
every shape, the camera move, the easing, and the typography are generated
programmatically and exported to an MP4.

## Output
- `output/kurzgesagt_demo.mp4` — 1920×1080, 25 fps, ~23 s, H.264 / yuv420p.

## Structure (built to scale into a "pro" editor)
```
motion_graphics/
├── src/
│   └── render.py        # all scene/shapes/camera/typography + render loop
├── assets/              # drop fonts / placeholders here (extend later)
└── output/
    └── kurzgesagt_demo.mp4
```

## Run it
```bash
pip install numpy Pillow imageio imageio-ffmpeg   # deps
python3 src/render.py                             # -> output/kurzgesagt_demo.mp4
```

## How it works (timeline of the demo)
1. Deep-space background + parallax starfield; a blue "world" eases in and zooms to normal.
2. A coral ring + orbiting moons form; title line fades in.
3. Camera flies **into** the planet, which dissolves into a swirling cluster of tiny colored circles (matter/atoms).
4. Pull back; the cluster connects with lines (a network) and keeps gently rotating.
5. Pull all the way out: the planet reappears with the big title **CURIOSITY** + subtitle.
6. Fade to black with a "made with code" end card.

## Extending to a full editor
The code is intentionally modular so you can grow it:
- **`src/scenes/`** — one module per scene (intro, explainer, outro); each exposes `draw(layer, cam, t, alpha)`.
- **`src/timeline.py`** — declare scenes + text on a timeline (start/end/transitions).
- **`src/camera.py`** — richer camera (multi-keyframe dolly/pan/rotate paths).
- **`src/audio.py`** — add a synthesized or imported narration track and drive
  cuts/zooms from the audio (beat detection or a subtitle/word timestamps file).
- Swap the bundled DejaVu font for a licensed geometric sans (e.g. Montserrat/Poppins)
  by dropping the `.ttf` into `assets/` and pointing `FONT_PATH` at it.

Tunable constants live at the top of `render.py`: `W, H, FPS, SS` (supersample /
anti-alias factor) and the `BG / CORAL / TEAL / …` palette.
