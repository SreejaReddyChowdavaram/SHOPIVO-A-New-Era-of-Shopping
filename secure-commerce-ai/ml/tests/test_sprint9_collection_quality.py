"""
SHOPIVO Sprint 9 — Label Quality, Maturity & Collection Readiness Tests.
"""

import json
import sys
from pathlib import Path

import pandas as pd

ML_ROOT = Path(__file__).resolve().parent.parent
if str(ML_ROOT) not in sys.path:
    sys.path.insert(0, str(ML_ROOT))

from src.research.label_quality import analyze_label_quality


def test_label_quality_empty_and_conflicts():
    empty = analyze_label_quality(pd.DataFrame())
    assert empty["status"] == "NO_DATA"
    assert empty["advisory_only"] is True

    df = pd.DataFrame([
        {
            "order_id": 1,
            "adjudication_outcome": "CONFIRMED_FRAUD",
            "label_maturity": "FINALIZED",
            "evidence_reference": "EV-100",
            "is_fraud_label": 1,
        },
        {
            "order_id": 2,
            "adjudication_outcome": "CONFIRMED_FRAUD",
            "label_maturity": "REOPENED",
            "evidence_reference": "",
            "is_fraud_label": 0,  # Conflict!
        },
        {
            "order_id": 3,
            "adjudication_outcome": "UNVERIFIED",
            "label_maturity": "NOT_REVIEWED",
            "evidence_reference": None,
            "is_fraud_label": None,
        },
    ])

    res = analyze_label_quality(df)
    assert res["status"] == "ANALYZED"
    assert res["adjudicated_records"] == 2
    assert res["finalized_count"] == 1
    assert res["reopened_count"] == 1
    assert res["label_conflicts"] == 1
    assert res["evidence_completeness_pct"] == 50.0
    assert "customer_email" not in json.dumps(res)
