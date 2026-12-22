(function () {
  "use strict";

  function clamp(v, min, max) {
    return v < min ? min : v > max ? max : v;
  }

  function lerp(a, b, t) {
    return a + (b - a) * t;
  }

  function progress(t, start, end) {
    if (end <= start) return t >= end ? 1 : 0;
    return clamp((t - start) / (end - start), 0, 1);
  }

  function easeOutCubic(p) {
    var x = clamp(p, 0, 1);
    return 1 - Math.pow(1 - x, 3);
  }

  function easeInOutQuart(p) {
    var x = clamp(p, 0, 1);
    return x < 0.5 ? 8 * x * x * x * x : 1 - Math.pow(-2 * x + 2, 4) / 2;
  }

  function easeInOutSine(p) {
    var x = clamp(p, 0, 1);
    return -(Math.cos(Math.PI * x) - 1) / 2;
  }

  function springOut(p) {
    var x = clamp(p, 0, 1);
    if (x === 0 || x === 1) return x;
    return Math.pow(2, -10 * x) * Math.sin(((x * 10 - 0.75) * (2 * Math.PI)) / 3) + 1;
  }

  function escapeHtml(value) {
    return String(value == null ? "" : value)
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#39;");
  }

  function applyTheme(theme) {
    var root = document.documentElement;
    var presets = {
      "editorial-dark": {
        bg: "#0b0f17",
        surface: "#121a2a",
        fg: "#f4f7fb",
        muted: "#94a3b8",
        accent: "#38bdf8",
        accent2: "#f59e0b"
      },
      "studio-warm": {
        bg: "#14110f",
        surface: "#231d19",
        fg: "#faf5ee",
        muted: "#b5a699",
        accent: "#e06d44",
        accent2: "#6d9b84"
      },
      "newsroom-bold": {
        bg: "#0a1324",
        surface: "#13213c",
        fg: "#ffffff",
        muted: "#94a3b8",
        accent: "#ef4444",
        accent2: "#38bdf8"
      },
      "minimal-light": {
        bg: "#f8fafc",
        surface: "#e2e8f0",
        fg: "#0f172a",
        muted: "#475569",
        accent: "#4f46e5",
        accent2: "#10b981"
      }
    };
    var p = presets[theme] || presets["editorial-dark"];
    root.style.setProperty("--hf-bg", p.bg);
    root.style.setProperty("--hf-surface", p.surface);
    root.style.setProperty("--hf-fg", p.fg);
    root.style.setProperty("--hf-muted", p.muted);
    root.style.setProperty("--hf-accent", p.accent);
    root.style.setProperty("--hf-accent2", p.accent2);
  }

  var state = {
    duration: 5.0,
    fps: 30,
    time: 0,
    captions: [],
    renderer: null,
    readyResolve: null
  };

  var readyPromise = new Promise(function (resolve) {
    state.readyResolve = resolve;
  });

  var hf = {
    get duration() {
      return state.duration;
    },
    get fps() {
      return state.fps;
    },
    get currentTime() {
      return state.time;
    },
    ready: readyPromise,
    helpers: {
      clamp: clamp,
      lerp: lerp,
      progress: progress,
      easeOutCubic: easeOutCubic,
      easeInOutQuart: easeInOutQuart,
      easeInOutSine: easeInOutSine,
      springOut: springOut,
      escapeHtml: escapeHtml,
      applyTheme: applyTheme
    },
    configure: function (config, renderFn) {
      var data = config || window.__HF_DATA__ || {};
      state.duration = typeof data.duration === "number" && data.duration > 0 ? data.duration : 5.0;
      state.fps = typeof data.fps === "number" && data.fps > 0 ? data.fps : 30;
      state.captions = Array.isArray(data.captions) ? data.captions : [];
      state.renderer = typeof renderFn === "function" ? renderFn : null;

      applyTheme(data.theme || "editorial-dark");

      var aspect = data.aspect || "16:9";
      document.body.setAttribute("data-aspect", aspect);
      var stage = document.getElementById("hf-stage");
      if (stage) {
        if (aspect === "9:16") {
          stage.style.width = "1080px";
          stage.style.height = "1920px";
        } else {
          stage.style.width = "1920px";
          stage.style.height = "1080px";
        }
      }

      hf.seek(0);

      var fontsReady =
        document.fonts && document.fonts.ready ? document.fonts.ready : Promise.resolve();
      fontsReady.then(function () {
        if (state.readyResolve) {
          state.readyResolve(true);
          state.readyResolve = null;
        }
      });
    },
    seek: function (timeSeconds) {
      var t = clamp(Number(timeSeconds) || 0, 0, state.duration);
      state.time = t;
      if (state.renderer) {
        state.renderer(t, state.duration, hf.helpers);
      }
      var captions = state.captions;
      var captionEl = document.getElementById("hf-caption");
      if (captionEl) {
        var active = null;
        for (var i = 0; i < captions.length; i++) {
          var c = captions[i];
          if (t >= c.start && t <= c.end) {
            active = c;
            break;
          }
        }
        if (active) {
          captionEl.style.opacity = "1";
          captionEl.innerHTML = active.html || escapeHtml(active.text || "");
        } else {
          captionEl.style.opacity = "0";
        }
      }
      return t;
    }
  };

  window.__hf = hf;
})();
