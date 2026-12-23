use anyhow::{Context, Result};
use clap::{Parser, Subcommand};
use editor_core::timeline::{add_caption, add_chapter, add_clip};
use editor_core::{
    lint_project, parse_script, plan_chunks, AspectRatio, ClipKind, Project, ThemePreset,
    VideoProjectStore,
};
use editor_hyperframes::ffmpeg::FfmpegBackend;
use editor_hyperframes::{
    materialize_project_scenes, read_job_status, render_project_resumable,
};
use std::fs;
use std::path::PathBuf;

#[derive(Parser)]
#[command(name = "video-editor", version, about = "Long-form AI video editor worker CLI")]
struct Cli {
    #[arg(long, default_value = "/data/jobs")]
    jobs_dir: PathBuf,

    #[arg(long, default_value = "templates/hyperframes")]
    templates_dir: PathBuf,

    #[command(subcommand)]
    command: Commands,
}

#[derive(Subcommand)]
enum Commands {
    /// Create a starter project directly from a plain-text script (useful for smoke tests)
    Bootstrap {
        #[arg(long)]
        job_id: String,
        #[arg(long)]
        title: String,
        #[arg(long)]
        script_file: PathBuf,
        #[arg(long, default_value = "16:9")]
        aspect: String,
        #[arg(long, default_value = "editorial-dark")]
        theme: String,
    },
    /// Run QA lint checks on an existing job
    Lint {
        #[arg(long)]
        job_id: String,
    },
    /// Generate HyperFrames HTML scene files for all template clips in a job
    BuildScenes {
        #[arg(long)]
        job_id: String,
    },
    /// Plan resumable chunks for a job
    Chunks {
        #[arg(long)]
        job_id: String,
        #[arg(long, default_value_t = 90.0)]
        max_chunk_sec: f64,
    },
    /// Execute resumable chunked render for a job
    Render {
        #[arg(long)]
        job_id: String,
        #[arg(long, default_value_t = 90.0)]
        max_chunk_sec: f64,
    },
    /// Print status.json for a job
    Status {
        #[arg(long)]
        job_id: String,
    },
}

