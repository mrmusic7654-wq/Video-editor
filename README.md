# Video-editor

A GitHub Actions video-editing starter for the hosted Ubuntu runner. It uses FFmpeg for rendering and (optionally) Gemini to turn an edit brief into a constrained, validated edit plan. It does **not** run Antigravity: there is no verified Antigravity CLI or documented Instabox API configuration in this repository yet.

## Run it

1. Add `GEMINI_API` as a repository Actions secret. Never put API keys in workflow inputs or commit them.
2. Open **Actions → Edit video → Run workflow**.
3. Supply a direct, publicly downloadable video URL, an edit brief, and optionally the Gemini model name (default `gemini-2.5-flash`).
4. Download the rendered MP4 from the run's `edited-video` artifact.

The workflow uses a GitHub-hosted Ubuntu runner, installs FFmpeg, limits downloads to 1 GiB, and retains output for seven days. Input URLs should point to media you have permission to edit. Avoid URLs containing private credentials or signed query strings: workflow inputs may be visible to repository collaborators.

## Supported edit brief

The model returns a small set of safe, composable instructions: trim start/end, output width, brightness, contrast, saturation, and audio volume. Invalid or unsupported model output falls back to a neutral transcode. The model does not upload source footage. Do not use this workflow for sensitive footage unless the third-party Gemini processing is acceptable.

## Run Antigravity on InstaBox

The **Run Antigravity on InstaBox** workflow creates a temporary InstaBox Linux machine, installs the Antigravity CLI (`agy`), configures Gemini API-key mode, and runs the supplied prompt. It uses the repository Actions secrets `INSTABOX` and `GEMINI_API`; neither key is printed. The selected machine is removed when the command completes or times out. Start it under **Actions → Run Antigravity on InstaBox → Run workflow**. The free InstaBox plan limits available templates and machine capacity; `omarchy` and `agent-browser` are offered as choices, but InstaBox may refuse a create if the workspace quota is already used.

The CLI runs non-interactively (`agy -p`) on a Linux machine. This does not itself attach an interactive desktop session or copy generated files back to the repository. The earlier **Edit video** workflow renders and returns an MP4 artifact using FFmpeg.
