use crate::project::Project;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct RenderChunk {
    pub index: usize,
    pub id: String,
    pub start_sec: f64,
    pub end_sec: f64,
    pub duration_sec: f64,
    pub clip_ids: Vec<String>,
    pub output_filename: String,
}

pub fn plan_chunks(project: &Project, max_chunk_sec: Option<f64>) -> Vec<RenderChunk> {
    let chunk_len = max_chunk_sec
        .unwrap_or(project.chunk_duration_sec)
        .clamp(15.0, 300.0);
    let total = project.total_duration_sec();
    if total <= 0.0 {
        return Vec::new();
    }

    let mut chunks = Vec::new();
    let mut start = 0.0_f64;
    let mut idx = 0_usize;

    while start < total - 1e-4 {
        let end = (start + chunk_len).min(total);
        let clip_ids: Vec<String> = project
            .clips
            .iter()
            .filter(|c| c.end_sec > start && c.start_sec < end)
            .map(|c| c.id.clone())
            .collect();

        chunks.push(RenderChunk {
            index: idx,
            id: format!("chunk_{:04}", idx),
            start_sec: (start * 1000.0).round() / 1000.0,
            end_sec: (end * 1000.0).round() / 1000.0,
            duration_sec: ((end - start) * 1000.0).round() / 1000.0,
            clip_ids,
            output_filename: format!("chunk_{:04}.mp4", idx),
        });

        start = end;
        idx += 1;
    }

    chunks
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::project::{AspectRatio, ClipKind, ThemePreset};
    use crate::timeline::add_clip;

    #[test]
    fn splits_long_timeline_into_chunks() {
        let mut proj = Project::new("Long".into(), AspectRatio::Landscape16x9, 30, ThemePreset::EditorialDark);
        add_clip(&mut proj, 0, ClipKind::TitleCard, 0.0, 210.0, "Long segment".into(), None, None, serde_json::json!({})).unwrap();
        let chunks = plan_chunks(&proj, Some(90.0));
        assert_eq!(chunks.len(), 3);
        assert!((chunks[0].duration_sec - 90.0).abs() < 1e-3);
        assert!((chunks[2].duration_sec - 30.0).abs() < 1e-3);
    }
}