fn main() -> Result<()> {
    let cli = Cli::parse();
    let store = VideoProjectStore::new(&cli.jobs_dir);

    match cli.command {
        Commands::Bootstrap {
            job_id,
            title,
            script_file,
            aspect,
            theme,
        } => {
            let script = fs::read_to_string(&script_file)
                .with_context(|| format!("reading {}", script_file.display()))?;
            let parsed = parse_script(&script, 150.0);
            let mut proj = Project::new(
                title.clone(),
                AspectRatio::parse(&aspect),
                30,
                ThemePreset::parse(&theme),
            );
            proj.script_text = script;

            let mut cursor = 0.0;
            for sec in parsed.sections {
                let dur = sec.estimated_duration_sec.max(4.0);
                add_chapter(&mut proj, sec.heading.clone(), cursor, cursor + dur, None)?;

                let title_dur = dur.min(3.8);
                add_clip(
                    &mut proj,
                    0,
                    ClipKind::TitleCard,
                    cursor,
                    cursor + title_dur,
                    sec.heading.clone(),
                    None,
                    Some("fade".into()),
                    serde_json::json!({
                        "eyebrow": format!("CHAPTER {:02}", sec.index + 1),
                        "title": sec.heading,
                        "subtitle": sec.visual_cues.first().cloned().unwrap_or_default()
                    }),
                )?;

                // Split remaining section duration into varied, paced visual beats (~5-8s each).
                let mut beat_cursor = cursor + title_dur;
                let section_end = cursor + dur;
                let sentences: Vec<String> = sec
                    .body
                    .split('.')
                    .map(|s| s.trim())
                    .filter(|s| !s.is_empty())
                    .map(|s| s.chars().take(120).collect::<String>())
                    .collect();

                let mut beat_idx = 0usize;
                while beat_cursor < section_end - 0.5 {
                    let remaining = section_end - beat_cursor;
                    let beat_dur = if remaining <= 9.0 { remaining } else { 6.5 };
                    let sentence = sentences
                        .get(beat_idx % sentences.len().max(1))
                        .cloned()
                        .unwrap_or_else(|| sec.heading.clone());
                    let cue_lower = sec
                        .visual_cues
                        .get(beat_idx)
                        .map(|c| c.to_lowercase())
                        .unwrap_or_default();

                    if cue_lower.contains("chart") || sentence.contains('%') {
                        add_clip(
                            &mut proj,
                            0,
                            ClipKind::DataChart,
                            beat_cursor,
                            beat_cursor + beat_dur,
                            format!("Chart {}", sec.index + 1),
                            None,
                            None,
                            serde_json::json!({
                                "eyebrow": "BY THE NUMBERS",
                                "title": sec.heading,
                                "unit": "%",
                                "items": [
                                    { "label": "Manual Editing", "value": 35 },
                                    { "label": "Template Macro", "value": 62 },
                                    { "label": "AI HyperFrames", "value": 94 }
                                ]
                            }),
                        )?;
                    } else if cue_lower.contains("lower third") || beat_idx % 3 == 2 {
                        let role_text = sec
                            .visual_cues
                            .get(beat_idx)
                            .cloned()
                            .unwrap_or_else(|| sentence.clone());
                        add_clip(
                            &mut proj,
                            0,
                            ClipKind::LowerThird,
                            beat_cursor,
                            beat_cursor + beat_dur,
                            format!("Lower Third {}", sec.index + 1),
                            None,
                            None,
                            serde_json::json!({
                                "name": sec.heading,
                                "role": role_text
                            }),
                        )?;
                    } else {
                        let words: Vec<String> = sentence
                            .split_whitespace()
                            .filter(|w| w.len() > 5)
                            .take(2)
                            .map(|w| w.trim_matches(|c: char| !c.is_alphanumeric()).to_string())
                            .collect();
                        add_clip(
                            &mut proj,
                            0,
                            ClipKind::KineticQuote,
                            beat_cursor,
                            beat_cursor + beat_dur,
                            format!("Quote {}-{}", sec.index + 1, beat_idx + 1),
                            None,
                            None,
                            serde_json::json!({
                                "eyebrow": format!("CHAPTER {:02}", sec.index + 1),
                                "quote": sentence,
                                "attribution": title,
                                "highlightWords": words
                            }),
                        )?;
                    }

                    let cap_text = sentence.chars().take(78).collect::<String>();
                    if !cap_text.trim().is_empty() {
                        add_caption(
                            &mut proj,
                            beat_cursor + 0.15,
                            (beat_cursor + beat_dur - 0.15).max(beat_cursor + 0.8),
                            cap_text,
                            vec![],
                        )?;
                    }

                    beat_cursor += beat_dur;
                    beat_idx += 1;
                }
                cursor += dur;
            }

            let scenes_dir = store.scenes_dir(&job_id);
            materialize_project_scenes(&mut proj, &cli.templates_dir, &scenes_dir)?;
            let path = store.save(&job_id, &proj)?;
            println!("{}", serde_json::json!({ "ok": true, "project_path": path, "duration_sec": proj.total_duration_sec() }));
        }
        Commands::Lint { job_id } => {
            let proj = store.load(&job_id)?;
            let report = lint_project(&proj, Some(&store.job_dir(&job_id)));
            println!("{}", serde_json::to_string_pretty(&report)?);
            if !report.ok {
                std::process::exit(1);
            }
        }
        Commands::BuildScenes { job_id } => {
            let mut proj = store.load(&job_id)?;
            let outputs = materialize_project_scenes(
                &mut proj,
                &cli.templates_dir,
                &store.scenes_dir(&job_id),
            )?;
            store.save(&job_id, &proj)?;
            println!("{}", serde_json::to_string_pretty(&outputs)?);
        }
        Commands::Chunks {
            job_id,
            max_chunk_sec,
        } => {
            let proj = store.load(&job_id)?;
            let chunks = plan_chunks(&proj, Some(max_chunk_sec));
            println!("{}", serde_json::to_string_pretty(&chunks)?);
        }
        Commands::Render {
            job_id,
            max_chunk_sec,
        } => {
            let proj = store.load(&job_id)?;
            let backend = FfmpegBackend::default();
            let status = render_project_resumable(
                &job_id,
                &proj,
                &store.job_dir(&job_id),
                &backend,
                Some(max_chunk_sec),
            )?;
            println!("{}", serde_json::to_string_pretty(&status)?);
        }
        Commands::Status { job_id } => {
            let status = read_job_status(&store.job_dir(&job_id))?;
            println!("{}", serde_json::to_string_pretty(&status)?);
        }
    }

    Ok(())
}
