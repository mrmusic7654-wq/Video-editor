#!/usr/bin/env node
/**
 * Zero-dependency HyperFrames scene renderer using headless Chromium (CDP) + FFmpeg pipe.
 * Requires: Node 22+ (built-in WebSocket + fetch), Chromium/Chrome, and FFmpeg on PATH.
 *
 * Usage:
 *   node render-scene.mjs <scene.html> <output.mp4> [--width 1920] [--height 1080] [--fps 30] [--duration 5.0]
 */

import { spawn, execSync } from "node:child_process";
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { pathToFileURL } from "node:url";

function parseArgs(argv) {
  const pos = [];
  const opts = { width: 1920, height: 1080, fps: 30, duration: null };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === "--width" && i + 1 < argv.length) opts.width = Number(argv[++i]);
    else if (a === "--height" && i + 1 < argv.length) opts.height = Number(argv[++i]);
    else if (a === "--fps" && i + 1 < argv.length) opts.fps = Number(argv[++i]);
    else if (a === "--duration" && i + 1 < argv.length) opts.duration = Number(argv[++i]);
    else pos.push(a);
  }
  return { htmlPath: pos[0], outputMp4: pos[1], ...opts };
}

function findChromium() {
  if (process.env.CHROME_BIN && fs.existsSync(process.env.CHROME_BIN)) {
    return process.env.CHROME_BIN;
  }
  const candidates = [
    "chromium",
    "chromium-browser",
    "google-chrome",
    "google-chrome-stable",
  ];
  for (const name of candidates) {
    try {
      const p = execSync(`which ${name}`, { stdio: ["ignore", "pipe", "ignore"] })
        .toString()
        .trim();
      if (p) return p;
    } catch {
      // continue
    }
  }
  // Check Playwright's cache directory if present on InstaBox
  const pwDir = path.join(os.homedir(), ".cache", "ms-playwright");
  if (fs.existsSync(pwDir)) {
    for (const entry of fs.readdirSync(pwDir)) {
      if (!entry.startsWith("chromium")) continue;
      for (const rel of ["chrome-linux/chrome", "chrome-linux64/chrome"]) {
        const candidate = path.join(pwDir, entry, rel);
        if (fs.existsSync(candidate)) return candidate;
      }
    }
  }
  throw new Error("No Chromium/Chrome binary found. Set CHROME_BIN or install chromium.");
}

async function waitForDevTools(port, timeoutMs = 20000) {
  const start = Date.now();
  while (Date.now() - start < timeoutMs) {
    try {
      const res = await fetch(`http://127.0.0.1:${port}/json/new?about:blank`, {
        method: "PUT",
      });
      if (res.ok) return await res.json();
    } catch {
      // fallback for older Chrome versions that accept GET
      try {
        const res2 = await fetch(`http://127.0.0.1:${port}/json/new?about:blank`);
        if (res2.ok) return await res2.json();
      } catch {
        // retry
      }
    }
    await new Promise((r) => setTimeout(r, 200));
  }
  throw new Error(`Chromium DevTools did not respond on port ${port} within ${timeoutMs}ms`);
}

class CdpClient {
  constructor(wsUrl) {
    this.ws = new WebSocket(wsUrl);
    this.nextId = 1;
    this.pending = new Map();
    this.ready = new Promise((resolve, reject) => {
      this.ws.addEventListener("open", () => resolve());
      this.ws.addEventListener("error", (err) => reject(err));
    });
    this.ws.addEventListener("message", (evt) => {
      const msg = JSON.parse(String(evt.data));
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(`CDP ${msg.error.code}: ${msg.error.message}`));
        else resolve(msg.result);
      }
    });
  }

  async send(method, params = {}) {
    await this.ready;
    const id = this.nextId++;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params }));
    });
  }

  close() {
    try {
      this.ws.close();
    } catch {
      // ignore
    }
  }
}

