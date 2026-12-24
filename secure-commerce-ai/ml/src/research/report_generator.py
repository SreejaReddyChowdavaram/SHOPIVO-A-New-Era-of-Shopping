"""
SHOPIVO Sprint 8 — Reproducible Research Report & 12-Artifact Bundle Generator.
Writes all 12 privacy-safe Sprint 8 artifacts and computes SHA-256 checksum_manifest.json.
Never overwrites immutable existing run directories.
"""

import hashlib
import json
from pathlib import Path
from typing import Any, Dict, List

import pandas as pd


def _sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        for chunk in iter(lambda: f.read(8192), b""):
            h.update(chunk)
    return h.hexdigest()


def _build_markdown_report(report: Dict[str, Any]) -> str:
    elig = report.get("eligibility", {})
    stats = elig.get("stats", {})
    rule_m = report.get("rule_engine_metrics", {})
    best = report.get("best_model_summary") or {}
    best_m = best.get("metrics") or {}
    concl = report.get("conclusion", {})
    stab = report.get("stability", {})
    err = report.get("error_analysis", {})
    lims = elig.get("limitations", [])

    lines: List[str] = [
        f"# SHOPIVO Sprint 8 — Fraud Detection Evaluation & Research Report ({report.get('run_id')})",
        "",
        "> **OFFLINE EVALUATION | RESEARCH ONLY | ADVISORY | NOT ACTIVE**",
        "",
        "## 1. Executive Summary",
        f"- **Dataset Origin**: `{elig.get('data_origin', 'UNKNOWN')}` (Version: `{elig.get('dataset_version', 'unknown')}`)",
        f"- **Dataset Eligibility**: `{elig.get('eligibility_status', 'NOT_ELIGIBLE')}`",
        f"- **Evaluation Status**: `{report.get('evaluation_status', 'UNKNOWN')}`",
        f"- **Research Conclusion**: **{concl.get('answer', 'INCONCLUSIVE — insufficient evidence')}**",
        f"- **Rationale**: {concl.get('rationale', '')}",
        "",
        "## 2. Dataset",
        f"- **Checksum (SHA-256)**: `{elig.get('dataset_checksum', 'N/A')}`",
        f"- **Total Rows**: {stats.get('total_rows', 0)} | **Eligible Rows**: {stats.get('eligible_rows', 0)}",
        f"- **Fraud Count**: {stats.get('fraud_count', 0)} | **Legitimate Count**: {stats.get('legitimate_count', 0)}",
        f"- **Label Coverage**: {stats.get('label_coverage_pct', 0.0)}%",
        f"- **Technical / Statistical / Operational Readiness**: `{elig.get('technical_readiness')}` / `{elig.get('statistical_readiness')}` / `{elig.get('operational_readiness')}`",
        "",
        "## 3. Methodology & Leakage Prevention",
        f"- **Feature Schema / Manifest**: `{report.get('methodology', {}).get('feature_schema_version')}` / `{report.get('methodology', {}).get('manifest_version')}`",
        f"- **Split Strategy**: `{report.get('methodology', {}).get('split_strategy')}` (Seed: `{report.get('methodology', {}).get('random_seed')}`)",
        f"- **Excluded Leakage Columns**: `{', '.join(report.get('methodology', {}).get('excluded_leakage_columns', []))}`",
        "",
        "## 4. Results — Rule Engine vs ML Models",
        f"- **Rule Engine (`rule_risk_score >= 50`)**: Precision={rule_m.get('precision')}, Recall={rule_m.get('recall')}, F1={rule_m.get('f1')}, FPR={rule_m.get('false_positive_rate')}",
        f"- **Best ML Model (`{best.get('algorithm', 'N/A')}`)**: Precision={best_m.get('precision')}, Recall={best_m.get('recall')}, F1={best_m.get('f1')}, PR-AUC={best_m.get('pr_auc')}, ROC-AUC={best_m.get('roc_auc')}",
        "",
        "### Model Comparison Table",
        "| Algorithm | Status | Precision | Recall | F1 | PR-AUC | ROC-AUC | Brier |",
        "| --- | --- | --- | --- | --- | --- | --- | --- |",
    ]
    for row in report.get("model_comparisons", []):
        m = row.get("metrics") or {}
        lines.append(
            f"| {row.get('algorithm')} | {row.get('status')} | {m.get('precision', 'N/A')} | "
            f"{m.get('recall', 'N/A')} | {m.get('f1', 'N/A')} | {m.get('pr_auc', 'N/A')} | "
            f"{m.get('roc_auc', 'N/A')} | {m.get('brier_score', 'N/A')} |"
        )

    lines.extend([
        "",
        "## 5. Error Analysis & Stability",
        f"- **ML Outcome Counts**: {err.get('ml_counts', {})}",
        f"- **Disagreement Segments**: {err.get('disagreement_analysis', {})}",
        f"- **Stability (`{stab.get('algorithm_tested', 'N/A')}`)**: F1 mean={stab.get('f1_mean')}, F1 std={stab.get('f1_std')} (Exploratory: `{stab.get('exploratory_only')}`)",
        "",
        "## 6. Explainability & Limitations",
        "- Feature importances and aggregate error differences reflect statistical correlation only, not causality.",
    ])
    for lim in lims:
        lines.append(f"- {lim}")

    lines.extend([
        "",
        "## 7. Conclusion",
        f"**{concl.get('answer', 'INCONCLUSIVE — insufficient evidence')}** — {concl.get('rationale', '')}",
        "",
    ])
    return "\n".join(lines)


