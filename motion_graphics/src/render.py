#!/usr/bin/env python3
"""
Kurzgesagt-style motion-graphics demo  (code-only -> MP4)

Everything here is generated programmatically: flat vector shapes, a smooth
"powers-of-ten" camera, eased transitions, and on-screen type. No external
video assets are used.

Pipeline per frame:
  1. Paint a deep-space background + parallax starfield.
  2. Draw vector shapes onto an RGBA layer in WORLD space, using a camera
     transform (zoom / pan) so we can fly in and pull back.
  3. Composite the shape layer over the background, downscale (supersampled
     for clean anti-aliased edges).
  4. Overlay screen-space typography with per-line fade envelopes.
  5. Apply a soft vignette.

Extending this into a "full pro" editor is just adding more scene modules
under src/ and composing them on a timeline (see README.md).
"""

import os
import math
import random
from PIL import Image, ImageDraw, ImageFont
import numpy as np
import imageio

# ----------------------------------------------------------------------------
# CONFIG
# ----------------------------------------------------------------------------
W, H = 1920, 1080          # output resolution
FPS = 25
SS = 2                     # supersample factor (anti-aliasing)
DURATION = 23.0            # seconds
OUT = os.path.join(os.path.dirname(__file__), "..", "output", "kurzgesagt_demo.mp4")
FONT_PATH = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

# Kurzgesagt-ish flat palette
BG      = (10, 15, 26)     # deep space navy
CREAM   = (243, 235, 222)
CORAL   = (235, 90, 70)
TEAL    = (45, 156, 169)
YELLOW  = (242, 201, 76)
BLUE    = (70, 130, 200)
SOFTRED = (200, 70, 75)
GREEN   = (120, 180, 90)
WHITE   = (245, 245, 248)
INK     = (150, 160, 175)

# ----------------------------------------------------------------------------
# MATH HELPERS
# ----------------------------------------------------------------------------
def clamp(x, a, b):
    return max(a, min(b, x))

def lerp(a, b, t):
    return a + (b - a) * t

def smoothstep(a, b, x):
    if b <= a:
        return 1.0 if x >= a else 0.0
    t = clamp((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)

def ease_io(t):   # ease in-out
    return smoothstep(0, 1, t)

def ease_out(t):
    t = clamp(t, 0, 1)
    return 1 - (1 - t) ** 2

# ----------------------------------------------------------------------------
# CAMERA  (world coordinates -> render pixels)
# ----------------------------------------------------------------------------
class Camera:
    def __init__(self, Wr, Hr):
        self.Wr, self.Hr = Wr, Hr
        self.zoom = 1.0
        self.cx = 0.0
        self.cy = 0.0

    def set(self, zoom, cx, cy):
        self.zoom, self.cx, self.cy = zoom, cx, cy

    def pt(self, wx, wy):
        x = (wx - self.cx) * self.zoom + self.Wr / 2
        y = (wy - self.cy) * self.zoom + self.Hr / 2
        return x, y

    def r(self, wr):
        return wr * self.zoom

# ----------------------------------------------------------------------------
# VECTOR DRAW HELPERS  (world space; color may include alpha for RGBA layers)
# ----------------------------------------------------------------------------
def fill_circle(d, cam, cx, cy, r, color):
    x, y = cam.pt(cx, cy)
    rr = max(0.5, cam.r(r))
    d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=color)

def ring(d, cam, cx, cy, r, width, color):
    x, y = cam.pt(cx, cy)
    rr = max(0.5, cam.r(r))
    w = max(1, int(round(width * cam.zoom)))
    d.ellipse([x - rr, y - rr, x + rr, y + rr], outline=color, width=w)

def line(d, cam, p0, p1, width, color):
    a = cam.pt(*p0)
    b = cam.pt(*p1)
    w = max(1, int(round(width * cam.zoom)))
    d.line([a, b], fill=color, width=w)

# ----------------------------------------------------------------------------
# SCENE CONTENT
# ----------------------------------------------------------------------------
random.seed(7)
STARS = [(random.uniform(-2200, 2200), random.uniform(-1500, 1500),
         random.uniform(0.7, 2.4), random.uniform(0, 6.28)) for _ in range(280)]

random.seed(11)
ATOM_PALETTE = [CORAL, TEAL, YELLOW, BLUE, GREEN, CREAM, SOFTRED]
ATOMS = [(random.uniform(0, 6.28), random.uniform(8, 78),
          random.choice(ATOM_PALETTE), random.uniform(9, 18)) for _ in range(16)]

MOONS = [
    (0.3, 230, 16, YELLOW),
    (2.1, 262, 12, TEAL),
    (4.0, 208, 10, CREAM),
]

