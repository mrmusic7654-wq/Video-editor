#!/usr/bin/env bash
set -euo pipefail

# Lists all job statuses under /data/jobs as a JSON array for Android Cloud Sync.
JOBS_DIR="${JOBS_DIR:-/data/jobs}"

python3 - "${JOBS_DIR}" <<'PY'
import json, sys
from pathlib import Path

root = Path(sys.argv[1])
results = []
if root.exists():
    for status_file in sorted(root.glob("*/status.json"), reverse=True):
        try:
            data = json.loads(status_file.read_text(encoding="utf-8"))
            if isinstance(data, dict) and data.get("job_id"):
                results.append(data)
        except Exception:
            continue
print(json.dumps(results))
PY