def write_sprint8_artifacts(report: Dict[str, Any], output_root: str = "reports/sprint8") -> Path:
    run_id = report["run_id"]
    out_dir = Path(output_root) / run_id
    if out_dir.exists():
        raise FileExistsError(f"Artifact directory already exists (immutable): {out_dir}")
    out_dir.mkdir(parents=True, exist_ok=False)

    # 1. fraud_evaluation_report.json
    (out_dir / "fraud_evaluation_report.json").write_text(
        json.dumps(report, indent=2, default=str), encoding="utf-8"
    )
    # 2. fraud_evaluation_report.md
    (out_dir / "fraud_evaluation_report.md").write_text(
        _build_markdown_report(report), encoding="utf-8"
    )

    # 3. model_comparison.csv
    comp_rows = []
    for r in report.get("model_comparisons", []):
        m = r.get("metrics") or {}
        b = r.get("benchmark") or {}
        comp_rows.append({
            "algorithm": r.get("algorithm"),
            "status": r.get("status"),
            "reason": r.get("reason", ""),
            "sample_size": m.get("sample_size"),
            "accuracy": m.get("accuracy"),
            "balanced_accuracy": m.get("balanced_accuracy"),
            "precision": m.get("precision"),
            "recall": m.get("recall"),
            "f1": m.get("f1"),
            "specificity": m.get("specificity"),
            "fpr": m.get("false_positive_rate"),
            "fnr": m.get("false_negative_rate"),
            "roc_auc": m.get("roc_auc"),
            "pr_auc": m.get("pr_auc"),
            "brier_score": m.get("brier_score"),
            "log_loss": m.get("log_loss"),
            "p95_latency_ms": b.get("p95_latency_ms"),
        })
    pd.DataFrame(comp_rows).to_csv(out_dir / "model_comparison.csv", index=False)

    # 4. rule_engine_comparison.csv
    rule_m = report.get("rule_engine_metrics") or {}
    best_m = (report.get("best_model_summary") or {}).get("metrics") or {}
    pd.DataFrame([
        {"comparator": "rule_engine", **{k: rule_m.get(k) for k in ("sample_size", "accuracy", "balanced_accuracy", "precision", "recall", "f1", "specificity", "false_positive_rate", "false_negative_rate")}},
        {"comparator": (report.get("best_model_summary") or {}).get("algorithm", "best_ml"), **{k: best_m.get(k) for k in ("sample_size", "accuracy", "balanced_accuracy", "precision", "recall", "f1", "specificity", "false_positive_rate", "false_negative_rate")}},
    ]).to_csv(out_dir / "rule_engine_comparison.csv", index=False)

    # 5. fraud_evaluation_report.csv
    pd.DataFrame([{
        "run_id": run_id,
        "data_origin": report.get("eligibility", {}).get("data_origin"),
        "eligibility_status": report.get("eligibility", {}).get("eligibility_status"),
        "evaluation_status": report.get("evaluation_status"),
        "rule_f1": rule_m.get("f1"),
        "best_ml_algorithm": (report.get("best_model_summary") or {}).get("algorithm"),
        "best_ml_f1": best_m.get("f1"),
        "conclusion": report.get("conclusion", {}).get("answer"),
    }]).to_csv(out_dir / "fraud_evaluation_report.csv", index=False)

    # 6. threshold_analysis.csv
    sweep = (report.get("threshold_analysis") or {}).get("sweep") or []
    pd.DataFrame(sweep).to_csv(out_dir / "threshold_analysis.csv", index=False)

    # 7-11. JSON component reports
    (out_dir / "error_analysis.json").write_text(json.dumps(report.get("error_analysis", {}), indent=2, default=str), encoding="utf-8")
    (out_dir / "calibration_report.json").write_text(json.dumps(report.get("calibration_report", {}), indent=2, default=str), encoding="utf-8")
    (out_dir / "dataset_quality_report.json").write_text(json.dumps(report.get("eligibility", {}), indent=2, default=str), encoding="utf-8")
    (out_dir / "validation_report.json").write_text(json.dumps(report.get("stability", {}), indent=2, default=str), encoding="utf-8")
    (out_dir / "experiment_metadata.json").write_text(json.dumps({
        "run_id": run_id,
        "created_at": report.get("created_at"),
        "advisory_only": True,
        "not_active": True,
        "methodology": report.get("methodology", {}),
        "conclusion": report.get("conclusion", {}),
    }, indent=2, default=str), encoding="utf-8")

    # 12. checksum_manifest.json
    checksums = {
        f.name: _sha256_file(f)
        for f in sorted(out_dir.iterdir())
        if f.is_file() and f.name != "checksum_manifest.json"
    }
    (out_dir / "checksum_manifest.json").write_text(json.dumps(checksums, indent=2), encoding="utf-8")
    return out_dir