# ---- camera + element alpha envelopes over the timeline ---------------------
def camera_zoom(t):
    if t < 4:   return lerp(0.5, 1.0, ease_io(t / 4))
    if t < 9:   return 1.0
    if t < 13:  return lerp(1.0, 2.6, ease_io((t - 9) / 4))
    if t < 18:  return lerp(2.6, 1.1, ease_io((t - 13) / 5))
    if t < 22:  return lerp(1.1, 0.7, ease_io((t - 18) / 4))
    return 0.7

def planet_alpha(t):
    a = smoothstep(0, 2, t) * (1 - smoothstep(9, 10.5, t))
    a = max(a, smoothstep(18, 19.5, t) * (1 - smoothstep(22.5, 23, t)))
    return clamp(a, 0, 1)

def ring_alpha(t):
    a = smoothstep(4, 6, t) * (1 - smoothstep(9, 10.5, t))
    a = max(a, smoothstep(18, 19.5, t) * (1 - smoothstep(22.5, 23, t)))
    return clamp(a, 0, 1)

def moons_alpha(t):
    a = smoothstep(4.5, 6.5, t) * (1 - smoothstep(9, 10.5, t))
    a = max(a, smoothstep(18, 20, t) * (1 - smoothstep(22.5, 23, t)))
    return clamp(a, 0, 1)

def atoms_alpha(t):
    return clamp(smoothstep(11, 13, t) * (1 - smoothstep(18, 19.5, t)), 0, 1)

def net_alpha(t):
    return clamp(atoms_alpha(t) * smoothstep(13, 15.5, t), 0, 1)

def ring_radius(t):
    if t < 4:
        return 120
    return lerp(120, 200, ease_out((t - 4) / 5))

# ---- drawing each element --------------------------------------------------
def draw_stars(bg, cam, t, Wr, Hr):
    d = ImageDraw.Draw(bg)
    dim = smoothstep(9, 11, t) * (1 - smoothstep(17.5, 18.5, t))
    star_a = lerp(1.0, 0.3, dim)
    for (wx, wy, r, ph) in STARS:
        x, y = cam.pt(wx, wy)
        if x < -20 or x > Wr + 20 or y < -20 or y > Hr + 20:
            continue
        tw = 0.55 + 0.45 * math.sin(t * 2.0 + ph)
        a = clamp(tw * star_a, 0, 1)
        col = tuple(int(lerp(BG[c], 225, a)) for c in range(3))
        rr = max(0.6, r)
        d.ellipse([x - rr, y - rr, x + rr, y + rr], fill=col)

def draw_planet(d, cam, t, a):
    fill_circle(d, cam, 0, 0, 158, CORAL + (int(38 * a),))
    fill_circle(d, cam, 0, 0, 140, BLUE + (int(40 * a),))
    fill_circle(d, cam, 0, 0, 120, BLUE + (int(255 * a),))
    # sphere highlight
    fill_circle(d, cam, -28, -30, 62, (120, 170, 232) + (int(170 * a),))

def draw_ring(d, cam, t, a, r):
    ring(d, cam, 0, 0, r, 16, CORAL + (int(255 * a),))
    ring(d, cam, 0, 0, r + 12, 6, YELLOW + (int(210 * a),))

def draw_moons(d, cam, t, a):
    for i, (ang0, rm, rad, col) in enumerate(MOONS):
        ang = ang0 + t * 0.5 * (1 if i % 2 == 0 else -1)
        mx, my = math.cos(ang) * rm, math.sin(ang) * rm
        fill_circle(d, cam, mx, my, rad, col + (int(255 * a),))

def atom_positions(t):
    s = 1 + 0.06 * math.sin(t * 1.8)
    rot = t * 0.35
    pts = []
    for (ang, dist, col, rad) in ATOMS:
        wa = ang + rot
        pts.append((math.cos(wa) * dist * s, math.sin(wa) * dist * s))
    return pts

def draw_atoms(d, cam, t, a):
    for (x, y), (ang, dist, col, rad) in zip(atom_positions(t), ATOMS):
        fill_circle(d, cam, x, y, rad, col + (int(255 * a),))

def draw_network(d, cam, t, a):
    pts = atom_positions(t)
    for i in range(len(pts)):
        for j in range(i + 1, len(pts)):
            dx, dy = pts[i][0] - pts[j][0], pts[i][1] - pts[j][1]
            if dx * dx + dy * dy < 95 * 95:
                line(d, cam, pts[i], pts[j], 3, (180, 200, 220) + (int(120 * a),))

# ----------------------------------------------------------------------------
# TYPOGRAPHY  (screen space, per-line fade envelopes)
# ----------------------------------------------------------------------------
def font(size):
    return ImageFont.truetype(FONT_PATH, size)

