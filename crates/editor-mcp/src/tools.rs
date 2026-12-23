use editor_core::timeline::{
    add_audio_track, add_caption, add_chapter, add_clip, remove_clip, set_silence_trim_rule,
    trim_clip,
};
use editor_core::{
    lint_project, parse_script, plan_chunks, AspectRatio, AudioTrackRole, ClipKind, Project,
    ThemePreset, VideoProjectStore,
};
use editor_hyperframes::ffmpeg::FfmpegBackend;
use editor_hyperframes::{
    generate_scene_html, materialize_project_scenes, read_job_status, render_project_resumable,
};
use serde_json::{json, Value};
use std::fs;
use std::path::PathBuf;

pub struct ToolContext {
    pub store: VideoProjectStore,
    pub templates_dir: PathBuf,
}

fn parse_clip_kind(s: &str) -> ClipKind {
    match s.trim().to_lowercase().as_str() {
        "title-card" | "title" => ClipKind::TitleCard,
        "kinetic-quote" | "quote" => ClipKind::KineticQuote,
        "lower-third" => ClipKind::LowerThird,
        "data-chart" | "chart" => ClipKind::DataChart,
        "comparison-split" | "comparison" | "split" => ClipKind::ComparisonSplit,
        "stat-callout" | "stat" => ClipKind::StatCallout,
        "chapter-roadmap" | "roadmap" => ClipKind::ChapterRoadmap,
        "broll-kenburns" | "broll" | "kenburns" => ClipKind::BrollKenburns,
        "custom-html" | "custom" => ClipKind::CustomHtml,
        "video-asset" | "video" => ClipKind::VideoAsset,
        _ => ClipKind::TitleCard,
    }
}

fn parse_audio_role(s: &str) -> AudioTrackRole {
    match s.trim().to_lowercase().as_str() {
        "music" | "bgm" => AudioTrackRole::Music,
        "sfx" => AudioTrackRole::Sfx,
        _ => AudioTrackRole::Narration,
    }
}

fn req_str<'a>(args: &'a Value, key: &str) -> Result<&'a str, String> {
    args.get(key)
        .and_then(|v| v.as_str())
        .ok_or_else(|| format!("Missing required string argument '{}'", key))
}

fn req_f64(args: &Value, key: &str) -> Result<f64, String> {
    args.get(key)
        .and_then(|v| v.as_f64())
        .ok_or_else(|| format!("Missing required numeric argument '{}'", key))
}

