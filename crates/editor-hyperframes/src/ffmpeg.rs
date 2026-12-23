use crate::backend::{RenderBackend, RenderError};
use editor_core::{AudioTrackRole, Clip, Project, RenderChunk};
use std::env;
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command;

pub struct FfmpegBackend {
    pub ffmpeg_bin: String,
    pub hyperframes_bin: Option<String>,
    pub node_bin: Option<String>,
    pub render_scene_script: Option<PathBuf>,
}

impl Default for FfmpegBackend {
    fn default() -> Self {
        let render_scene_script = find_render_scene_script();
        Self {
            ffmpeg_bin: "ffmpeg".to_string(),
            hyperframes_bin: find_in_path("hyperframes"),
            node_bin: find_in_path("node"),
            render_scene_script,
        }
    }
}

fn find_in_path(bin: &str) -> Option<String> {
    Command::new("which")
        .arg(bin)
        .output()
        .ok()
        .filter(|o| o.status.success())
        .map(|o| String::from_utf8_lossy(&o.stdout).trim().to_string())
        .filter(|s| !s.is_empty())
}

fn find_render_scene_script() -> Option<PathBuf> {
    if let Ok(p) = env::var("VIDEO_EDITOR_RENDER_SCENE_MJS") {
        let pb = PathBuf::from(p);
        if pb.exists() {
            return Some(pb);
        }
    }
    for candidate in [
        "/data/video-editor/infra/instabox/render-scene.mjs",
        "infra/instabox/render-scene.mjs",
    ] {
        let pb = PathBuf::from(candidate);
        if pb.exists() {
            return Some(pb);
        }
    }
    None
}

pub fn build_concat_file(chunk_paths: &[PathBuf], list_path: &Path) -> std::io::Result<()> {
    let mut body = String::new();
    for path in chunk_paths {
        let escaped = path.display().to_string().replace('\'', "'\\''");
        body.push_str(&format!("file '{}'\n", escaped));
    }
    fs::write(list_path, body)
}

pub fn build_loudnorm_filter(target_lufs: f64) -> String {
    format!("loudnorm=I={:.1}:TP=-1.0:LRA=11", target_lufs.clamp(-24.0, -9.0))
}

impl FfmpegBackend {
    fn render_html_scene(
        &self,
        project: &Project,
        html_path: &str,
        duration_sec: f64,
        out_mp4: &Path,
    ) -> Result<(), RenderError> {
        let node = self
            .node_bin
            .as_ref()
            .ok_or_else(|| RenderError::Backend("node binary not found".into()))?;
        let script = self
            .render_scene_script
            .as_ref()
            .ok_or_else(|| RenderError::Backend("render-scene.mjs not found".into()))?;

        let output = Command::new(node)
            .arg(script)
            .arg(html_path)
            .arg(out_mp4)
            .arg("--width")
            .arg(project.resolution.width.to_string())
            .arg("--height")
            .arg(project.resolution.height.to_string())
            .arg("--fps")
            .arg(project.fps.to_string())
            .arg("--duration")
            .arg(format!("{:.3}", duration_sec.max(0.2)))
            .output()
            .map_err(|e| RenderError::Backend(format!("Failed to launch node renderer: {}", e)))?;

        if !output.status.success() {
            return Err(RenderError::Backend(format!(
                "render-scene.mjs failed on {}: {}",
                html_path,
                String::from_utf8_lossy(&output.stderr)
            )));
        }
        Ok(())
    }

