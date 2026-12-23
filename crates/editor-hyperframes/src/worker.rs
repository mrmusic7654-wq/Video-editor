use crate::backend::{ChunkProgress, JobRenderState, JobStatus, RenderBackend, RenderError};
use chrono::Utc;
use editor_core::{plan_chunks, Project};
use std::fs;
use std::path::{Path, PathBuf};

pub fn status_path(job_dir: &Path) -> PathBuf {
    job_dir.join("status.json")
}

pub fn write_job_status(job_dir: &Path, status: &JobStatus) -> Result<(), RenderError> {
    fs::create_dir_all(job_dir)?;
    let raw = serde_json::to_string_pretty(status)?;
    let tmp = job_dir.join("status.json.tmp");
    let final_path = status_path(job_dir);
    fs::write(&tmp, raw)?;
    fs::rename(&tmp, &final_path)?;
    Ok(())
}

pub fn read_job_status(job_dir: &Path) -> Result<Option<JobStatus>, RenderError> {
    let path = status_path(job_dir);
    if !path.exists() {
        return Ok(None);
    }
    let raw = fs::read_to_string(path)?;
    let parsed: JobStatus = serde_json::from_str(&raw)?;
    Ok(Some(parsed))
}

pub fn render_project_resumable(
    job_id: &str,
    project: &Project,
    job_dir: &Path,
    backend: &dyn RenderBackend,
    max_chunk_sec: Option<f64>,
) -> Result<JobStatus, RenderError> {
    let chunks_dir = job_dir.join("chunks");
    fs::create_dir_all(&chunks_dir)?;

    let chunks = plan_chunks(project, max_chunk_sec);
    let prev = read_job_status(job_dir).ok().flatten();
    let mut status = JobStatus::new(
        job_id,
        JobRenderState::Rendering,
        &format!("Starting chunked render using {}", backend.name()),
    );
    status.renderer_used = Some(backend.name().to_string());
    if let Some(p) = prev {
        status.engine_used = p.engine_used;
        status.fallback_reason = p.fallback_reason;
        status.skills_loaded = p.skills_loaded;
    }
    status.total_chunks = chunks.len();
    status.chunks = chunks
        .iter()
        .map(|c| {
            let chunk_file = chunks_dir.join(&c.output_filename);
            let done = chunk_file.exists() && chunk_file.metadata().map(|m| m.len() > 0).unwrap_or(false);
            ChunkProgress {
                id: c.id.clone(),
                index: c.index,
                start_sec: c.start_sec,
                end_sec: c.end_sec,
                state: if done { "completed".into() } else { "pending".into() },
                output_path: if done {
                    Some(chunk_file.display().to_string())
                } else {
                    None
                },
                error: None,
            }
        })
        .collect();
    write_job_status(job_dir, &status)?;

    let mut chunk_paths = Vec::with_capacity(chunks.len());
    let mut completed = 0usize;

    for (i, chunk) in chunks.iter().enumerate() {
        let out_file = chunks_dir.join(&chunk.output_filename);
        let already_done = out_file.exists() && out_file.metadata().map(|m| m.len() > 0).unwrap_or(false);
        if !already_done {
            status.chunks[i].state = "rendering".into();
            status.phase_message = format!(
                "Rendering chunk {}/{} ({:.1}s - {:.1}s)",
                i + 1,
                chunks.len(),
                chunk.start_sec,
                chunk.end_sec
            );
            status.updated_at = Utc::now();
            write_job_status(job_dir, &status)?;

            match backend.render_chunk(project, chunk, job_dir, &out_file) {
                Ok(_) => {
                    status.chunks[i].state = "completed".into();
                    status.chunks[i].output_path = Some(out_file.display().to_string());
                }
                Err(e) => {
                    status.chunks[i].state = "failed".into();
                    status.chunks[i].error = Some(e.to_string());
                    status.state = JobRenderState::Failed;
                    status.error = Some(e.to_string());
                    status.phase_message = format!("Failed on {}", chunk.id);
                    status.updated_at = Utc::now();
                    write_job_status(job_dir, &status)?;
                    return Err(e);
                }
            }
        }
        completed += 1;
        status.completed_chunks = completed;
        status.progress_pct = if chunks.is_empty() {
            95.0
        } else {
            (completed as f64 / chunks.len() as f64) * 90.0
        };
        status.updated_at = Utc::now();
        write_job_status(job_dir, &status)?;
        chunk_paths.push(out_file);
    }

    status.state = JobRenderState::Concatenating;
    status.phase_message = "Concatenating chunks into final MP4".into();
    status.progress_pct = 93.0;
    status.updated_at = Utc::now();
    write_job_status(job_dir, &status)?;

    let final_mp4 = job_dir.join("output.mp4");
    backend.concat_chunks(project, &chunk_paths, &final_mp4)?;

    status.state = JobRenderState::Completed;
    status.phase_message = "Render completed".into();
    status.progress_pct = 100.0;
    status.output_mp4 = Some(final_mp4.display().to_string());
    status.updated_at = Utc::now();
    write_job_status(job_dir, &status)?;

    Ok(status)
}
