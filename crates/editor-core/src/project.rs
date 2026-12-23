use chrono::{DateTime, Utc};
use serde::{Deserialize, Serialize};
use std::fs;
use std::path::{Path, PathBuf};
use uuid::Uuid;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub enum AspectRatio {
    #[serde(rename = "16:9")]
    Landscape16x9,
    #[serde(rename = "9:16")]
    Portrait9x16,
}

impl AspectRatio {
    pub fn as_str(&self) -> &'static str {
        match self {
            AspectRatio::Landscape16x9 => "16:9",
            AspectRatio::Portrait9x16 => "9:16",
        }
    }

    pub fn parse(value: &str) -> Self {
        match value.trim() {
            "9:16" | "portrait" | "vertical" => AspectRatio::Portrait9x16,
            _ => AspectRatio::Landscape16x9,
        }
    }

    pub fn default_resolution(&self) -> Resolution {
        match self {
            AspectRatio::Landscape16x9 => Resolution {
                width: 1920,
                height: 1080,
            },
            AspectRatio::Portrait9x16 => Resolution {
                width: 1080,
                height: 1920,
            },
        }
    }
}

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
pub struct Resolution {
    pub width: u32,
    pub height: u32,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "kebab-case")]
pub enum ThemePreset {
    EditorialDark,
    StudioWarm,
    NewsroomBold,
    MinimalLight,
}

impl ThemePreset {
    pub fn as_str(&self) -> &'static str {
        match self {
            ThemePreset::EditorialDark => "editorial-dark",
            ThemePreset::StudioWarm => "studio-warm",
            ThemePreset::NewsroomBold => "newsroom-bold",
            ThemePreset::MinimalLight => "minimal-light",
        }
    }

    pub fn parse(value: &str) -> Self {
        match value.trim().to_lowercase().as_str() {
            "studio-warm" | "warm" => ThemePreset::StudioWarm,
            "newsroom-bold" | "newsroom" | "bold" => ThemePreset::NewsroomBold,
            "minimal-light" | "light" => ThemePreset::MinimalLight,
            _ => ThemePreset::EditorialDark,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "kebab-case")]
pub enum ClipKind {
    TitleCard,
    KineticQuote,
    LowerThird,
    DataChart,
    ComparisonSplit,
    StatCallout,
    ChapterRoadmap,
    BrollKenburns,
    CustomHtml,
    VideoAsset,
}

