pub mod backend;
pub mod ffmpeg;
pub mod templates;
pub mod worker;

pub use backend::{ChunkProgress, JobRenderState, JobStatus, RenderBackend, RenderError};
pub use templates::{generate_scene_html, materialize_project_scenes, SceneOutput};
pub use worker::{read_job_status, render_project_resumable, write_job_status};
