"""
Sprint 32 — Local Git-History & Working-Tree Secret Scanner.
Scans all commits in `git log --all -p` and tracked working-tree files for high-confidence secret patterns.
NEVER prints matched secret values; reports only commit/file/line/pattern.
"""
import json
import re
import subprocess
from pathlib import Path

PATTERNS = [
    ("RAZORPAY_LIVE_KEY", re.compile(r"rzp_live_[A-Za-z0-9]{10,}")),
    ("STRIPE_OR_API_LIVE", re.compile(r"sk_live_[A-Za-z0-9]{10,}")),
    ("AWS_ACCESS_KEY", re.compile(r"AKIA[0-9A-Z]{16}")),
    ("GITHUB_PAT", re.compile(r"ghp_[A-Za-z0-9]{20,}")),
    ("PRIVATE_KEY_HEADER", re.compile(r"-----BEGIN (RSA |EC |OPENSSH |DSA )?PRIVATE KEY-----")),
]

# Scan Git History
proc = subprocess.run(
    ["git", "log", "--all", "--no-color", "-p"],
    capture_output=True,
    text=True,
    encoding="utf-8",
    errors="ignore",
)
history_scanned = proc.returncode == 0
history_findings = []
current_commit = "unknown"
current_file = "unknown"

if history_scanned:
    for line in proc.stdout.splitlines():
        if line.startswith("commit "):
            current_commit = line.split()[1][:12]
        elif line.startswith("+++ b/"):
            current_file = line[6:]
        elif line.startswith("+") and not line.startswith("+++"):
            for pname, pat in PATTERNS:
                if pat.search(line):
                    history_findings.append({"commit": current_commit, "file": current_file, "pattern": pname})

# Scan Working Tree (tracked + untracked excluding node_modules/target/.git)
wt_findings = []
for p in Path(".").rglob("*"):
    if not p.is_file():
        continue
    s = str(p).replace("\\", "/")
    if any(skip in s for skip in ("/.git/", "node_modules/", "/target/", "/dist/", ".jar", ".png", ".jpg", ".pdf")):
        continue
    try:
        text = p.read_text(encoding="utf-8", errors="ignore")
    except Exception:
        continue
    for idx, line in enumerate(text.splitlines(), 1):
        for pname, pat in PATTERNS:
            if pat.search(line):
                wt_findings.append({"file": s, "line": idx, "pattern": pname})

print(json.dumps({
    "git_history_scanned": history_scanned,
    "history_findings_count": len(history_findings),
    "history_findings": history_findings,
    "working_tree_findings_count": len(wt_findings),
    "working_tree_findings": wt_findings,
}, indent=2))
