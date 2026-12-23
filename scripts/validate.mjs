#!/usr/bin/env node
import fs from "node:fs";
import path from "node:path";

const root = process.cwd();
let errors = 0;

function fail(msg) {
  console.error(`FAIL: ${msg}`);
  errors++;
}

function pass(msg) {
  console.log(`OK:   ${msg}`);
}

function checkJson(relPath, validator) {
  const full = path.join(root, relPath);
  if (!fs.existsSync(full)) return fail(`Missing ${relPath}`);
  try {
    const data = JSON.parse(fs.readFileSync(full, "utf8"));
    if (validator) validator(data, relPath);
    pass(`Valid JSON: ${relPath}`);
  } catch (e) {
    fail(`Invalid JSON in ${relPath}: ${e.message}`);
  }
}

// 1. Validate .agents configs
checkJson(".agents/mcp_config.json", (data, p) => {
  if (!data.mcpServers || !data.mcpServers["video-editor"]) {
    fail(`${p} missing mcpServers.video-editor`);
  } else if (!data.mcpServers["video-editor"].command) {
    fail(`${p} missing command field`);
  }
});
checkJson(".agents/settings.example.json", (data, p) => {
  if (data.modelProvider !== "gemini") {
    fail(`${p} expected modelProvider='gemini'`);
  }
});

// 2. Validate shared Antigravity skills
const skillsDir = path.join(root, ".agents/skills");
if (!fs.existsSync(skillsDir)) {
  fail("Missing .agents/skills directory");
} else {
  const skills = fs.readdirSync(skillsDir).filter((d) =>
    fs.statSync(path.join(skillsDir, d)).isDirectory()
  );
  if (skills.length < 5) fail(`Expected >= 5 skills, found ${skills.length}`);
  for (const skill of skills) {
    const mdPath = path.join(skillsDir, skill, "SKILL.md");
    if (!fs.existsSync(mdPath)) {
      fail(`Missing SKILL.md for skill '${skill}'`);
      continue;
    }
    const content = fs.readFileSync(mdPath, "utf8");
    if (!content.startsWith("---\n") || !content.includes("name:") || !content.includes("description:")) {
      fail(`Skill '${skill}' SKILL.md missing YAML frontmatter (name/description)`);
    } else {
      pass(`Skill valid: ${skill}`);
    }
  }
}

// 3. Validate HyperFrames runtime + templates
const tplDir = path.join(root, "templates/hyperframes");
const runtimePath = path.join(tplDir, "runtime.js");
if (!fs.existsSync(runtimePath)) {
  fail("Missing templates/hyperframes/runtime.js");
} else {
  const rt = fs.readFileSync(runtimePath, "utf8");
  for (const token of ["window.__hf", "seek:", "configure:", "ready:"]) {
    if (!rt.includes(token)) fail(`runtime.js missing '${token}'`);
  }
  for (const banned of ["setTimeout(", "setInterval(", "Date.now("]) {
    if (rt.includes(banned)) fail(`runtime.js contains banned timer '${banned}'`);
  }
  pass("HyperFrames runtime.js contract valid");
}

const templates = fs.readdirSync(tplDir).filter((f) => f.endsWith(".html"));
if (templates.length < 5) fail(`Expected >= 5 HTML templates, found ${templates.length}`);
for (const tpl of templates) {
  const html = fs.readFileSync(path.join(tplDir, tpl), "utf8");
  if (!html.includes("/*HF_DATA*/") || !html.includes("/*END_HF_DATA*/")) {
    fail(`Template ${tpl} missing /*HF_DATA*/.../*END_HF_DATA*/ markers`);
    continue;
  }
  if (!html.includes("window.__hf.configure")) {
    fail(`Template ${tpl} does not call window.__hf.configure`);
    continue;
  }
  for (const banned of ["setTimeout(", "setInterval(", "Date.now("]) {
    if (html.includes(banned)) fail(`Template ${tpl} uses banned wall-clock call '${banned}'`);
  }
  const m = html.match(/\/\*HF_DATA\*\/([\s\S]*?)\/\*END_HF_DATA\*\//);
  if (m) {
    try {
      JSON.parse(m[1]);
      pass(`Template valid: ${tpl}`);
    } catch (e) {
      fail(`Template ${tpl} has invalid default HF_DATA JSON: ${e.message}`);
    }
  }
}

// 4. Verify Cargo workspace crates exist
const expectedCrates = ["editor-core", "editor-hyperframes", "editor-mcp", "editor-cli"];
for (const c of expectedCrates) {
  const cargoPath = path.join(root, "crates", c, "Cargo.toml");
  if (!fs.existsSync(cargoPath)) {
    fail(`Missing crate Cargo.toml: ${c}`);
  } else {
    pass(`Crate present: ${c}`);
  }
}

// 5. Verify Android core files exist
const androidFiles = [
  "android/settings.gradle.kts",
  "android/build.gradle.kts",
  "android/app/build.gradle.kts",
  "android/app/src/main/AndroidManifest.xml",
  "android/app/src/main/java/com/videoeditor/ai/MainActivity.kt",
  "android/app/src/main/java/com/videoeditor/ai/data/InstaBoxClient.kt",
  "android/app/src/main/java/com/videoeditor/ai/domain/JobController.kt"
];
for (const f of androidFiles) {
  if (!fs.existsSync(path.join(root, f))) fail(`Missing Android file: ${f}`);
}
pass("Android app scaffold present");

if (errors > 0) {
  console.error(`\nValidation failed with ${errors} error(s).`);
  process.exit(1);
}
console.log("\nAll validations passed!");
