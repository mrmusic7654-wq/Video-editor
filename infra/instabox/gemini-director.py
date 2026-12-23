#!/usr/bin/env python3
"""Real Gemini Function-Calling Director Agent powered by ALL .agents/skills/
and the real Rust `video-editor-mcp` stdio server (zero external Python packages).

Used automatically when `EDITOR_ENGINE=gemini-direct` OR when headless `agy`
fails auth/permissions on InstaBox, so jobs still get genuine AI editing with
all 18 skills and 16 real MCP tools.
"""

import json
import os
import subprocess
import sys
import urllib.error
import urllib.request
from pathlib import Path


GEMINI_MODEL = os.environ.get("GEMINI_MODEL", "gemini-2.5-flash")
API_BASE = "https://generativelanguage.googleapis.com/v1beta/models"


def load_skills(skills_dir: Path) -> tuple[list[str], str]:
    names = []
    chunks = []
    if not skills_dir.exists():
        return names, ""
    for skill_md in sorted(skills_dir.glob("*/SKILL.md")):
        name = skill_md.parent.name
        names.append(name)
        text = skill_md.read_text(encoding="utf-8", errors="replace").strip()
        # Keep each skill concise to stay comfortably within token budgets
        chunks.append(f"### SKILL: {name}\n{text[:1800]}")
    return names, "\n\n".join(chunks)


def sanitize_schema(schema: dict) -> dict:
    """Convert JSON Schema subset into Gemini-compatible schema."""
    if not isinstance(schema, dict):
        return {"type": "OBJECT"}
    out = {}
    t = schema.get("type")
    if isinstance(t, str):
        out["type"] = t.upper()
    if "description" in schema:
        out["description"] = str(schema["description"])
    if "enum" in schema and isinstance(schema["enum"], list):
        out["enum"] = [str(x) for x in schema["enum"]]
    if "properties" in schema and isinstance(schema["properties"], dict):
        out["properties"] = {k: sanitize_schema(v) for k, v in schema["properties"].items()}
    if "items" in schema and isinstance(schema["items"], dict):
        out["items"] = sanitize_schema(schema["items"])
    if "required" in schema and isinstance(schema["required"], list):
        out["required"] = [str(x) for x in schema["required"]]
    return out


class McpClient:
    def __init__(self, binary: str, jobs_dir: str, templates_dir: str):
        env = os.environ.copy()
        env["VIDEO_EDITOR_JOBS_DIR"] = jobs_dir
        env["VIDEO_EDITOR_TEMPLATES_DIR"] = templates_dir
        self.proc = subprocess.Popen(
            [binary],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=subprocess.PIPE,
            text=True,
            env=env,
            bufsize=1,
        )
        self._id = 0

    def rpc(self, method: str, params: dict | None = None) -> dict:
        self._id += 1
        req = {"jsonrpc": "2.0", "id": self._id, "method": method, "params": params or {}}
        assert self.proc.stdin and self.proc.stdout
        self.proc.stdin.write(json.dumps(req) + "\n")
        self.proc.stdin.flush()
        line = self.proc.stdout.readline()
        if not line:
            err = self.proc.stderr.read() if self.proc.stderr else ""
            raise RuntimeError(f"MCP server closed unexpectedly: {err}")
        return json.loads(line)

    def initialize(self) -> None:
        self.rpc(
            "initialize",
            {
                "protocolVersion": "2024-11-05",
                "capabilities": {},
                "clientInfo": {"name": "gemini-director", "version": "0.1.0"},
            },
        )

    def list_tools(self) -> list[dict]:
        resp = self.rpc("tools/list", {})
        return resp.get("result", {}).get("tools", [])

    def call_tool(self, name: str, arguments: dict) -> dict:
        resp = self.rpc("tools/call", {"name": name, "arguments": arguments})
        content = resp.get("result", {}).get("content", [])
        text = content[0].get("text", "") if content else ""
        is_error = bool(resp.get("result", {}).get("isError", False))
        return {"isError": is_error, "text": text[:6000]}

    def close(self) -> None:
        try:
            self.proc.terminate()
            self.proc.wait(timeout=3)
        except Exception:
            self.proc.kill()


def gemini_request(api_key: str, model: str, payload: dict) -> dict:
    url = f"{API_BASE}/{model}:generateContent?key={api_key}"
    data = json.dumps(payload).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=data,
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=120) as resp:
            return json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as e:
        body = e.read().decode("utf-8", errors="replace")
        raise RuntimeError(f"Gemini API HTTP {e.code}: {body[:600]}")


