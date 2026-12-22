#!/usr/bin/env python3
"""Gemini-assisted, constrained FFmpeg editing pipeline."""
import argparse
import json
import os
import subprocess
import sys
import urllib.error
import urllib.parse
import urllib.request

DEFAULT = {"start_seconds": 0, "end_seconds": None, "width": 1920,
           "brightness": 0.0, "contrast": 1.0, "saturation": 1.0, "volume": 1.0}


def get_duration(path):
    raw = subprocess.check_output([
        "ffprobe", "-v", "error", "-show_entries", "format=duration",
        "-of", "default=noprint_wrappers=1:nokey=1", path
    ], text=True).strip()
    duration = float(raw)
    if duration <= 0: raise ValueError("Could not determine a positive video duration")
    return duration


def clean_plan(obj, duration):
    if not isinstance(obj, dict): raise ValueError("Plan must be a JSON object")
    p = dict(DEFAULT)
    for key in p:
        if key in obj: p[key] = obj[key]
    p["start_seconds"] = max(0.0, min(float(p["start_seconds"]), duration - 0.1))
    p["end_seconds"] = duration if p["end_seconds"] is None else max(p["start_seconds"] + 0.1, min(float(p["end_seconds"]), duration))
    p["width"] = max(320, min(3840, int(p["width"])))
    p["width"] -= p["width"] % 2
    for k, lo, hi in [("brightness", -0.3, 0.3), ("contrast", 0.5, 1.8), ("saturation", 0.0, 2.0), ("volume", 0.0, 2.0)]:
        p[k] = max(lo, min(float(p[k]), hi))
    return p


def make_plan(input_path, output_path):
    duration = get_duration(input_path)
    plan = dict(DEFAULT)
    key = os.environ.get("GEMINI_API")
    brief = os.environ.get("EDIT_BRIEF", "").strip()
    if key and brief:
        model = os.environ.get("GEMINI_MODEL", "gemini-2.5-flash")
        url = "https://generativelanguage.googleapis.com/v1beta/models/" + urllib.parse.quote(model, safe="") + ":generateContent?key=" + urllib.parse.quote(key, safe="")
        prompt = ("You are a video editing assistant. Return ONLY a JSON object with keys start_seconds, end_seconds, width, brightness, contrast, saturation, volume. "
                  "Numeric limits: start/end in seconds within the duration; width 320..3840; brightness -0.3..0.3; contrast 0.5..1.8; saturation 0..2; volume 0..2. "
                  f"Duration={duration:.3f} seconds. Request: {brief}")
        data = json.dumps({"contents": [{"parts": [{"text": prompt}]}], "generationConfig": {"responseMimeType": "application/json"}}).encode()
        req = urllib.request.Request(url, data=data, headers={"Content-Type": "application/json"}, method="POST")
        try:
            with urllib.request.urlopen(req, timeout=60) as response: result = json.load(response)
            text = result["candidates"][0]["content"]["parts"][0]["text"]
            plan.update(json.loads(text))
        except (urllib.error.URLError, KeyError, IndexError, ValueError, json.JSONDecodeError) as exc:
            print(f"Gemini plan unavailable; using neutral transcode ({type(exc).__name__})", file=sys.stderr)
    elif brief:
        print("GEMINI_API is not configured; using neutral transcode", file=sys.stderr)
    with open(output_path, "w") as f: json.dump(clean_plan(plan, duration), f)


def render(input_path, plan_path, output_path):
    with open(plan_path) as f: p = clean_plan(json.load(f), get_duration(input_path))
    duration = p["end_seconds"] - p["start_seconds"]
    vf = f"scale='min({p['width']},iw)':-2,eq=brightness={p['brightness']}:contrast={p['contrast']}:saturation={p['saturation']}"
    cmd = ["ffmpeg", "-hide_banner", "-y", "-ss", str(p["start_seconds"]), "-i", input_path,
           "-t", str(duration), "-vf", vf, "-af", f"volume={p['volume']}",
           "-c:v", "libx264", "-preset", "medium", "-crf", "20", "-c:a", "aac", "-b:a", "192k", "-movflags", "+faststart", output_path]
    subprocess.run(cmd, check=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["plan", "render"])
    parser.add_argument("--input", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--plan")
    a = parser.parse_args()
    if a.mode == "plan": make_plan(a.input, a.output)
    elif not a.plan: parser.error("render requires --plan")
    else: render(a.input, a.plan, a.output)