    fn render_color_fallback(
        &self,
        project: &Project,
        label: &str,
        duration_sec: f64,
        job_dir: &Path,
        output_path: &Path,
    ) -> Result<PathBuf, RenderError> {
        let dur = duration_sec.max(0.5);
        let size = format!("{}x{}", project.resolution.width, project.resolution.height);
        let color = match project.theme.as_str() {
            "studio-warm" => "0x14110f",
            "newsroom-bold" => "0x0a1324",
            "minimal-light" => "0xf8fafc",
            _ => "0x0b0f17",
        };
        let label_text = label
            .replace('\\', "\\\\")
            .replace(':', "\\:")
            .replace('%', "%%")
            .replace('\'', "");
        let text_color = if project.theme.as_str() == "minimal-light" {
            "0x0f172a"
        } else {
            "0xf4f7fb"
        };
        let drawtext = format!(
            "drawtext=text='{}':fontcolor={}:fontsize=36:x=(w-text_w)/2:y=(h-text_h)/2",
            label_text, text_color
        );

        let output = Command::new(&self.ffmpeg_bin)
            .arg("-y")
            .arg("-f")
            .arg("lavfi")
            .arg("-i")
            .arg(format!("color=c={}:s={}:r={}:d={:.3}", color, size, project.fps, dur))
            .arg("-f")
            .arg("lavfi")
            .arg("-i")
            .arg(format!("anullsrc=channel_layout=stereo:sample_rate=48000:d={:.3}", dur))
            .arg("-vf")
            .arg(drawtext)
            .arg("-c:v")
            .arg("libx264")
            .arg("-preset")
            .arg("veryfast")
            .arg("-pix_fmt")
            .arg("yuv420p")
            .arg("-c:a")
            .arg("aac")
            .arg("-b:a")
            .arg("192k")
            .arg("-shortest")
            .arg(output_path)
            .current_dir(job_dir)
            .output()
            .map_err(|e| {
                RenderError::Backend(format!("Failed to launch '{}': {}", self.ffmpeg_bin, e))
            })?;

        if !output.status.success() {
            return Err(RenderError::Backend(format!(
                "FFmpeg failed: {}",
                String::from_utf8_lossy(&output.stderr)
            )));
        }
        Ok(output_path.to_path_buf())
    }
}