def main() -> int:
    if len(sys.argv) < 5:
        print("Usage: gemini-director.py <job_id> <title> <aspect> <theme> [video_type]", file=sys.stderr)
        return 2

    job_id, title, aspect, theme = sys.argv[1:5]
    video_type = sys.argv[5] if len(sys.argv) > 5 else "documentary"
    api_key = os.environ.get("GEMINI_API_KEY", "").strip()
    if not api_key:
        print("ERROR: GEMINI_API_KEY is not set", file=sys.stderr)
        return 3

    work_dir = Path(os.environ.get("WORK_DIR", "/data/video-editor"))
    jobs_dir = Path(os.environ.get("JOBS_DIR", "/data/jobs"))
    templates_dir = work_dir / "templates" / "hyperframes"
    script_file = jobs_dir / job_id / "script.txt"
    if not script_file.exists():
        print(f"ERROR: Missing script file {script_file}", file=sys.stderr)
        return 2

    script_text = script_file.read_text(encoding="utf-8", errors="replace")
    skills_list, skills_prompt = load_skills(work_dir / ".agents" / "skills")
    agents_md = (work_dir / "AGENTS.md").read_text(encoding="utf-8") if (work_dir / "AGENTS.md").exists() else ""

    mcp = McpClient("video-editor-mcp", str(jobs_dir), str(templates_dir))
    trace = []
    try:
        mcp.initialize()
        mcp_tools = mcp.list_tools()
        # Exclude render_project so run-job.sh handles detached chunk rendering & status updates
        allowed_tools = [t for t in mcp_tools if t.get("name") != "render_project"]
        declarations = [
            {
                "name": t["name"],
                "description": t.get("description", ""),
                "parameters": sanitize_schema(t.get("inputSchema", {})),
            }
            for t in allowed_tools
        ]

        system_text = (
            f"You are the Lead Video Director & Editor.\n"
            f"Follow these workspace rules:\n{agents_md[:2500]}\n\n"
            f"Apply ALL relevant skills below ({len(skills_list)} loaded):\n{skills_prompt}\n\n"
            f"IMPORTANT:\n"
            f"- Available HyperFrames clip kinds: title-card, kinetic-quote, lower-third, data-chart, comparison-split, stat-callout, chapter-roadmap, broll-kenburns.\n"
            f"- Mix clip kinds dynamically (never repeat the same layout 3 times in a row).\n"
            f"- Always supply realistic params JSON matching each template (e.g. title/subtitle/eyebrow, quote/highlightWords, name/role, items[], leftPoints/rightPoints, value/suffix/label, steps[]).\n"
            f"- Call generate_scene with no clip_id after adding clips so every scene gets HTML.\n"
            f"- Call lint_project and fix any errors until error_count == 0.\n"
            f"- Do NOT call render_project; finish once project.json is linted and ready."
        )

        contents = [
            {
                "role": "user",
                "parts": [
                    {
                        "text": (
                            f"Edit video job '{job_id}'\n"
                            f"Title: {title}\n"
                            f"Video Type: {video_type}\n"
                            f"Aspect Ratio: {aspect}\n"
                            f"Theme: {theme}\n\n"
                            f"Script:\n{script_text}"
                        )
                    }
                ],
            }
        ]

        for turn in range(18):
            payload = {
                "systemInstruction": {"parts": [{"text": system_text}]},
                "contents": contents,
                "tools": [{"functionDeclarations": declarations}],
                "generationConfig": {"temperature": 0.4},
            }
            resp = gemini_request(api_key, GEMINI_MODEL, payload)
            candidates = resp.get("candidates", [])
            if not candidates:
                raise RuntimeError(f"Gemini returned no candidates: {json.dumps(resp)[:400]}")
            model_content = candidates[0].get("content", {})
            parts = model_content.get("parts", [])
            contents.append({"role": "model", "parts": parts})

            fn_calls = [p["functionCall"] for p in parts if "functionCall" in p]
            if not fn_calls:
                final_text = "\n".join(p.get("text", "") for p in parts if "text" in p).strip()
                trace.append({"turn": turn + 1, "final": final_text[:1000]})
                break

            fn_responses = []
            for call in fn_calls:
                name = call["name"]
                args = call.get("args", {}) or {}
                result = mcp.call_tool(name, args)
                trace.append({"turn": turn + 1, "tool": name, "isError": result["isError"]})
                fn_responses.append(
                    {
                        "functionResponse": {
                            "name": name,
                            "response": result,
                        }
                    }
                )
            contents.append({"role": "user", "parts": fn_responses})

        trace_path = jobs_dir / job_id / "gemini-director.json"
        trace_path.write_text(
            json.dumps({"model": GEMINI_MODEL, "skills_loaded": skills_list, "trace": trace}, indent=2),
            encoding="utf-8",
        )
        project_path = jobs_dir / job_id / "project.json"
        if not project_path.exists():
            print("ERROR: gemini-director finished without creating project.json", file=sys.stderr)
            return 1
        print(json.dumps({"ok": True, "model": GEMINI_MODEL, "skills": len(skills_list), "steps": len(trace)}))
        return 0
    finally:
        mcp.close()


if __name__ == "__main__":
    raise SystemExit(main())
