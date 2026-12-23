use chrono::{DateTime, Utc};
use editor_core::{Project, RenderChunk};
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum RenderError {
    #[error("Render backend error: {0}")]
    Backend(String),
    #[error("IO error: {0}")]
    Io(#[from] std::io::Error),
    #[error("JSON error: {0}")]
    Json(#[from] serde_json::Error),
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "snake_case")]
pub enum JobRenderState {
    Queued,
    Planning,
    Linting,
    Rendering,
    Concatenating,
    Completed,
    Failed,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ChunkProgress {
    pub id: String,
    pub index: usize,
    pub start_sec: f64,
    pub end_sec: f64,
    pub state: String,
    pub output_path: Option<String>,
    pub error: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct JobStatus {
    pub job_id: String,
    pub state: JobRenderState,
    pub phase_message: String,
    pub progress_pct: f64,
    pub total_chunks: usize,
    pub completed_chunks: usize,
    pub output_mp4: Option<String>,
    pub error: Option<String>,
    pub updated_at: DateTime<Utc>,
    #[serde(default)]
    pub engine_used: Option<String>,
    #[serde(default)]
    pub renderer_used: Option<String>,
    #[serde(default)]
    pub fallback_reason: Option<String>,
    #[serde(default)]
    pub skills_loaded: Vec<String>,
    #[serde(default)]
    pub chunks: Vec<ChunkProgress>,
}

impl JobStatus {
    pub fn new(job_id: &str, state: JobRenderState, message: &str) -> Self {
        Self {
            job_id: job_id.to_string(),
            state,
            phase_message: message.to_string(),
            progress_pct: 0.0,
            total_chunks: 0,
            completed_chunks: 0,
            output_mp4: None,
            error: None,
            updated_at: Utc::now(),
            engine_used: None,
            renderer_used: None,
            fallback_reason: None,
            skills_loaded: Vec::new(),
            chunks: Vec::new(),
        }
    }
}

pub trait RenderBackend {
    fn name(&self) -> &'static str;

    fn render_chunk(
        &self,
        project: &Project,
        chunk: &RenderChunk,
        job_dir: &Path,
        output_path: &Path,
    ) -> Result<PathBuf, RenderError>;

    fn concat_chunks(
        &self,
        project: &Project,
        chunk_paths: &[PathBuf],
        output_mp4: &Path,
    ) -> Result<PathBuf, RenderError>;
}
