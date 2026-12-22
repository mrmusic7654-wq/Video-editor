use crate::project::Project;
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::Path;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum LintSeverity {
    Error,
    Warning,
    Info,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LintIssue {
    pub severity: LintSeverity,
    pub code: String,
    pub message: String,
    pub target_id: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct LintReport {
    pub ok: bool,
    pub error_count: usize,
    pub warning_count: usize,
    pub total_duration_sec: f64,
    pub issues: Vec<LintIssue>,
}

pub fn lint_project(project: &Project, base_dir: Option<&Path>) -> LintReport {
    let mut issues = Vec::new();

    if project.clips.is_empty() {
        issues.push(LintIssue {
            severity: LintSeverity::Error,
            code: "EMPTY_TIMELINE".into(),
            message: "Project has no clips on the timeline.".into(),
            target_id: None,
        });
    }

    // Check per-track clip overlaps, invalid durations, static holds, missing assets, scene determinism
    let mut by_track: std::collections::BTreeMap<u32, Vec<_>> = std::collections::BTreeMap::new();
    for clip in &project.clips {
        by_track.entry(clip.track).or_default().push(clip);

        let dur = clip.duration_sec();
        if dur <= 0.0 {
            issues.push(LintIssue {
                severity: LintSeverity::Error,
                code: "INVALID_CLIP_DURATION".into(),
                message: format!("Clip '{}' has non-positive duration ({:.2}s).", clip.label, dur),
                target_id: Some(clip.id.clone()),
            });
        } else if dur > 12.0 {
            issues.push(LintIssue {
                severity: LintSeverity::Warning,
                code: "STATIC_HOLD_TOO_LONG".into(),
                message: format!(
                    "Clip '{}' holds for {:.1}s (>12s). Consider a visual change or B-roll cut.",
                    clip.label, dur
                ),
                target_id: Some(clip.id.clone()),
            });
        }

        if let Some(asset) = &clip.asset_path {
            let exists = if let Some(base) = base_dir {
                Path::new(asset).exists() || base.join(asset).exists()
            } else {
                Path::new(asset).exists()
            };
            if !exists {
                issues.push(LintIssue {
                    severity: LintSeverity::Error,
                    code: "MISSING_MEDIA_ASSET".into(),
                    message: format!("Asset '{}' for clip '{}' was not found.", asset, clip.label),
                    target_id: Some(clip.id.clone()),
                });
            }
        }

        if let Some(html_path) = &clip.scene_html_path {
            let resolved = base_dir
                .map(|b| if Path::new(html_path).is_absolute() { Path::new(html_path).to_path_buf() } else { b.join(html_path) })
                .unwrap_or_else(|| Path::new(html_path).to_path_buf());
            if let Ok(content) = fs::read_to_string(&resolved) {
                if !content.contains("window.__hf") {
                    issues.push(LintIssue {
                        severity: LintSeverity::Error,
                        code: "MISSING_HF_CLOCK".into(),
                        message: format!("Scene HTML '{}' does not register window.__hf.", html_path),
                        target_id: Some(clip.id.clone()),
                    });
                }
                for banned in ["setTimeout(", "setInterval(", "Date.now("] {
                    if content.contains(banned) {
                        issues.push(LintIssue {
                            severity: LintSeverity::Error,
                            code: "NON_DETERMINISTIC_TIMER".into(),
                            message: format!(
                                "Scene HTML '{}' uses banned wall-clock call '{}'.",
                                html_path, banned
                            ),
                            target_id: Some(clip.id.clone()),
                        });
                    }
                }
            } else {
                issues.push(LintIssue {
                    severity: LintSeverity::Error,
                    code: "MISSING_SCENE_HTML".into(),
                    message: format!("Scene HTML '{}' not found.", html_path),
                    target_id: Some(clip.id.clone()),
                });
            }
        }
    }

    for (track, mut clips) in by_track {
        clips.sort_by(|a, b| a.start_sec.partial_cmp(&b.start_sec).unwrap_or(std::cmp::Ordering::Equal));
        for pair in clips.windows(2) {
            let a = pair[0];
            let b = pair[1];
            if a.end_sec > b.start_sec + 1e-3 {
                issues.push(LintIssue {
                    severity: LintSeverity::Error,
                    code: "CLIP_OVERLAP".into(),
                    message: format!(
                        "Track {} clips '{}' ({:.2}-{:.2}s) and '{}' ({:.2}-{:.2}s) overlap.",
                        track, a.label, a.start_sec, a.end_sec, b.label, b.start_sec, b.end_sec
                    ),
                    target_id: Some(b.id.clone()),
                });
            } else if track == 0 && b.start_sec - a.end_sec > 0.25 {
                issues.push(LintIssue {
                    severity: LintSeverity::Warning,
                    code: "TIMELINE_GAP".into(),
                    message: format!(
                        "Black gap of {:.2}s between '{}' and '{}' on base track 0.",
                        b.start_sec - a.end_sec,
                        a.label,
                        b.label
                    ),
                    target_id: Some(b.id.clone()),
                });
            }
        }
    }

    // Check captions
    let mut caps = project.captions.clone();
    caps.sort_by(|a, b| a.start_sec.partial_cmp(&b.start_sec).unwrap_or(std::cmp::Ordering::Equal));
    for cap in &caps {
        let dur = (cap.end_sec - cap.start_sec).max(0.0);
        if dur <= 0.0 {
            issues.push(LintIssue {
                severity: LintSeverity::Error,
                code: "INVALID_CAPTION_DURATION".into(),
                message: format!("Caption '{}' has invalid duration.", cap.text),
                target_id: Some(cap.id.clone()),
            });
            continue;
        }
        let chars = cap.text.chars().count();
        if chars > 84 {
            issues.push(LintIssue {
                severity: LintSeverity::Warning,
                code: "CAPTION_TOO_LONG".into(),
                message: format!("Caption has {} chars (>84). Split into two cues.", chars),
                target_id: Some(cap.id.clone()),
            });
        }
        let cps = chars as f64 / dur;
        if cps > 22.0 {
            issues.push(LintIssue {
                severity: LintSeverity::Warning,
                code: "CAPTION_TOO_FAST".into(),
                message: format!("Caption reading speed is {:.1} cps (>22 cps).", cps),
                target_id: Some(cap.id.clone()),
            });
        }
    }
    for pair in caps.windows(2) {
        if pair[0].end_sec > pair[1].start_sec + 1e-3 {
            issues.push(LintIssue {
                severity: LintSeverity::Error,
                code: "CAPTION_OVERLAP".into(),
                message: format!("Captions '{}' and '{}' overlap.", pair[0].text, pair[1].text),
                target_id: Some(pair[1].id.clone()),
            });
        }
    }

    // Check long-form chapter hygiene
    let total = project.total_duration_sec();
    if total > 180.0 && project.chapters.len() < 2 {
        issues.push(LintIssue {
            severity: LintSeverity::Warning,
            code: "MISSING_CHAPTERS".into(),
            message: format!("Video is {:.1}s long (>3 min) with fewer than 2 chapters.", total),
            target_id: None,
        });
    }

    // Check audio levels
    for track in &project.audio_tracks {
        if track.gain_db > 6.0 {
            issues.push(LintIssue {
                severity: LintSeverity::Warning,
                code: "AUDIO_CLIPPING_RISK".into(),
                message: format!("Audio track '{}' gain ({:.1} dB) may clip.", track.id, track.gain_db),
                target_id: Some(track.id.clone()),
            });
        }
    }

    let error_count = issues
        .iter()
        .filter(|i| i.severity == LintSeverity::Error)
        .count();
    let warning_count = issues
        .iter()
        .filter(|i| i.severity == LintSeverity::Warning)
        .count();

    LintReport {
        ok: error_count == 0,
        error_count,
        warning_count,
        total_duration_sec: total,
        issues,
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::project::{AspectRatio, ClipKind, ThemePreset};
    use crate::timeline::{add_caption, add_clip};

    #[test]
    fn flags_overlap_and_passes_clean_project() {
        let mut proj = Project::new("QA".into(), AspectRatio::Landscape16x9, 30, ThemePreset::EditorialDark);
        add_clip(&mut proj, 0, ClipKind::TitleCard, 0.0, 4.0, "A".into(), None, None, serde_json::json!({})).unwrap();
        add_clip(&mut proj, 0, ClipKind::LowerThird, 3.0, 6.0, "B".into(), None, None, serde_json::json!({})).unwrap();
        let rep = lint_project(&proj, None);
        assert!(!rep.ok);
        assert_eq!(rep.error_count, 1);

        proj.clips[1].start_sec = 4.0;
        add_caption(&mut proj, 0.5, 3.5, "Welcome to our test video.".into(), vec![]).unwrap();
        let rep2 = lint_project(&proj, None);
        assert!(rep2.ok);
    }
}