async function main() {
  const args = parseArgs(process.argv.slice(2));
  if (!args.htmlPath || !args.outputMp4) {
    console.error("Usage: render-scene.mjs <scene.html> <output.mp4> [--width W] [--height H] [--fps F] [--duration D]");
    process.exit(2);
  }
  if (typeof WebSocket === "undefined") {
    throw new Error("Node.js 22+ with global WebSocket is required.");
  }

  const absHtml = path.resolve(args.htmlPath);
  if (!fs.existsSync(absHtml)) {
    throw new Error(`Scene HTML not found: ${absHtml}`);
  }
  const absOut = path.resolve(args.outputMp4);
  fs.mkdirSync(path.dirname(absOut), { recursive: true });

  const chromeBin = findChromium();
  const userDataDir = fs.mkdtempSync(path.join(os.tmpdir(), "hf-chrome-"));
  const port = 9300 + Math.floor(Math.random() * 600);

  const chrome = spawn(
    chromeBin,
    [
      "--headless=new",
      "--disable-gpu",
      "--no-sandbox",
      "--disable-setuid-sandbox",
      "--disable-dev-shm-usage",
      "--hide-scrollbars",
      "--mute-audio",
      "--allow-file-access-from-files",
      `--user-data-dir=${userDataDir}`,
      `--remote-debugging-port=${port}`,
      `--window-size=${args.width},${args.height}`,
      "about:blank",
    ],
    { stdio: "ignore" }
  );

  let cdp = null;
  let ffmpeg = null;

  try {
    const target = await waitForDevTools(port);
    cdp = new CdpClient(target.webSocketDebuggerUrl);

    await cdp.send("Page.enable");
    await cdp.send("Emulation.setDeviceMetricsOverride", {
      width: args.width,
      height: args.height,
      deviceScaleFactor: 1,
      mobile: false,
    });

    const fileUrl = pathToFileURL(absHtml).href;
    await cdp.send("Page.navigate", { url: fileUrl });

    // Wait for window.__hf.ready (or load event)
    await cdp.send("Runtime.evaluate", {
      expression: `(async () => {
        for (let i = 0; i < 50; i++) {
          if (window.__hf && window.__hf.ready) {
            await window.__hf.ready;
            return true;
          }
          await new Promise(r => setTimeout(r, 100));
        }
        return false;
      })()`,
      awaitPromise: true,
      returnByValue: true,
    });

    const metaRes = await cdp.send("Runtime.evaluate", {
      expression: `({
        duration: window.__hf ? Number(window.__hf.duration) : 4.0,
        fps: window.__hf ? Number(window.__hf.fps) : 30
      })`,
      returnByValue: true,
    });
    const meta = metaRes?.result?.value || {};
    const duration = args.duration && args.duration > 0 ? args.duration : (meta.duration > 0 ? meta.duration : 4.0);
    const fps = args.fps && args.fps > 0 ? args.fps : (meta.fps > 0 ? meta.fps : 30);
    const totalFrames = Math.max(1, Math.round(duration * fps));

    ffmpeg = spawn(
      "ffmpeg",
      [
        "-y",
        "-f", "image2pipe",
        "-vcodec", "mjpeg",
        "-framerate", String(fps),
        "-i", "-",
        "-f", "lavfi",
        "-i", `anullsrc=channel_layout=stereo:sample_rate=48000:d=${duration.toFixed(3)}`,
        "-c:v", "libx264",
        "-preset", "veryfast",
        "-crf", "20",
        "-pix_fmt", "yuv420p",
        "-c:a", "aac",
        "-b:a", "192k",
        "-shortest",
        "-movflags", "+faststart",
        absOut,
      ],
      { stdio: ["pipe", "ignore", "pipe"] }
    );

    let ffmpegErr = "";
    ffmpeg.stderr.on("data", (d) => {
      ffmpegErr += d.toString();
      if (ffmpegErr.length > 8000) ffmpegErr = ffmpegErr.slice(-8000);
    });

    const ffmpegDone = new Promise((resolve, reject) => {
      ffmpeg.on("error", reject);
      ffmpeg.on("close", (code) => {
        if (code === 0) resolve();
        else reject(new Error(`FFmpeg exited ${code}: ${ffmpegErr}`));
      });
    });

    for (let f = 0; f < totalFrames; f++) {
      const t = Math.min(duration, f / fps);
      await cdp.send("Runtime.evaluate", {
        expression: `window.__hf && window.__hf.seek(${t.toFixed(5)})`,
        returnByValue: true,
      });
      const shot = await cdp.send("Page.captureScreenshot", {
        format: "jpeg",
        quality: 90,
      });
      const buf = Buffer.from(shot.data, "base64");
      if (!ffmpeg.stdin.write(buf)) {
        await new Promise((r) => ffmpeg.stdin.once("drain", r));
      }
    }

    ffmpeg.stdin.end();
    await ffmpegDone;

    console.log(JSON.stringify({ ok: true, output: absOut, frames: totalFrames, duration, fps }));
  } finally {
    if (cdp) cdp.close();
    try {
      chrome.kill("SIGKILL");
    } catch {
      // ignore
    }
    try {
      fs.rmSync(userDataDir, { recursive: true, force: true });
    } catch {
      // ignore
    }
  }
}

main().catch((err) => {
  console.error(`render-scene error: ${err.message}`);
  process.exit(1);
});
