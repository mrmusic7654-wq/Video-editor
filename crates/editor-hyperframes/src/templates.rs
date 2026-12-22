use editor_core::{Clip, Project};
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::{Path, PathBuf};
use thiserror::Error;

#[derive(Debug, Error)]
pub enum TemplateError {
    #[error("Template '{0}' not found in '{1}'")]
    NotFound(String, String),
    #[error("IO error: {0}")]
    Io(#[from] std::io::Error),
    #[error("JSON error: {0}")]
    Json(#[from] serde_json::Error),
    #[error("Template missing /*HF_DATA*/.../*END_HF_DATA*/ marker")]
    MissingMarker,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SceneOutput {
    pub clip_id: String,
    pub html_path: String,
    pub template: String,
    pub duration_sec: f64,
}

fn ensure_runtime_assets(templates_dir: &Path, scenes_dir: &Path) -> Result<(), TemplateError> {
    fs::create_dir_all(scenes_dir)?;
    for asset in ["runtime.js", "base.css"] {
        let src = templates_dir.join(asset);
        let dst = scenes_dir.join(asset);
        if src.exists() {
            fs::copy(&src, &dst)?;
        }
    }
    Ok(())
}

fn escape_highlight_html(text: &str, highlights: &[String]) -> String {
    let norm: Vec<String> = highlights
        .iter()
        .map(|w| w.to_lowercase().chars().filter(|c| c.is_alphanumeric()).collect())
        .collect();
    text.split_whitespace()
        .map(|word| {
            let escaped = word
                .replace('&', "&amp;")
                .replace('<', "&lt;")
                .replace('>', "&gt;");
            let key: String = word
                .to_lowercase()
                .chars()
                .filter(|c| c.is_alphanumeric())
                .collect();
            if !key.is_empty() && norm.iter().any(|h| h == &key) {
                format!("<span class=\"hf-hl\">{}</span>", escaped)
            } else {
                escaped
            }
        })
        .collect::<Vec<_>>()
        .join(" ")
}

pub fn generate_scene_html(
    project: &Project,
    clip: &Clip,
    templates_dir: &Path,
    scenes_dir: &Path,
    template_override: Option<&str>,
) -> Result<SceneOutput, TemplateError> {
    ensure_runtime_assets(templates_dir, scenes_dir)?;

    let tpl_name = template_override
        .or_else(|| clip.kind.template_name())
        .unwrap_or("title-card");
    let tpl_path = templates_dir.join(format!("{}.html", tpl_name));
    if !tpl_path.exists() {
        return Err(TemplateError::NotFound(
            tpl_name.to_string(),
            templates_dir.display().to_string(),
        ));
    }

    let raw = fs::read_to_string(&tpl_path)?;
    let start_marker = "/*HF_DATA*/";
    let end_marker = "/*END_HF_DATA*/";
    let start_idx = raw.find(start_marker).ok_or(TemplateError::MissingMarker)?;
    let end_idx = raw.find(end_marker).ok_or(TemplateError::MissingMarker)?;

    let mut payload = match clip.params.as_object() {
        Some(map) => map.clone(),
        None => serde_json::Map::new(),
    };
    payload.insert("duration".into(), serde_json::json!(clip.duration_sec()));
    payload.insert("fps".into(), serde_json::json!(project.fps));
    payload.insert("aspect".into(), serde_json::json!(project.aspect.as_str()));
    payload.insert("theme".into(), serde_json::json!(project.theme.as_str()));

    let clip_captions: Vec<serde_json::Value> = project
        .captions
        .iter()
        .filter(|c| c.end_sec > clip.start_sec && c.start_sec < clip.end_sec)
        .map(|c| {
            serde_json::json!({
                "start": (c.start_sec - clip.start_sec).max(0.0),
                "end": (c.end_sec - clip.start_sec).min(clip.duration_sec()),
                "text": c.text,
                "html": escape_highlight_html(&c.text, &c.highlight_words)
            })
        })
        .collect();
    payload.insert("captions".into(), serde_json::json!(clip_captions));

    let json_str = serde_json::to_string_pretty(&serde_json::Value::Object(payload))?;
    let mut rendered = String::with_capacity(raw.len() + json_str.len());
    rendered.push_str(&raw[..start_idx + start_marker.len()]);
    rendered.push_str(&json_str);
    rendered.push_str(&raw[end_idx..]);

    let out_path: PathBuf = scenes_dir.join(format!("{}.html", clip.id));
    fs::write(&out_path, rendered)?;

    Ok(SceneOutput {
        clip_id: clip.id.clone(),
        html_path: out_path.display().to_string(),
        template: tpl_name.to_string(),
        duration_sec: clip.duration_sec(),
    })
}

pub fn materialize_project_scenes(
    project: &mut Project,
    templates_dir: &Path,
    scenes_dir: &Path,
) -> Result<Vec<SceneOutput>, TemplateError> {
    let mut outputs = Vec::new();
    let clips_snapshot = project.clips.clone();
    for clip in &clips_snapshot {
        if clip.scene_html_path.is_some() {
            continue;
        }
        if clip.kind.template_name().is_some() {
            let out = generate_scene_html(project, clip, templates_dir, scenes_dir, None)?;
            if let Some(target) = project.clips.iter_mut().find(|c| c.id == clip.id) {
                target.scene_html_path = Some(out.html_path.clone());
            }
            outputs.push(out);
        }
    }
    Ok(outputs)
}
