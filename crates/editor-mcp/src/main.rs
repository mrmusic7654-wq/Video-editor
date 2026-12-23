mod protocol;
mod tools;

use editor_core::VideoProjectStore;
use protocol::{JsonRpcRequest, JsonRpcResponse};
use serde_json::{json, Value};
use std::env;
use std::io::{self, BufRead, Write};
use std::path::PathBuf;
use tools::{call_tool, list_tools, ToolContext};

fn handle_request(ctx: &ToolContext, req: JsonRpcRequest) -> Option<JsonRpcResponse> {
    // Notifications have no id and expect no response.
    let id = req.id?;

    match req.method.as_str() {
        "initialize" => Some(JsonRpcResponse::ok(
            id,
            json!({
                "protocolVersion": "2024-11-05",
                "capabilities": {
                    "tools": {}
                },
                "serverInfo": {
                    "name": "video-editor-mcp",
                    "version": env!("CARGO_PKG_VERSION")
                }
            }),
        )),
        "ping" => Some(JsonRpcResponse::ok(id, json!({}))),
        "tools/list" => Some(JsonRpcResponse::ok(id, list_tools())),
        "tools/call" => {
            let name = req
                .params
                .get("name")
                .and_then(|v| v.as_str())
                .unwrap_or_default();
            let args = req
                .params
                .get("arguments")
                .cloned()
                .unwrap_or_else(|| Value::Object(serde_json::Map::new()));

            match call_tool(ctx, name, &args) {
                Ok(result) => {
                    let pretty = serde_json::to_string_pretty(&result).unwrap_or_default();
                    Some(JsonRpcResponse::ok(
                        id,
                        json!({
                            "content": [{ "type": "text", "text": pretty }],
                            "isError": false
                        }),
                    ))
                }
                Err(err_msg) => Some(JsonRpcResponse::ok(
                    id,
                    json!({
                        "content": [{ "type": "text", "text": err_msg }],
                        "isError": true
                    }),
                )),
            }
        }
        other => Some(JsonRpcResponse::err(
            id,
            -32601,
            format!("Method not found: {}", other),
        )),
    }
}

fn main() -> anyhow::Result<()> {
    let jobs_dir = env::var("VIDEO_EDITOR_JOBS_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| PathBuf::from("/data/jobs"));
    let templates_dir = env::var("VIDEO_EDITOR_TEMPLATES_DIR")
        .map(PathBuf::from)
        .unwrap_or_else(|_| PathBuf::from("templates/hyperframes"));

    let ctx = ToolContext {
        store: VideoProjectStore::new(jobs_dir),
        templates_dir,
    };

    let stdin = io::stdin();
    let stdout = io::stdout();
    let mut out = io::BufWriter::new(stdout.lock());

    for line in stdin.lock().lines() {
        let line = match line {
            Ok(l) => l,
            Err(_) => break,
        };
        let trimmed = line.trim();
        if trimmed.is_empty() {
            continue;
        }
        let req: JsonRpcRequest = match serde_json::from_str(trimmed) {
            Ok(r) => r,
            Err(e) => {
                let err = JsonRpcResponse::err(Value::Null, -32700, format!("Parse error: {}", e));
                writeln!(out, "{}", serde_json::to_string(&err)?)?;
                out.flush()?;
                continue;
            }
        };
        if let Some(resp) = handle_request(&ctx, req) {
            writeln!(out, "{}", serde_json::to_string(&resp)?)?;
            out.flush()?;
        }
    }
    Ok(())
}