pub fn list_tools() -> Value {
    json!({
        "tools": [
            {
                "name": "parse_script",
                "description": "Parse a long-form script into chapters, word counts, visual cues [BRACKETED], and estimated duration.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "script": { "type": "string" },
                        "words_per_minute": { "type": "number", "default": 150 }
                    },
                    "required": ["script"]
                }
            },
            {
                "name": "create_project",
                "description": "Create and persist a new video editing project under the job directory.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "title": { "type": "string" },
                        "aspect": { "type": "string", "enum": ["16:9", "9:16"], "default": "16:9" },
                        "fps": { "type": "integer", "enum": [30, 60], "default": 30 },
                        "theme": { "type": "string", "enum": ["editorial-dark", "studio-warm", "newsroom-bold", "minimal-light"], "default": "editorial-dark" },
                        "script_text": { "type": "string" }
                    },
                    "required": ["job_id", "title"]
                }
            },
            {
                "name": "get_project",
                "description": "Load the current project JSON (chapters, clips, captions, audio tracks).",
                "inputSchema": {
                    "type": "object",
                    "properties": { "job_id": { "type": "string" } },
                    "required": ["job_id"]
                }
            },
            {
                "name": "add_chapter",
                "description": "Add a named chapter marker to the project timeline.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "title": { "type": "string" },
                        "start_sec": { "type": "number" },
                        "end_sec": { "type": "number" },
                        "summary": { "type": "string" }
                    },
                    "required": ["job_id", "title", "start_sec", "end_sec"]
                }
            },
            {
                "name": "add_clip",
                "description": "Add a visual clip or HyperFrames motion-graphic scene to the timeline.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "track": { "type": "integer", "default": 0 },
                        "kind": { "type": "string", "enum": ["title-card", "kinetic-quote", "lower-third", "data-chart", "comparison-split", "stat-callout", "chapter-roadmap", "broll-kenburns", "custom-html", "video-asset"] },
                        "start_sec": { "type": "number" },
                        "end_sec": { "type": "number" },
                        "label": { "type": "string" },
                        "asset_path": { "type": "string" },
                        "transition_in": { "type": "string" },
                        "params": { "type": "object" }
                    },
                    "required": ["job_id", "kind", "start_sec", "end_sec", "label"]
                }
            },
            {
                "name": "trim_clip",
                "description": "Adjust start and end timestamps of an existing clip.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "clip_id": { "type": "string" },
                        "start_sec": { "type": "number" },
                        "end_sec": { "type": "number" }
                    },
                    "required": ["job_id", "clip_id", "start_sec", "end_sec"]
                }
            },
            {
                "name": "remove_clip",
                "description": "Remove a clip from the timeline by ID.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "clip_id": { "type": "string" }
                    },
                    "required": ["job_id", "clip_id"]
                }
            },
            {
                "name": "add_caption",
                "description": "Add a timed caption cue with optional accent highlight words.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "start_sec": { "type": "number" },
                        "end_sec": { "type": "number" },
                        "text": { "type": "string" },
                        "highlight_words": { "type": "array", "items": { "type": "string" } }
                    },
                    "required": ["job_id", "start_sec", "end_sec", "text"]
                }
            },
            {
                "name": "add_audio_track",
                "description": "Register narration, music bed, or SFX track with gain, fades, and voice ducking.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "role": { "type": "string", "enum": ["narration", "music", "sfx"] },
                        "file_path": { "type": "string" },
                        "start_sec": { "type": "number", "default": 0 },
                        "gain_db": { "type": "number", "default": 0 },
                        "fade_in_sec": { "type": "number", "default": 0.05 },
                        "fade_out_sec": { "type": "number", "default": 0.05 },
                        "duck_under_voice": { "type": "boolean", "default": false }
                    },
                    "required": ["job_id", "role", "file_path"]
                }
            },
            {
                "name": "trim_silences",
                "description": "Configure silence removal parameters (threshold dB, min duration, breathing pad) for the audio pipeline.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "threshold_db": { "type": "number", "default": -38.0 },
                        "min_silence_sec": { "type": "number", "default": 0.55 },
                        "pad_sec": { "type": "number", "default": 0.1 }
                    },
                    "required": ["job_id"]
                }
            },
            {
                "name": "generate_scene",
                "description": "Generate deterministic HyperFrames HTML (window.__hf) for one clip or all clips without HTML yet.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "clip_id": { "type": "string" },
                        "template": { "type": "string" }
                    },
                    "required": ["job_id"]
                }
            },
            {
                "name": "write_custom_scene",
                "description": "Write custom deterministic HyperFrames HTML using window.__hf and attach it to a clip.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "clip_id": { "type": "string" },
                        "html": { "type": "string" }
                    },
                    "required": ["job_id", "clip_id", "html"]
                }
            },
            {
                "name": "lint_project",
                "description": "Run QA checks: overlaps, gaps, static holds, missing assets, non-deterministic scene timers, caption reading speed, and audio clipping.",
                "inputSchema": {
                    "type": "object",
                    "properties": { "job_id": { "type": "string" } },
                    "required": ["job_id"]
                }
            },
            {
                "name": "plan_chunks",
                "description": "Split a long-form timeline into resumable chunk definitions (default 90s).",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "max_chunk_sec": { "type": "number", "default": 90 }
                    },
                    "required": ["job_id"]
                }
            },
            {
                "name": "render_project",
                "description": "Run resumable chunked rendering (HyperFrames/FFmpeg) and concatenate into output.mp4.",
                "inputSchema": {
                    "type": "object",
                    "properties": {
                        "job_id": { "type": "string" },
                        "max_chunk_sec": { "type": "number", "default": 90 }
                    },
                    "required": ["job_id"]
                }
            },
            {
                "name": "get_render_status",
                "description": "Read status.json progress for a video rendering job.",
                "inputSchema": {
                    "type": "object",
                    "properties": { "job_id": { "type": "string" } },
                    "required": ["job_id"]
                }
            }
        ]
    })
}