impl RenderBackend for FfmpegBackend {
    fn name(&self) -> &'static str {
        if self.node_bin.is_some() && self.render_scene_script.is_some() {
            "chromium-cdp+ffmpeg"
        } else if self.hyperframes_bin.is_some() {
            "hyperframes+ffmpeg"
        } else {
            "ffmpeg-fallback"
        }
    }

    fn render_chunk(
        &self,
        project: &Project,
        chunk: &RenderChunk,
        job_dir: &Path,
        output_path: &Path,
    ) -> Result<PathBuf, RenderError> {
        if let Some(parent) = output_path.parent() {
            fs::create_dir_all(parent)?;
        }

        // Collect all clips overlapping this chunk on base track 0, ordered by start time.
        let mut clips: Vec<&Clip> = project
            .clips
            .iter()
            .filter(|c| c.track == 0 && c.end_sec > chunk.start_sec && c.start_sec < chunk.end_sec)
            .collect();
        clips.sort_by(|a, b| {
            a.start_sec
                .partial_cmp(&b.start_sec)
                .unwrap_or(std::cmp::Ordering::Equal)
        });

        let can_use_cdp = self.node_bin.is_some() && self.render_scene_script.is_some();

        if can_use_cdp && !clips.is_empty() {
            let clip_dir = job_dir.join("chunks").join(format!("{}_clips", chunk.id));
            fs::create_dir_all(&clip_dir)?;
            let mut segment_paths: Vec<PathBuf> = Vec::with_capacity(clips.len());

            for clip in clips {
                let seg_start = clip.start_sec.max(chunk.start_sec);
                let seg_end = clip.end_sec.min(chunk.end_sec);
                let seg_dur = (seg_end - seg_start).max(0.2);
                let seg_out = clip_dir.join(format!("{}.mp4", clip.id));

                let mut rendered_real = false;
                if let Some(html_path) = &clip.scene_html_path {
                    if Path::new(html_path).exists() {
                        match self.render_html_scene(project, html_path, seg_dur, &seg_out) {
                            Ok(_) if seg_out.exists() => rendered_real = true,
                            Ok(_) => {}
                            Err(e) => {
                                eprintln!("WARN: CDP scene render failed for {}: {}", clip.id, e);
                            }
                        }
                    }
                }
                if !rendered_real {
                    self.render_color_fallback(project, &clip.label, seg_dur, job_dir, &seg_out)?;
                }
                segment_paths.push(seg_out);
            }

            if segment_paths.len() == 1 {
                fs::copy(&segment_paths[0], output_path)?;
                return Ok(output_path.to_path_buf());
            }

            let list_path = clip_dir.join("concat.txt");
            build_concat_file(&segment_paths, &list_path)?;
            let output = Command::new(&self.ffmpeg_bin)
                .arg("-y")
                .arg("-f")
                .arg("concat")
                .arg("-safe")
                .arg("0")
                .arg("-i")
                .arg(&list_path)
                .arg("-c")
                .arg("copy")
                .arg("-movflags")
                .arg("+faststart")
                .arg(output_path)
                .output()
                .map_err(|e| RenderError::Backend(format!("FFmpeg chunk concat failed: {}", e)))?;
            if output.status.success() && output_path.exists() {
                return Ok(output_path.to_path_buf());
            }
            return Err(RenderError::Backend(format!(
                "FFmpeg chunk concat failed on {}: {}",
                chunk.id,
                String::from_utf8_lossy(&output.stderr)
            )));
        }

        // Single-scene hyperframes CLI path if available.
        if let Some(hf_bin) = &self.hyperframes_bin {
            if chunk.clip_ids.len() == 1 {
                if let Some(clip) = project.clips.iter().find(|c| c.id == chunk.clip_ids[0]) {
                    if let Some(html_path) = &clip.scene_html_path {
                        let status = Command::new(hf_bin)
                            .arg("render")
                            .arg(html_path)
                            .arg("-o")
                            .arg(output_path)
                            .arg("--fps")
                            .arg(project.fps.to_string())
                            .status();
                        if let Ok(s) = status {
                            if s.success() && output_path.exists() {
                                return Ok(output_path.to_path_buf());
                            }
                        }
                    }
                }
            }
        }

        let label = format!(
            "{} | {} ({:.1}s-{:.1}s)",
            project.title, chunk.id, chunk.start_sec, chunk.end_sec
        );
        self.render_color_fallback(project, &label, chunk.duration_sec, job_dir, output_path)
    }

    fn concat_chunks(
        &self,
        project: &Project,
        chunk_paths: &[PathBuf],
        output_mp4: &Path,
    ) -> Result<PathBuf, RenderError> {
        let parent = output_mp4.parent().unwrap_or_else(|| Path::new("."));
        fs::create_dir_all(parent)?;
        let list_path = parent.join("concat_list.txt");
        build_concat_file(chunk_paths, &list_path)?;

        let voice_track = project
            .audio_tracks
            .iter()
            .find(|t| t.role == AudioTrackRole::Narration && Path::new(&t.file_path).exists());

        let mut cmd = Command::new(&self.ffmpeg_bin);
        cmd.arg("-y")
            .arg("-f")
            .arg("concat")
            .arg("-safe")
            .arg("0")
            .arg("-i")
            .arg(&list_path);

        if let Some(voice) = voice_track {
            cmd.arg("-i")
                .arg(&voice.file_path)
                .arg("-map")
                .arg("0:v:0")
                .arg("-map")
                .arg("1:a:0")
                .arg("-c:v")
                .arg("copy")
                .arg("-af")
                .arg(build_loudnorm_filter(project.target_lufs))
                .arg("-c:a")
                .arg("aac")
                .arg("-b:a")
                .arg("192k")
                .arg("-shortest");
        } else {
            cmd.arg("-c").arg("copy");
        }

        cmd.arg("-movflags").arg("+faststart").arg(output_mp4);

        let output = cmd.output().map_err(|e| {
            RenderError::Backend(format!("Failed to launch '{}': {}", self.ffmpeg_bin, e))
        })?;
        if !output.status.success() {
            return Err(RenderError::Backend(format!(
                "FFmpeg concat failed: {}",
                String::from_utf8_lossy(&output.stderr)
            )));
        }

        Ok(output_mp4.to_path_buf())
    }
}
