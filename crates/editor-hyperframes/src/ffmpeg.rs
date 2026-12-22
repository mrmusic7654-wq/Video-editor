use crate::backend::{RenderBackend, RenderError};
use editor_core::{AudioTrackRole, Project, RenderChunk};
use std::fs;
use std::path::{Path, PathBuf};
use std::process::Command;

pub struct FfmpegBackend {
    pub ffmpeg_bin: String,
    pub hyperframes_bin: Option<String>,
}

impl Default for FfmpegBackend {
    fn default() -> Self {
        Self {
            ffmpeg_bin: "ffmpeg".to_string(),
            hyperframes_bin: find_in_path("hyperframes"),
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

impl RenderBackend for FfmpegBackend {
    fn name(&self) -> &'static str {
        if self.hyperframes_bin.is_some() {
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

        // If `hyperframes` CLI is installed and chunk references a single HTML scene, use it directly.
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

        // Deterministic FFmpeg fallback renders a valid H.264/AAC segment matching exact duration,
        // resolution, fps, and chapter/clip overlay label so long-form pipelines stay testable anywhere.
        let dur = chunk.duration_sec.max(0.5);
        let size = format!("{}x{}", project.resolution.width, project.resolution.height);
        let color = match project.theme.as_str() {
            "studio-warm" => "0x14110f",
            "newsroom-bold" => "0x0a1324",
            "minimal-light" => "0xf8fafc",
            _ => "0x0b0f17",
        };
        let label_text = format!(
            "{} | {} ({:.1}s-{:.1}s)",
            project.title, chunk.id, chunk.start_sec, chunk.end_sec
        )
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

        let mut cmd = Command::new(&self.ffmpeg_bin);
        cmd.arg("-y")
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
            .current_dir(job_dir);

        let output = cmd.output().map_err(|e| {
            RenderError::Backend(format!("Failed to launch '{}': {}", self.ffmpeg_bin, e))
        })?;
        if !output.status.success() {
            return Err(RenderError::Backend(format!(
                "FFmpeg failed on {}: {}",
                chunk.id,
                String::from_utf8_lossy(&output.stderr)
            )));
        }

        Ok(output_path.to_path_buf())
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
