pub mod chunker;
pub mod linter;
pub mod project;
pub mod script;
pub mod timeline;

pub use chunker::{plan_chunks, RenderChunk};
pub use linter::{lint_project, LintIssue, LintReport, LintSeverity};
pub use project::{
    AspectRatio, AudioTrack, AudioTrackRole, CaptionCue, Chapter, Clip, ClipKind,
    Project, Resolution, SilenceTrimRule, ThemePreset, VideoProjectStore,
};
pub use script::{parse_script, ParsedScript, ScriptSection};
pub use timeline::TimelineError;