pub fn call_tool(ctx: &ToolContext, name: &str, args: &Value) -> Result<Value, String> {
    match name {
        "parse_script" => {
            let script = req_str(args, "script")?;
            let wpm = args.get("words_per_minute").and_then(|v| v.as_f64()).unwrap_or(150.0);
            let parsed = parse_script(script, wpm);
            serde_json::to_value(parsed).map_err(|e| e.to_string())
        }
        "create_project" => {
            let job_id = req_str(args, "job_id")?;
            let title = req_str(args, "title")?;
            let aspect = AspectRatio::parse(args.get("aspect").and_then(|v| v.as_str()).unwrap_or("16:9"));
            let fps = args.get("fps").and_then(|v| v.as_u64()).unwrap_or(30) as u32;
            let theme = ThemePreset::parse(args.get("theme").and_then(|v| v.as_str()).unwrap_or("editorial-dark"));
            let mut project = Project::new(title.to_string(), aspect, fps, theme);
            if let Some(script) = args.get("script_text").and_then(|v| v.as_str()) {
                project.script_text = script.to_string();
            }
            let path = ctx.store.save(job_id, &project).map_err(|e| e.to_string())?;
            Ok(json!({ "job_id": job_id, "project_path": path, "project": project }))
        }
        "get_project" => {
            let job_id = req_str(args, "job_id")?;
            let proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            serde_json::to_value(proj).map_err(|e| e.to_string())
        }
        "add_chapter" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let ch = add_chapter(
                &mut proj,
                req_str(args, "title")?.to_string(),
                req_f64(args, "start_sec")?,
                req_f64(args, "end_sec")?,
                args.get("summary").and_then(|v| v.as_str()).map(|s| s.to_string()),
            )
            .map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(ch).map_err(|e| e.to_string())
        }
        "add_clip" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let track = args.get("track").and_then(|v| v.as_u64()).unwrap_or(0) as u32;
            let kind = parse_clip_kind(req_str(args, "kind")?);
            let params = args.get("params").cloned().unwrap_or_else(|| json!({}));
            let clip = add_clip(
                &mut proj,
                track,
                kind,
                req_f64(args, "start_sec")?,
                req_f64(args, "end_sec")?,
                req_str(args, "label")?.to_string(),
                args.get("asset_path").and_then(|v| v.as_str()).map(|s| s.to_string()),
                args.get("transition_in").and_then(|v| v.as_str()).map(|s| s.to_string()),
                params,
            )
            .map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(clip).map_err(|e| e.to_string())
        }
        "trim_clip" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let clip = trim_clip(
                &mut proj,
                req_str(args, "clip_id")?,
                req_f64(args, "start_sec")?,
                req_f64(args, "end_sec")?,
            )
            .map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(clip).map_err(|e| e.to_string())
        }
        "remove_clip" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let clip = remove_clip(&mut proj, req_str(args, "clip_id")?).map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(clip).map_err(|e| e.to_string())
        }
        "add_caption" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let highlights = args
                .get("highlight_words")
                .and_then(|v| v.as_array())
                .map(|arr| {
                    arr.iter()
                        .filter_map(|x| x.as_str().map(|s| s.to_string()))
                        .collect::<Vec<_>>()
                })
                .unwrap_or_default();
            let cue = add_caption(
                &mut proj,
                req_f64(args, "start_sec")?,
                req_f64(args, "end_sec")?,
                req_str(args, "text")?.to_string(),
                highlights,
            )
            .map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(cue).map_err(|e| e.to_string())
        }
        "add_audio_track" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let track = add_audio_track(
                &mut proj,
                parse_audio_role(req_str(args, "role")?),
                req_str(args, "file_path")?.to_string(),
                args.get("start_sec").and_then(|v| v.as_f64()).unwrap_or(0.0),
                args.get("gain_db").and_then(|v| v.as_f64()).unwrap_or(0.0),
                args.get("fade_in_sec").and_then(|v| v.as_f64()).unwrap_or(0.05),
                args.get("fade_out_sec").and_then(|v| v.as_f64()).unwrap_or(0.05),
                args.get("duck_under_voice").and_then(|v| v.as_bool()).unwrap_or(false),
            )
            .map_err(|e| e.to_string())?;
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(track).map_err(|e| e.to_string())
        }
        "trim_silences" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let rule = set_silence_trim_rule(
                &mut proj,
                args.get("threshold_db").and_then(|v| v.as_f64()).unwrap_or(-38.0),
                args.get("min_silence_sec").and_then(|v| v.as_f64()).unwrap_or(0.55),
                args.get("pad_sec").and_then(|v| v.as_f64()).unwrap_or(0.1),
            );
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(rule).map_err(|e| e.to_string())
        }
        "generate_scene" => {
            let job_id = req_str(args, "job_id")?;
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let scenes_dir = ctx.store.scenes_dir(job_id);
            let outputs = if let Some(clip_id) = args.get("clip_id").and_then(|v| v.as_str()) {
                let tpl = args.get("template").and_then(|v| v.as_str());
                let clip = proj
                    .clips
                    .iter()
                    .find(|c| c.id == clip_id)
                    .cloned()
                    .ok_or_else(|| format!("Clip '{}' not found", clip_id))?;
                let out = generate_scene_html(&proj, &clip, &ctx.templates_dir, &scenes_dir, tpl)
                    .map_err(|e| e.to_string())?;
                if let Some(target) = proj.clips.iter_mut().find(|c| c.id == clip_id) {
                    target.scene_html_path = Some(out.html_path.clone());
                }
                vec![out]
            } else {
                materialize_project_scenes(&mut proj, &ctx.templates_dir, &scenes_dir)
                    .map_err(|e| e.to_string())?
            };
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            serde_json::to_value(outputs).map_err(|e| e.to_string())
        }
        "write_custom_scene" => {
            let job_id = req_str(args, "job_id")?;
            let clip_id = req_str(args, "clip_id")?;
            let html = req_str(args, "html")?;
            if !html.contains("window.__hf") {
                return Err("Custom HTML must register window.__hf deterministic seek clock.".into());
            }
            let mut proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let scenes_dir = ctx.store.scenes_dir(job_id);
            fs::create_dir_all(&scenes_dir).map_err(|e| e.to_string())?;
            let path = scenes_dir.join(format!("{}.html", clip_id));
            fs::write(&path, html).map_err(|e| e.to_string())?;
            let target = proj
                .clips
                .iter_mut()
                .find(|c| c.id == clip_id)
                .ok_or_else(|| format!("Clip '{}' not found", clip_id))?;
            target.scene_html_path = Some(path.display().to_string());
            ctx.store.save(job_id, &proj).map_err(|e| e.to_string())?;
            Ok(json!({ "clip_id": clip_id, "html_path": path }))
        }
        "lint_project" => {
            let job_id = req_str(args, "job_id")?;
            let proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let job_dir = ctx.store.job_dir(job_id);
            let report = lint_project(&proj, Some(&job_dir));
            serde_json::to_value(report).map_err(|e| e.to_string())
        }
        "plan_chunks" => {
            let job_id = req_str(args, "job_id")?;
            let proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let max_chunk = args.get("max_chunk_sec").and_then(|v| v.as_f64());
            let chunks = plan_chunks(&proj, max_chunk);
            serde_json::to_value(chunks).map_err(|e| e.to_string())
        }
        "render_project" => {
            let job_id = req_str(args, "job_id")?;
            let proj = ctx.store.load(job_id).map_err(|e| e.to_string())?;
            let job_dir = ctx.store.job_dir(job_id);
            let max_chunk = args.get("max_chunk_sec").and_then(|v| v.as_f64());
            let backend = FfmpegBackend::default();
            let status = render_project_resumable(job_id, &proj, &job_dir, &backend, max_chunk)
                .map_err(|e| e.to_string())?;
            serde_json::to_value(status).map_err(|e| e.to_string())
        }
        "get_render_status" => {
            let job_id = req_str(args, "job_id")?;
            let job_dir = ctx.store.job_dir(job_id);
            let status = read_job_status(&job_dir).map_err(|e| e.to_string())?;
            Ok(json!({ "status": status }))
        }
        other => Err(format!("Unknown tool '{}'", other)),
    }
}
