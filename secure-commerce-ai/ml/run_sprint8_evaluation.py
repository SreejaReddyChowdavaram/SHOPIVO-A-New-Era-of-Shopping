"""
SHOPIVO Sprint 8 — Explicit Offline Research Evaluation Runner.
Never triggered automatically by checkout or backend requests.
Checks for real exported datasets; if none exist, records real_data_available=False
and executes an explicitly labeled SIMULATED benchmark run for pipeline verification.
"""

import argparse
import sys
from pathlib import Path

import numpy as np
import pandas as pd

ML_ROOT = Path(__file__).resolve().parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.data.feature_manifest import ALLOWED_FEATURES
from src.research.report_generator import write_sprint8_artifacts
from src.research.rule_vs_ml_evaluator import run_sprint8_evaluation


def build_simulated_benchmark_dataset(n: int = 120, seed: int = 42) -> pd.DataFrame:
    rng = np.random.default_rng(seed)
    labels = np.array([1 if i % 5 == 0 else 0 for i in range(n)])
    data = {
        "order_id": np.arange(1, n + 1),
        "customer_hash": [f"sim_cust_{i % 30:04d}" for i in range(n)],
        "evaluated_at": pd.date_range("2026-11-01", periods=n, freq="h").astype(str),
        "is_fraud_label": labels,
        # Simulated rule scores (NOT used as ML feature; comparator only)
        "rule_risk_score": np.where(labels == 1, rng.integers(35, 95, n), rng.integers(5, 65, n)),
    }
    for feat in ALLOWED_FEATURES:
        name = str(feat["name"])
        if name == "has_impossible_travel":
            data[name] = np.where(labels == 1, rng.choice([True, False], n, p=[0.6, 0.4]), rng.choice([True, False], n, p=[0.05, 0.95]))
        else:
            data[name] = np.where(labels == 1, rng.uniform(45, 180, n), rng.uniform(1, 55, n))
    return pd.DataFrame(data)


def main():
    parser = argparse.ArgumentParser(description="SHOPIVO Sprint 8 Offline Evaluation Runner")
    parser.add_argument("--dataset-csv", type=str, default="", help="Path to exported real dataset CSV")
    parser.add_argument("--dataset-version", type=str, default="ds-sprint8-sim")
    parser.add_argument("--split-strategy", type=str, default="group")
    parser.add_argument("--output-root", type=str, default="reports/sprint8")
    args = parser.parse_args()

    if args.dataset_csv and Path(args.dataset_csv).exists():
        df = pd.read_csv(args.dataset_csv, comment="#")
        origin = "REAL"
        ds_ver = args.dataset_version
    else:
        print("[Sprint 8] No real adjudicated dataset CSV found; running explicitly labeled SIMULATED benchmark.")
        df = build_simulated_benchmark_dataset(n=120, seed=42)
        origin = "SIMULATED"
        ds_ver = args.dataset_version

    report = run_sprint8_evaluation(
        df=df,
        dataset_version=ds_ver,
        data_origin=origin,
        split_strategy=args.split_strategy,
        output_root=args.output_root,
    )
    out_dir = write_sprint8_artifacts(report, output_root=args.output_root)
    print(f"[Sprint 8] Run ID: {report['run_id']}")
    print(f"[Sprint 8] Eligibility: {report['eligibility']['eligibility_status']} (Origin: {origin})")
    print(f"[Sprint 8] Conclusion: {report['conclusion']['answer']}")
    print(f"[Sprint 8] Artifacts written to: {out_dir}")


if __name__ == "__main__":
    main()