impl ClipKind {
    pub fn template_name(&self) -> Option<&'static str> {
        match self {
            ClipKind::TitleCard => Some("title-card"),
            ClipKind::KineticQuote => Some("kinetic-quote"),
            ClipKind::LowerThird => Some("lower-third"),
            ClipKind::DataChart => Some("data-chart"),
            ClipKind::ComparisonSplit => Some("comparison-split"),
            ClipKind::StatCallout => Some("stat-callout"),
            ClipKind::ChapterRoadmap => Some("chapter-roadmap"),
            ClipKind::BrollKenburns => Some("broll-kenburns"),
            ClipKind::CustomHtml | ClipKind::VideoAsset => None,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Chapter {
    pub id: String,
    pub title: String,
    pub start_sec: f64,
    pub end_sec: f64,
    pub summary: Option<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Clip {
    pub id: String,
    pub track: u32,
    pub kind: ClipKind,
    pub start_sec: f64,
    pub end_sec: f64,
    pub label: String,
    pub asset_path: Option<String>,
    pub scene_html_path: Option<String>,
    #[serde(default)]
    pub transition_in: Option<String>,
    #[serde(default = "default_json_obj")]
    pub params: serde_json::Value,
}

fn default_json_obj() -> serde_json::Value {
    serde_json::json!({})
}

impl Clip {
    pub fn duration_sec(&self) -> f64 {
        (self.end_sec - self.start_sec).max(0.0)
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct CaptionCue {
    pub id: String,
    pub start_sec: f64,
    pub end_sec: f64,
    pub text: String,
    #[serde(default)]
    pub highlight_words: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "kebab-case")]
pub enum AudioTrackRole {
    Narration,
    Music,
    Sfx,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct AudioTrack {
    pub id: String,
    pub role: AudioTrackRole,
    pub file_path: String,
    pub start_sec: f64,
    #[serde(default = "default_gain_db")]
    pub gain_db: f64,
    #[serde(default = "default_fade")]
    pub fade_in_sec: f64,
    #[serde(default = "default_fade")]
    pub fade_out_sec: f64,
    #[serde(default)]
    pub duck_under_voice: bool,
}

fn default_gain_db() -> f64 {
    0.0
}

fn default_fade() -> f64 {
    0.05
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct SilenceTrimRule {
    pub threshold_db: f64,
    pub min_silence_sec: f64,
    pub pad_sec: f64,
}

impl Default for SilenceTrimRule {
    fn default() -> Self {
        Self {
            threshold_db: -38.0,
            min_silence_sec: 0.55,
            pad_sec: 0.1,
        }
    }
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct Project {
    pub id: String,
    pub title: String,
    pub aspect: AspectRatio,
    pub resolution: Resolution,
    pub fps: u32,
    pub theme: ThemePreset,
    pub chunk_duration_sec: f64,
    pub target_lufs: f64,
    pub created_at: DateTime<Utc>,
    pub updated_at: DateTime<Utc>,
    #[serde(default)]
    pub script_text: String,
    #[serde(default)]
    pub chapters: Vec<Chapter>,
    #[serde(default)]
    pub clips: Vec<Clip>,
    #[serde(default)]
    pub captions: Vec<CaptionCue>,
    #[serde(default)]
    pub audio_tracks: Vec<AudioTrack>,
    #[serde(default)]
    pub silence_trim: Option<SilenceTrimRule>,
}

impl Project {
    pub fn new(title: String, aspect: AspectRatio, fps: u32, theme: ThemePreset) -> Self {
        let now = Utc::now();
        Self {
            id: format!("proj_{}", &Uuid::new_v4().simple().to_string()[..12]),
            title,
            aspect,
            resolution: aspect.default_resolution(),
            fps: if fps == 60 { 60 } else { 30 },
            theme,
            chunk_duration_sec: 90.0,
            target_lufs: -14.0,
            created_at: now,
            updated_at: now,
            script_text: String::new(),
            chapters: Vec::new(),
            clips: Vec::new(),
            captions: Vec::new(),
            audio_tracks: Vec::new(),
            silence_trim: None,
        }
    }

    pub fn total_duration_sec(&self) -> f64 {
        let clip_max = self
            .clips
            .iter()
            .map(|c| c.end_sec)
            .fold(0.0_f64, f64::max);
        let chapter_max = self
            .chapters
            .iter()
            .map(|c| c.end_sec)
            .fold(0.0_f64, f64::max);
        let cap_max = self
            .captions
            .iter()
            .map(|c| c.end_sec)
            .fold(0.0_f64, f64::max);
        clip_max.max(chapter_max).max(cap_max)
    }

    pub fn touch(&mut self) {
        self.updated_at = Utc::now();
    }
}

pub struct VideoProjectStore {
    root: PathBuf,
}

impl VideoProjectStore {
    pub fn new(root: impl Into<PathBuf>) -> Self {
        Self { root: root.into() }
    }

    pub fn job_dir(&self, job_id: &str) -> PathBuf {
        self.root.join(job_id)
    }

    pub fn project_path(&self, job_id: &str) -> PathBuf {
        self.job_dir(job_id).join("project.json")
    }

    pub fn scenes_dir(&self, job_id: &str) -> PathBuf {
        self.job_dir(job_id).join("scenes")
    }

    pub fn chunks_dir(&self, job_id: &str) -> PathBuf {
        self.job_dir(job_id).join("chunks")
    }

    pub fn save(&self, job_id: &str, project: &Project) -> std::io::Result<PathBuf> {
        let dir = self.job_dir(job_id);
        fs::create_dir_all(&dir)?;
        let path = self.project_path(job_id);
        let data = serde_json::to_string_pretty(project)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
        fs::write(&path, data)?;
        Ok(path)
    }

    pub fn load(&self, job_id: &str) -> std::io::Result<Project> {
        let path = self.project_path(job_id);
        Self::load_from_path(&path)
    }

    pub fn load_from_path(path: &Path) -> std::io::Result<Project> {
        let raw = fs::read_to_string(path)?;
        serde_json::from_str(&raw)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))
    }
}