TEXTS = [
    # (text, size, y_frac, color, fade_in_a, fade_in_b, fade_out_a, fade_out_b)
    ("EVERYTHING AROUND YOU",        70, 0.74, CREAM, 5.0, 7.0, 8.5, 9.5),
    ("IS MADE OF TINY PIECES",       64, 0.74, CREAM, 11.0, 13.0, 17.0, 18.0),
    ("CONNECTED IN STRANGE WAYS",    60, 0.74, CREAM, 14.0, 16.0, 17.5, 18.5),
    ("CURIOSITY",                   150, 0.40, WHITE, 19.0, 21.0, 22.5, 23.0),
    ("a tiny demo  -  inspired by kurzgesagt", 32, 0.585, CREAM, 20.0, 22.0, 22.6, 23.0),
    ("made with code  -  python",     28, 0.50, INK,   22.2, 23.0, 23.0, 23.0),
]

def text_alpha(t, spec):
    a = smoothstep(spec[4], spec[5], t)
    a *= (1 - smoothstep(spec[6], spec[7], t))
    return clamp(a, 0, 1)

def add_texts(frame, t):
    img = frame.convert("RGBA")
    d = ImageDraw.Draw(img)
    for spec in TEXTS:
        a = text_alpha(t, spec)
        if a <= 0.001:
            continue
        text, size, yf, color, *_ = spec
        fnt = font(size)
        bbox = d.textbbox((0, 0), text, font=fnt)
        tw, th = bbox[2] - bbox[0], bbox[3] - bbox[1]
        x = (W - tw) / 2 - bbox[0]
        y = H * yf - th / 2 - bbox[1]
        col = color + (int(255 * a),)
        d.text((x, y), text, font=fnt, fill=col)
        # accent underline under the big title
        if text == "CURIOSITY":
            uw = tw * 0.5
            d.line([(W / 2 - uw / 2, y + th + 18), (W / 2 + uw / 2, y + th + 18)],
                   fill=CORAL + (int(255 * a),), width=8)
    return img.convert("RGB")

# ----------------------------------------------------------------------------
# VIGNETTE
# ----------------------------------------------------------------------------
def make_vignette():
    yg = np.linspace(0, H, H)
    xg = np.linspace(0, W, W)
    X, Y = np.meshgrid(xg, yg)
    cx, cy = W / 2, H / 2
    dist = np.sqrt((X - cx) ** 2 + (Y - cy) ** 2) / math.hypot(cx, cy)
    v = np.clip((dist - 0.62) / 0.38, 0, 1) ** 1.4
    alpha = (v * 120).astype(np.uint8)
    vig = np.zeros((H, W, 4), dtype=np.uint8)
    vig[..., 3] = alpha
    return Image.fromarray(vig, "RGBA")

VIGNETTE = make_vignette()

# ----------------------------------------------------------------------------
# FRAME BUILDER
# ----------------------------------------------------------------------------
def build_frame(t):
    Wr, Hr = W * SS, H * SS
    bg = Image.new("RGB", (Wr, Hr), BG)
    cam = Camera(Wr, Hr)
    cam.set(camera_zoom(t), 0, 0)
    draw_stars(bg, cam, t, Wr, Hr)

    layer = Image.new("RGBA", (Wr, Hr), (0, 0, 0, 0))
    d = ImageDraw.Draw(layer)

    a_p, a_r, a_m = planet_alpha(t), ring_alpha(t), moons_alpha(t)
    if a_p > 0: draw_planet(d, cam, t, a_p)
    if a_r > 0: draw_ring(d, cam, t, a_r, ring_radius(t))
    if a_m > 0: draw_moons(d, cam, t, a_m)

    a_net, a_at = net_alpha(t), atoms_alpha(t)
    if a_net > 0: draw_network(d, cam, t, a_net)
    if a_at > 0: draw_atoms(d, cam, t, a_at)

    frame = Image.alpha_composite(bg.convert("RGBA"), layer).convert("RGB")
    frame = frame.resize((W, H), Image.LANCZOS)
    frame = add_texts(frame, t)
    frame = Image.alpha_composite(frame.convert("RGBA"), VIGNETTE).convert("RGB")
    return frame

# ----------------------------------------------------------------------------
# RENDER
# ----------------------------------------------------------------------------
def render():
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    n = int(round(DURATION * FPS))
    writer = imageio.get_writer(
        OUT, fps=FPS, codec="libx264", pixelformat="yuv420p",
        macro_block_size=1,
        output_params=["-crf", "18", "-preset", "medium"],
    )
    for i in range(n):
        t = i / FPS
        writer.append_data(np.array(build_frame(t)))
        if i % 50 == 0 or i == n - 1:
            print(f"  frame {i+1}/{n}  t={t:.1f}s")
    writer.close()
    print("WROTE", os.path.abspath(OUT))

if __name__ == "__main__":
    render()
