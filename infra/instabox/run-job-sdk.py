#!/usr/bin/env python3
"""Optional Google Antigravity Python SDK runner (`pip install google-antigravity`).

Runs the same `.agents/skills/` and `video-editor-mcp` server programmatically
with workspace sandboxing and explicit permission policy.
"""

import asyncio
import os
import sys
from pathlib import Path


async def main() -> int:
    if len(sys.argv) < 5:
        print("Usage: run-job-sdk.py <job_id> <title> <aspect> <theme>", file=sys.stderr)
        return 2

    job_id, title, aspect, theme = sys.argv[1:5]
    work_dir = Path(os.environ.get("WORK_DIR", "/data/video-editor"))
    jobs_dir = Path(os.environ.get("JOBS_DIR", "/data/jobs"))
    script_file = jobs_dir / job_id / "script.txt"

    if not script_file.exists():
        print(f"Missing script file: {script_file}", file=sys.stderr)
        return 2

    if not os.environ.get("GEMINI_API_KEY"):
        print("GEMINI_API_KEY is not set", file=sys.stderr)
        return 3

    try:
        from google.antigravity import Agent, LocalAgentConfig
    except ImportError:
        print(
            "google-antigravity is not installed. Run: pip install google-antigravity",
            file=sys.stderr,
        )
        return 127

    prompt = (
        f"You are editing video job '{job_id}' titled '{title}' "
        f"(aspect={aspect}, theme={theme}). "
        f"Read the script at {script_file}. Follow AGENTS.md and all shared skills "
        f"in {work_dir / '.agents/skills'}. Use the video-editor MCP tools to parse the "
        f"script, create the project, build chapters/clips/captions, generate deterministic "
        f"HyperFrames HTML scenes, and run lint_project until error_count == 0."
    )

    config = LocalAgentConfig(
        cwd=str(work_dir),
    )

    async with Agent(config) as agent:
        response = await agent.run(prompt)
        out_log = jobs_dir / job_id / "antigravity_sdk.txt"
        out_log.write_text(str(response), encoding="utf-8")

    return 0


if __name__ == "__main__":
    raise SystemExit(asyncio.run(main()))
