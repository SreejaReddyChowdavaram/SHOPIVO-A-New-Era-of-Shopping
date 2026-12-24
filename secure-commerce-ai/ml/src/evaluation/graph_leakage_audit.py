"""
SHOPIVO Sprint 43 — Formal Graph and Label Leakage Audit.

Executes 8 structural, temporal, identifier, and feature leakage checks on HIN
datasets and snapshots, classifying each as PASS, WARNING, FAIL, or NOT_VERIFIED.
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any, Dict, Optional

import numpy as np
import pandas as pd

from src.graph.hin_builder import build_hin_graph, load_hin_tables


def run_graph_leakage_audit(
    dataset_dir: str | Path,
    output_path: Optional[str | Path] = None,
) -> Dict[str, Any]:
    """Run 8 formal leakage checks on the HIN dataset and constructed snapshots."""
    tables = load_hin_tables(dataset_dir)
    orders_df = tables["nodes/orders.csv"]
    labels_df = tables["labels/fraud_labels.csv"]

    checks: Dict[str, Dict[str, Any]] = {}

    # 1. Label leakage: ensure order.x does not equal or correlate 1:1 with is_fraud
    full_graph, _ = build_hin_graph(tables, include_reverse_edges=True)
    order_x = full_graph["order"].x.detach().cpu().numpy() if hasattr(full_graph["order"].x, "detach") else np.asarray(full_graph["order"].x)
    order_y = full_graph["order"].y.detach().cpu().numpy() if hasattr(full_graph["order"].y, "detach") else np.asarray(full_graph["order"].y)
    exact_label_col = any(np.array_equal(order_x[:, c], order_y) for c in range(order_x.shape[1]))
    checks["1_label_leakage"] = {
        "status": "FAIL" if exact_label_col else "PASS",
        "detail": f"Checked {order_x.shape[1]} order feature columns; exact_label_match={exact_label_col}.",
    }

    # 2. Ring leakage: fraud_ring_id exists only in labels CSV, not in node CSVs
    node_cols = set()
    for k, df in tables.items():
        if k.startswith("nodes/") or k.startswith("edges/"):
            node_cols.update(df.columns)
    has_ring_col = "fraud_ring_id" in node_cols
    checks["2_ring_leakage"] = {
        "status": "FAIL" if has_ring_col else "PASS",
        "detail": f"fraud_ring_id in node/edge tables={has_ring_col}.",
    }

    # 3. Scenario leakage: scenario column excluded from node/edge tables
    has_scenario_col = "scenario" in node_cols
    checks["3_scenario_leakage"] = {
        "status": "FAIL" if has_scenario_col else "PASS",
        "detail": f"scenario in node/edge tables={has_scenario_col}.",
    }

    # 4. Temporal leakage: train cutoff snapshot must contain 0 val/test orders
    train_cutoff = pd.to_datetime(orders_df[orders_df["split"] == "train"]["timestamp"], utc=True).max().isoformat()
    g_train, _ = build_hin_graph(tables, cutoff_ts=train_cutoff)
    train_splits = set(str(s) for s in g_train["order"].split)
    leaked_future = bool(train_splits - {"train"})
    checks["4_temporal_leakage"] = {
        "status": "FAIL" if leaked_future else "PASS",
        "detail": f"Train snapshot order splits={sorted(train_splits)}.",
    }

    # 5. Split leakage: check whether fraud_ring_id spans multiple splits
    fraud_only = labels_df[labels_df["is_fraud"] == 1]
    ring_splits = fraud_only.groupby("fraud_ring_id")["split"].nunique()
    cross_split_rings = int((ring_splits > 1).sum()) if len(ring_splits) else 0
    checks["5_split_leakage"] = {
        "status": "FAIL" if cross_split_rings > 0 else "PASS",
        "detail": f"Cross-split fraud rings={cross_split_rings}.",
    }

    # 6. Feature leakage: check max absolute Pearson correlation of order features with target
    corrs = []
    for c in range(order_x.shape[1]):
        col = order_x[:, c]
        if np.std(col) > 1e-9 and np.std(order_y) > 1e-9:
            corrs.append(abs(float(np.corrcoef(col, order_y)[0, 1])))
    max_corr = round(max(corrs, default=0.0), 4)
    checks["6_feature_leakage"] = {
        "status": "WARNING" if max_corr > 0.85 else "PASS",
        "detail": f"Max absolute feature-target correlation={max_corr}.",
    }

    # 7. ID leakage: check if IDs contain class-revealing '_f_' or '_n_' tokens
    sample_ids = list(tables["nodes/users.csv"]["user_id"].astype(str)) + list(tables["nodes/sellers.csv"]["seller_id"].astype(str))
    revealing_ids = sum(1 for x in sample_ids if re.search(r"_(f|n)_", x))
    checks["7_id_leakage"] = {
        "status": "WARNING" if revealing_ids > 0 else "PASS",
        "detail": f"Class-revealing ID prefixes found={revealing_ids} (note: IDs are not fed to model features).",
    }

    # 8. Graph structure leakage heuristic: check if normal users also share devices/IPs/addresses
    u_dev = tables["edges/user_device.csv"]
    dev_counts = u_dev["device_id"].value_counts()
    shared_devs = set(dev_counts[dev_counts > 1].index)
    normal_users = set(labels_df[labels_df["is_fraud"] == 0]["user_id"].astype(str))
    normal_on_shared_dev = len(set(u_dev[u_dev["device_id"].isin(shared_devs)]["user_id"].astype(str)) & normal_users)
    checks["8_graph_leakage"] = {
        "status": "PASS" if normal_on_shared_dev > 0 else "WARNING",
        "detail": f"Normal users sharing devices={normal_on_shared_dev} (0 indicates structural degree shortcut).",
    }

    report = {
        "dataset_dir": str(dataset_dir),
        "checks": checks,
        "summary": {
            "pass": sum(1 for c in checks.values() if c["status"] == "PASS"),
            "warning": sum(1 for c in checks.values() if c["status"] == "WARNING"),
            "fail": sum(1 for c in checks.values() if c["status"] == "FAIL"),
        },
    }
    if output_path is not None:
        out_p = Path(output_path)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        out_p.write_text(json.dumps(report, indent=2), encoding="utf-8")
    return report
