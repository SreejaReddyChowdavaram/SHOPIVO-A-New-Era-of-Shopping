"""
SHOPIVO Sprint 3D — Shadow Evaluation & Calibration CLI Runner.
Runs offline evaluation on exported shadow evaluations + adjudications
and optionally persists the versioned report to the Admin API.
"""

import argparse
import os
import sys
from pathlib import Path

import pandas as pd
import requests

ML_ROOT = Path(__file__).resolve().parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.shadow_eval.report_manager import generate_shadow_evaluation_report


def main():
    parser = argparse.ArgumentParser(description="SHOPIVO Sprint 3D Shadow Evaluation & Calibration")
    parser.add_argument("--csv", required=True, help="CSV with shadow evaluations + adjudication_outcome")
    parser.add_argument("--model-id", default="ml-logistic_regression-v1.0.0")
    parser.add_argument("--model-name", default="logistic_regression")
    parser.add_argument("--model-version", default="1.0.0")
    parser.add_argument("--model-checksum", default="")
    parser.add_argument("--schema-version", default="1.0.0")
    parser.add_argument("--dataset-version", default="shadow-v1")
    parser.add_argument("--threshold", type=float, default=0.5)
    parser.add_argument("--publish", action="store_true", help="POST evaluation report to Spring Boot admin API")
    parser.add_argument("--base-url", default="http://localhost:8080/api")
    args = parser.parse_args()

    df = pd.read_csv(args.csv)
    report = generate_shadow_evaluation_report(
        df=df,
        model_id=args.model_id,
        model_name=args.model_name,
        model_version=args.model_version,
        model_checksum=args.model_checksum,
        feature_schema_version=args.schema_version,
        dataset_version=args.dataset_version,
        registered_threshold=args.threshold,
        output_root=str(ML_ROOT / "reports" / "shadow_evaluations"),
    )

    print(f"Generated evaluation report: {report['evaluation_id']}")
    print(f"Eligible records: {report['dataset_quality']['eligible_records']}")

    if args.publish:
        token = os.environ.get("SHOPIVO_ADMIN_JWT", "").strip()
        if not token:
            raise EnvironmentError("SHOPIVO_ADMIN_JWT must be set to publish evaluation report.")
        resp = requests.post(
            f"{args.base_url}/admin/fraud/model-evaluation",
            json=report,
            headers={"Authorization": f"Bearer {token}", "Content-Type": "application/json"},
            timeout=30,
        )
        resp.raise_for_status()
        print("Published evaluation report to SHOPIVO backend.")


if __name__ == "__main__":
    main()
