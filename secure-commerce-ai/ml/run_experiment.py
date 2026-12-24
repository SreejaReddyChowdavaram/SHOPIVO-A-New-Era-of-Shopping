"""
SHOPIVO Sprint 6 — Offline ML Experimentation CLI.
"""

import argparse
import sys
from pathlib import Path
import pandas as pd

ML_ROOT = Path(__file__).resolve().parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.experiments.experiment_runner import run_experiment


def main():
    parser = argparse.ArgumentParser(description="Run reproducible offline ML experiment")
    parser.add_argument("--csv", required=True, help="Path to validated dataset CSV")
    parser.add_argument("--name", required=True, help="Experiment name")
    parser.add_argument("--algorithm", required=True, help="Algorithm name")
    parser.add_argument("--dataset-version", default="ds-v1")
    parser.add_argument("--split", default="stratified")
    parser.add_argument("--imbalance", default="class_weight")
    parser.add_argument("--seed", type=int, default=42)
    args = parser.parse_args()

    df = pd.read_csv(args.csv, comment="#")
    report = run_experiment(
        df=df,
        experiment_name=args.name,
        algorithm=args.algorithm,
        dataset_version=args.dataset_version,
        split_strategy=args.split,
        imbalance_strategy=args.imbalance,
        random_seed=args.seed,
        output_root=str(ML_ROOT / "reports" / "experiments"),
    )
    print(f"Experiment {report['experiment_id']}: status={report['status']}")


if __name__ == "__main__":
    main()
