"""
Sprint 32 — Backend Maven Dependency Vulnerability Scanner (OSV.dev).
Parses resolved dependencies from `mvnw dependency:list` and queries OSV.dev batch API.
"""
import json
import re
import sys
import urllib.request
from pathlib import Path

DEPS_FILE = Path(sys.argv[1]) if len(sys.argv) > 1 else Path("backend/target/deps.txt")
if not DEPS_FILE.exists():
    raise SystemExit(f"Dependency list not found: {DEPS_FILE}")

pattern = re.compile(r"^\s*([a-zA-Z0-9_.-]+):([a-zA-Z0-9_.-]+):jar:([a-zA-Z0-9_.-]+):")
packages = []
seen = set()
for line in DEPS_FILE.read_text(encoding="utf-8", errors="ignore").splitlines():
    m = pattern.match(line)
    if m:
        g, a, v = m.group(1), m.group(2), m.group(3)
        key = (f"{g}:{a}", v)
        if key not in seen:
            seen.add(key)
            packages.append(key)

findings = []
BATCH_SIZE = 100
for i in range(0, len(packages), BATCH_SIZE):
    batch = packages[i : i + BATCH_SIZE]
    queries = [{"package": {"name": name, "ecosystem": "Maven"}, "version": ver} for name, ver in batch]
    req = urllib.request.Request(
        "https://api.osv.dev/v1/querybatch",
        data=json.dumps({"queries": queries}).encode("utf-8"),
        headers={"Content-Type": "application/json"},
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        data = json.loads(resp.read().decode("utf-8"))
    for (name, ver), res in zip(batch, data.get("results", [])):
        for vuln in res.get("vulns", []):
            vid = vuln.get("id", "UNKNOWN")
            # Fetch summary/severity if needed
            findings.append({"package": name, "version": ver, "id": vid})

# Fetch details for each finding (max 50)
detailed = []
for f in findings[:50]:
    try:
        with urllib.request.urlopen(f"https://api.osv.dev/v1/vulns/{f['id']}", timeout=15) as r:
            v = json.loads(r.read().decode("utf-8"))
        sev = (v.get("database_specific") or {}).get("severity", "UNKNOWN")
        aliases = v.get("aliases", [])
        summary = v.get("summary", "")
        fixed_versions = []
        for aff in v.get("affected", []):
            for rng in aff.get("ranges", []):
                for ev in rng.get("events", []):
                    if "fixed" in ev:
                        fixed_versions.append(ev["fixed"])
        detailed.append({
            "package": f["package"],
            "version": f["version"],
            "id": f["id"],
            "aliases": aliases,
            "severity": sev,
            "summary": summary,
            "fixed": fixed_versions[:3],
        })
    except Exception:
        detailed.append(f)

print(json.dumps({"scanned_packages": len(packages), "vulnerabilities_found": len(detailed), "findings": detailed}, indent=2))
