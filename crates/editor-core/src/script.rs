use regex::Regex;
use serde::{Deserialize, Serialize};

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ScriptSection {
    pub index: usize,
    pub heading: String,
    pub body: String,
    pub word_count: usize,
    pub start_sec: f64,
    pub estimated_duration_sec: f64,
    pub visual_cues: Vec<String>,
}

#[derive(Debug, Clone, Serialize, Deserialize)]
pub struct ParsedScript {
    pub total_words: usize,
    pub words_per_minute: f64,
    pub estimated_total_sec: f64,
    pub sections: Vec<ScriptSection>,
}

pub fn parse_script(raw: &str, words_per_minute: f64) -> ParsedScript {
    let wpm = words_per_minute.clamp(90.0, 240.0);
    let heading_re = Regex::new(r"^(#{1,3}\s+|CHAPTER\s+\d+[:\-\s]*)(.+)$").unwrap();
    let cue_re = Regex::new(r"\[([^\]]+)\]").unwrap();

    let mut sections: Vec<(String, Vec<String>)> = Vec::new();
    let mut current_heading = "Hook & Intro".to_string();
    let mut current_lines: Vec<String> = Vec::new();

    for line in raw.lines() {
        let trimmed = line.trim();
        if let Some(caps) = heading_re.captures(trimmed) {
            if !current_lines.is_empty() {
                sections.push((current_heading.clone(), std::mem::take(&mut current_lines)));
            }
            current_heading = caps[2].trim().to_string();
        } else if !trimmed.is_empty() {
            current_lines.push(trimmed.to_string());
        }
    }
    if !current_lines.is_empty() || sections.is_empty() {
        sections.push((current_heading, current_lines));
    }

    let mut cursor = 0.0_f64;
    let mut total_words = 0_usize;
    let mut parsed_sections = Vec::new();

    for (idx, (heading, lines)) in sections.into_iter().enumerate() {
        let body = lines.join(" ");
        let visual_cues: Vec<String> = cue_re
            .captures_iter(&body)
            .map(|c| c[1].trim().to_string())
            .collect();
        let spoken_only = cue_re.replace_all(&body, " ");
        let word_count = spoken_only
            .split_whitespace()
            .filter(|w| !w.is_empty())
            .count();
        let dur = ((word_count as f64) / wpm * 60.0).max(if idx == 0 { 4.0 } else { 3.0 });

        parsed_sections.push(ScriptSection {
            index: idx,
            heading,
            body,
            word_count,
            start_sec: (cursor * 100.0).round() / 100.0,
            estimated_duration_sec: (dur * 100.0).round() / 100.0,
            visual_cues,
        });
        cursor += dur;
        total_words += word_count;
    }

    ParsedScript {
        total_words,
        words_per_minute: wpm,
        estimated_total_sec: (cursor * 100.0).round() / 100.0,
        sections: parsed_sections,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn parses_headings_and_visual_cues() {
        let script = "# Opening Hook\nWelcome to the future [SHOW: title card].\n\n# Chapter Two\nLet us break down the architecture [B-ROLL: server rack] step by step.";
        let parsed = parse_script(script, 150.0);
        assert_eq!(parsed.sections.len(), 2);
        assert_eq!(parsed.sections[0].visual_cues, vec!["SHOW: title card"]);
        assert_eq!(parsed.sections[1].visual_cues, vec!["B-ROLL: server rack"]);
        assert!(parsed.estimated_total_sec > 0.0);
    }
}
