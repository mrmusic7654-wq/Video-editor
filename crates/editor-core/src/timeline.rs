use crate::project::{
    AudioTrack, AudioTrackRole, CaptionCue, Chapter, Clip, ClipKind, Project, SilenceTrimRule,
};
use thiserror::Error;
use uuid::Uuid;

#[derive(Debug, Error)]
pub enum TimelineError {
    #[error("Invalid time range: start={start:.2}s must be >= 0 and < end={end:.2}s")]
    InvalidRange { start: f64, end: f64 },
    #[error("Clip '{0}' not found")]
    ClipNotFound(String),
    #[error("Empty text field: {0}")]
    EmptyField(&'static str),
}

fn short_id(prefix: &str) -> String {
    format!("{}_{}", prefix, &Uuid::new_v4().simple().to_string()[..8])
}

fn validate_range(start: f64, end: f64) -> Result<(), TimelineError> {
    if !start.is_finite() || !end.is_finite() || start < 0.0 || end <= start {
        return Err(TimelineError::InvalidRange { start, end });
    }
    Ok(())
}

pub fn add_chapter(
    project: &mut Project,
    title: String,
    start_sec: f64,
    end_sec: f64,
    summary: Option<String>,
) -> Result<Chapter, TimelineError> {
    if title.trim().is_empty() {
        return Err(TimelineError::EmptyField("title"));
    }
    validate_range(start_sec, end_sec)?;
    let chapter = Chapter {
        id: short_id("ch"),
        title: title.trim().to_string(),
        start_sec,
        end_sec,
        summary,
    };
    project.chapters.push(chapter.clone());
    project
        .chapters
        .sort_by(|a, b| a.start_sec.partial_cmp(&b.start_sec).unwrap_or(std::cmp::Ordering::Equal));
    project.touch();
    Ok(chapter)
}

#[allow(clippy::too_many_arguments)]
pub fn add_clip(
    project: &mut Project,
    track: u32,
    kind: ClipKind,
    start_sec: f64,
    end_sec: f64,
    label: String,
    asset_path: Option<String>,
    transition_in: Option<String>,
    params: serde_json::Value,
) -> Result<Clip, TimelineError> {
    validate_range(start_sec, end_sec)?;
    let clip = Clip {
        id: short_id("clip"),
        track,
        kind,
        start_sec,
        end_sec,
        label,
        asset_path,
        scene_html_path: None,
        transition_in,
        params,
    };
    project.clips.push(clip.clone());
    project.clips.sort_by(|a, b| {
        a.track
            .cmp(&b.track)
            .then_with(|| a.start_sec.partial_cmp(&b.start_sec).unwrap_or(std::cmp::Ordering::Equal))
    });
    project.touch();
    Ok(clip)
}

pub fn remove_clip(project: &mut Project, clip_id: &str) -> Result<Clip, TimelineError> {
    let idx = project
        .clips
        .iter()
        .position(|c| c.id == clip_id)
        .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;
    let removed = project.clips.remove(idx);
    project.touch();
    Ok(removed)
}

pub fn trim_clip(
    project: &mut Project,
    clip_id: &str,
    new_start_sec: f64,
    new_end_sec: f64,
) -> Result<Clip, TimelineError> {
    validate_range(new_start_sec, new_end_sec)?;
    let clip = project
        .clips
        .iter_mut()
        .find(|c| c.id == clip_id)
        .ok_or_else(|| TimelineError::ClipNotFound(clip_id.to_string()))?;
    clip.start_sec = new_start_sec;
    clip.end_sec = new_end_sec;
    let out = clip.clone();
    project.touch();
    Ok(out)
}

pub fn add_caption(
    project: &mut Project,
    start_sec: f64,
    end_sec: f64,
    text: String,
    highlight_words: Vec<String>,
) -> Result<CaptionCue, TimelineError> {
    if text.trim().is_empty() {
        return Err(TimelineError::EmptyField("text"));
    }
    validate_range(start_sec, end_sec)?;
    let cue = CaptionCue {
        id: short_id("cap"),
        start_sec,
        end_sec,
        text: text.trim().to_string(),
        highlight_words,
    };
    project.captions.push(cue.clone());
    project
        .captions
        .sort_by(|a, b| a.start_sec.partial_cmp(&b.start_sec).unwrap_or(std::cmp::Ordering::Equal));
    project.touch();
    Ok(cue)
}

#[allow(clippy::too_many_arguments)]
pub fn add_audio_track(
    project: &mut Project,
    role: AudioTrackRole,
    file_path: String,
    start_sec: f64,
    gain_db: f64,
    fade_in_sec: f64,
    fade_out_sec: f64,
    duck_under_voice: bool,
) -> Result<AudioTrack, TimelineError> {
    if file_path.trim().is_empty() {
        return Err(TimelineError::EmptyField("file_path"));
    }
    if !start_sec.is_finite() || start_sec < 0.0 {
        return Err(TimelineError::InvalidRange {
            start: start_sec,
            end: start_sec + 1.0,
        });
    }
    let track = AudioTrack {
        id: short_id("aud"),
        role,
        file_path,
        start_sec,
        gain_db,
        fade_in_sec: fade_in_sec.max(0.0),
        fade_out_sec: fade_out_sec.max(0.0),
        duck_under_voice,
    };
    project.audio_tracks.push(track.clone());
    project.touch();
    Ok(track)
}

pub fn set_silence_trim_rule(
    project: &mut Project,
    threshold_db: f64,
    min_silence_sec: f64,
    pad_sec: f64,
) -> SilenceTrimRule {
    let rule = SilenceTrimRule {
        threshold_db: threshold_db.clamp(-80.0, -5.0),
        min_silence_sec: min_silence_sec.clamp(0.15, 5.0),
        pad_sec: pad_sec.clamp(0.02, 0.5),
    };
    project.silence_trim = Some(rule.clone());
    project.touch();
    rule
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::project::{AspectRatio, ThemePreset};

    #[test]
    fn add_and_trim_clips() {
        let mut proj = Project::new("Demo".into(), AspectRatio::Landscape16x9, 30, ThemePreset::EditorialDark);
        let c = add_clip(&mut proj, 0, ClipKind::TitleCard, 0.0, 4.0, "Intro".into(), None, None, serde_json::json!({})).unwrap();
        let trimmed = trim_clip(&mut proj, &c.id, 0.5, 5.0).unwrap();
        assert!((trimmed.duration_sec() - 4.5).abs() < 1e-6);
        assert!(trim_clip(&mut proj, &c.id, 5.0, 4.0).is_err());
    }
}
