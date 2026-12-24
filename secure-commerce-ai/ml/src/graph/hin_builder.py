"""
SHOPIVO Sprint 41 — Leakage-Safe Heterogeneous Information Network (HIN) Graph Builder.

Converts synthetic multi-entity marketplace datasets into typed heterogeneous graphs
(PyTorch Geometric `HeteroData` when `torch_geometric` is installed, or a PyG-compatible
`HeteroGraphData` container otherwise), with strict point-in-time cutoff enforcement,
graph validation, and zero target/PII leakage.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import numpy as np
import pandas as pd

try:
    import torch
    HAS_TORCH = True
except ImportError:
    torch = None  # type: ignore
    HAS_TORCH = False

try:
    from torch_geometric.data import HeteroData as PyGHeteroData
    HAS_PYG = True
except ImportError:
    PyGHeteroData = None  # type: ignore
    HAS_PYG = False


NODE_TYPES = (
    "user",
    "seller",
    "product",
    "order",
    "payment_method",
    "device",
    "ip_prefix",
    "address_hash",
)

EDGE_SPECS: Tuple[Tuple[str, str, str, str, str, str], ...] = (
    ("user", "placed", "order", "edges/user_order.csv", "user_id", "order_id"),
    ("order", "contains", "product", "edges/order_product.csv", "order_id", "product_id"),
    ("seller", "owns", "product", "edges/seller_product.csv", "seller_id", "product_id"),
    ("order", "paid_by", "payment_method", "edges/order_payment_method.csv", "order_id", "payment_method_id"),
    ("user", "reviewed", "product", "edges/user_review_product.csv", "user_id", "product_id"),
    ("user", "logged_in_from", "device", "edges/user_device.csv", "user_id", "device_id"),
    ("user", "logged_in_ip", "ip_prefix", "edges/user_ip.csv", "user_id", "ip_prefix_id"),
    ("order", "ships_to", "address_hash", "edges/order_address.csv", "order_id", "address_id"),
)


class GraphValidationError(ValueError):
    """Raised when HIN dataset or constructed graph fails integrity checks."""


@dataclass
class _Store:
    data: Dict[str, Any] = field(default_factory=dict)

    def __getattr__(self, item: str) -> Any:
        if item in self.data:
            return self.data[item]
        raise AttributeError(item)

    def __setattr__(self, key: str, value: Any) -> None:
        if key == "data":
            super().__setattr__(key, value)
        else:
            self.data[key] = value


class HeteroGraphData:
    """PyG-compatible HeteroData fallback when torch_geometric is not installed."""

    def __init__(self) -> None:
        self._stores: Dict[Any, _Store] = {}
        self.metadata_info: Dict[str, Any] = {}

    def __getitem__(self, key: Any) -> _Store:
        if key not in self._stores:
            self._stores[key] = _Store()
        return self._stores[key]

    @property
    def node_types(self) -> List[str]:
        return [k for k in self._stores if isinstance(k, str)]

    @property
    def edge_types(self) -> List[Tuple[str, str, str]]:
        return [k for k in self._stores if isinstance(k, tuple)]


def _to_tensor(arr: np.ndarray, dtype: str = "float32") -> Any:
    np_arr = np.asarray(arr, dtype=np.float32 if dtype == "float32" else np.int64)
    if HAS_TORCH:
        return torch.from_numpy(np_arr)
    return np_arr


def _parse_ts(series: pd.Series) -> pd.Series:
    if series.isna().any():
        raise GraphValidationError("Missing timestamp detected in dataset records.")
    return pd.to_datetime(series, utc=True, errors="raise")


def load_hin_tables(dataset_dir: str | Path) -> Dict[str, pd.DataFrame]:
    base = Path(dataset_dir)
    if not base.exists():
        raise FileNotFoundError(f"HIN dataset directory not found: {base}")

    rel_paths = [
        "nodes/users.csv",
        "nodes/sellers.csv",
        "nodes/products.csv",
        "nodes/orders.csv",
        "nodes/payment_methods.csv",
        "nodes/devices.csv",
        "nodes/ip_prefixes.csv",
        "nodes/addresses.csv",
        "labels/fraud_labels.csv",
    ] + [spec[3] for spec in EDGE_SPECS]

    tables: Dict[str, pd.DataFrame] = {}
    for rel in rel_paths:
        p = base / rel
        if not p.exists():
            raise GraphValidationError(f"Required HIN file missing: {p}")
        tables[rel] = pd.read_csv(p, keep_default_na=False)
    return tables


def validate_hin_tables(tables: Dict[str, pd.DataFrame]) -> None:
    """Validate node IDs, timestamps, edge endpoints, duplicate edges, and label consistency."""
    id_cols = {
        "nodes/users.csv": ("user_id", "created_at"),
        "nodes/sellers.csv": ("seller_id", "created_at"),
        "nodes/products.csv": ("product_id", "created_at"),
        "nodes/orders.csv": ("order_id", "timestamp"),
        "nodes/payment_methods.csv": ("payment_method_id", "created_at"),
        "nodes/devices.csv": ("device_id", "created_at"),
        "nodes/ip_prefixes.csv": ("ip_prefix_id", "created_at"),
        "nodes/addresses.csv": ("address_id", "created_at"),
    }
    node_id_sets: Dict[str, set] = {}
    node_type_map = {
        "user": "nodes/users.csv",
        "seller": "nodes/sellers.csv",
        "product": "nodes/products.csv",
        "order": "nodes/orders.csv",
        "payment_method": "nodes/payment_methods.csv",
        "device": "nodes/devices.csv",
        "ip_prefix": "nodes/ip_prefixes.csv",
        "address_hash": "nodes/addresses.csv",
    }

    for tbl_key, (id_col, ts_col) in id_cols.items():
        df = tables[tbl_key]
        if df[id_col].astype(str).str.strip().eq("").any():
            raise GraphValidationError(f"Empty/invalid node ID in {tbl_key}")
        if df[id_col].duplicated().any():
            raise GraphValidationError(f"Duplicate node ID in {tbl_key}")
        if df[ts_col].astype(str).str.strip().eq("").any():
            raise GraphValidationError(f"Missing timestamp in {tbl_key}")
        _parse_ts(df[ts_col])
        node_id_sets[tbl_key] = set(df[id_col].astype(str))

    for src_t, rel_name, dst_t, edge_key, src_col, dst_col in EDGE_SPECS:
        edf = tables[edge_key]
        if "timestamp" not in edf.columns or edf["timestamp"].astype(str).str.strip().eq("").any():
            raise GraphValidationError(f"Missing timestamp in {edge_key}")
        _parse_ts(edf["timestamp"])

        src_valid = node_id_sets[node_type_map[src_t]]
        dst_valid = node_id_sets[node_type_map[dst_t]]
        if not set(edf[src_col].astype(str)).issubset(src_valid):
            raise GraphValidationError(f"Invalid source endpoint in {edge_key} ({src_col})")
        if not set(edf[dst_col].astype(str)).issubset(dst_valid):
            raise GraphValidationError(f"Invalid destination endpoint in {edge_key} ({dst_col})")
        if edf.duplicated(subset=[src_col, dst_col, "timestamp"]).any():
            raise GraphValidationError(f"Duplicate edge detected in {edge_key}")

    ldf = tables["labels/fraud_labels.csv"]
    if not set(ldf["order_id"].astype(str)).issubset(node_id_sets["nodes/orders.csv"]):
        raise GraphValidationError("Labels reference unknown order_id.")
    if not set(ldf["is_fraud"].astype(int)).issubset({0, 1}):
        raise GraphValidationError("Invalid binary fraud label values.")


def build_hin_graph(
    tables: Dict[str, pd.DataFrame],
    cutoff_ts: Optional[str] = None,
    include_reverse_edges: bool = True,
    prefer_pyg: bool = True,
) -> Tuple[Any, Dict[str, Dict[str, int]]]:
    """
    Build a deterministic, point-in-time HIN graph strictly using records with timestamp <= cutoff_ts.
    Fraud labels and fraud_ring_id are NEVER included in node feature matrices.
    """
    validate_hin_tables(tables)
    cutoff_dt = pd.to_datetime(cutoff_ts, utc=True) if cutoff_ts else None

    def _filter_ts(df: pd.DataFrame, col: str) -> pd.DataFrame:
        if cutoff_dt is None:
            return df.copy()
        ts = _parse_ts(df[col])
        return df.loc[ts <= cutoff_dt].copy()

    users_df = _filter_ts(tables["nodes/users.csv"], "created_at").sort_values("user_id").reset_index(drop=True)
    sellers_df = _filter_ts(tables["nodes/sellers.csv"], "created_at").sort_values("seller_id").reset_index(drop=True)
    products_df = _filter_ts(tables["nodes/products.csv"], "created_at").sort_values("product_id").reset_index(drop=True)
    orders_df = _filter_ts(tables["nodes/orders.csv"], "timestamp").sort_values("order_id").reset_index(drop=True)
    pm_df = _filter_ts(tables["nodes/payment_methods.csv"], "created_at").sort_values("payment_method_id").reset_index(drop=True)
    dev_df = _filter_ts(tables["nodes/devices.csv"], "created_at").sort_values("device_id").reset_index(drop=True)
    ip_df = _filter_ts(tables["nodes/ip_prefixes.csv"], "created_at").sort_values("ip_prefix_id").reset_index(drop=True)
    addr_df = _filter_ts(tables["nodes/addresses.csv"], "created_at").sort_values("address_id").reset_index(drop=True)

    ref_ts = cutoff_dt if cutoff_dt is not None else (_parse_ts(orders_df["timestamp"]).max() if len(orders_df) else pd.Timestamp.now(tz="UTC"))

    mappings: Dict[str, Dict[str, int]] = {
        "user": {str(v): idx for idx, v in enumerate(users_df["user_id"])},
        "seller": {str(v): idx for idx, v in enumerate(sellers_df["seller_id"])},
        "product": {str(v): idx for idx, v in enumerate(products_df["product_id"])},
        "order": {str(v): idx for idx, v in enumerate(orders_df["order_id"])},
        "payment_method": {str(v): idx for idx, v in enumerate(pm_df["payment_method_id"])},
        "device": {str(v): idx for idx, v in enumerate(dev_df["device_id"])},
        "ip_prefix": {str(v): idx for idx, v in enumerate(ip_df["ip_prefix_id"])},
        "address_hash": {str(v): idx for idx, v in enumerate(addr_df["address_id"])},
    }

    # Filter edges strictly <= cutoff_ts and within active node mappings
    filtered_edges: Dict[Tuple[str, str, str], np.ndarray] = {}
    uo_df = _filter_ts(tables["edges/user_order.csv"], "timestamp")
    sp_df = _filter_ts(tables["edges/seller_product.csv"], "timestamp")
    op_df = _filter_ts(tables["edges/order_product.csv"], "timestamp")
    oa_df = _filter_ts(tables["edges/order_address.csv"], "timestamp")

    for src_t, rel_name, dst_t, edge_key, src_col, dst_col in EDGE_SPECS:
        edf = _filter_ts(tables[edge_key], "timestamp")
        src_map = mappings[src_t]
        dst_map = mappings[dst_t]
        pairs = [
            (src_map[str(s)], dst_map[str(d)])
            for s, d in zip(edf[src_col], edf[dst_col])
            if str(s) in src_map and str(d) in dst_map
        ]
        if pairs:
            arr = np.asarray(pairs, dtype=np.int64).T
        else:
            arr = np.zeros((2, 0), dtype=np.int64)
        filtered_edges[(src_t, rel_name, dst_t)] = arr

    # --- Leakage-free Node Features (strictly from <= cutoff_ts, NO labels) ---
    # 1. User features: [account_age_days, hist_order_count, hist_avg_amount, hist_max_amount]
    uo_joined = uo_df.merge(orders_df[["order_id", "order_amount"]], on="order_id", how="inner")
    u_agg = uo_joined.groupby("user_id")["order_amount"].agg(["count", "mean", "max"]).to_dict("index") if len(uo_joined) else {}
    u_ages = ((ref_ts - _parse_ts(users_df["created_at"])).dt.total_seconds() / 86400.0).clip(lower=0.0)
    u_feats = np.array([
        [
            float(age),
            float(u_agg.get(uid, {}).get("count", 0.0)),
            float(u_agg.get(uid, {}).get("mean", 0.0)),
            float(u_agg.get(uid, {}).get("max", 0.0)),
        ]
        for uid, age in zip(users_df["user_id"], u_ages)
    ], dtype=np.float32) if len(users_df) else np.zeros((0, 4), dtype=np.float32)

    # 2. Seller features: [account_age_days, product_count, hist_order_count]
    s_prod_cnt = sp_df["seller_id"].value_counts().to_dict() if len(sp_df) else {}
    op_sp = op_df.merge(sp_df[["product_id", "seller_id"]], on="product_id", how="inner")
    s_ord_cnt = op_sp["seller_id"].value_counts().to_dict() if len(op_sp) else {}
    s_ages = ((ref_ts - _parse_ts(sellers_df["created_at"])).dt.total_seconds() / 86400.0).clip(lower=0.0)
    s_feats = np.array([
        [float(age), float(s_prod_cnt.get(sid, 0)), float(s_ord_cnt.get(sid, 0))]
        for sid, age in zip(sellers_df["seller_id"], s_ages)
    ], dtype=np.float32) if len(sellers_df) else np.zeros((0, 3), dtype=np.float32)

    # 3. Product features: [price, category_code]
    cat_map = {"electronics": 0, "fashion": 1, "home": 2, "beauty": 3, "sports": 4, "books": 5}
    p_feats = np.array([
        [float(p), float(cat_map.get(str(c), 6))]
        for p, c in zip(products_df["price"], products_df["category"])
    ], dtype=np.float32) if len(products_df) else np.zeros((0, 2), dtype=np.float32)

    # 4. Order features: [order_amount, item_count, hour_sin, hour_cos, user_prior_order_count]
    o_ts = _parse_ts(orders_df["timestamp"]) if len(orders_df) else pd.Series([], dtype="datetime64[ns, UTC]")
    o_hours = o_ts.dt.hour.to_numpy(dtype=np.float32) if len(orders_df) else np.zeros(0, dtype=np.float32)
    ord_user_map = dict(zip(uo_df["order_id"], uo_df["user_id"]))
    o_feats = np.array([
        [
            float(amt),
            float(ic),
            float(np.sin(2.0 * np.pi * hr / 24.0)),
            float(np.cos(2.0 * np.pi * hr / 24.0)),
            float(u_agg.get(ord_user_map.get(oid, ""), {}).get("count", 0.0)),
        ]
        for oid, amt, ic, hr in zip(orders_df["order_id"], orders_df["order_amount"], orders_df["item_count"], o_hours)
    ], dtype=np.float32) if len(orders_df) else np.zeros((0, 5), dtype=np.float32)

    # 5. Payment method features: [pm_category_code]
    pm_map = {"upi": 0, "card": 1, "netbanking": 2, "wallet": 3}
    pm_feats = np.array([[float(pm_map.get(str(c), 4))] for c in pm_df["pm_category"]], dtype=np.float32) if len(pm_df) else np.zeros((0, 1), dtype=np.float32)

    # 6. Device features: [device_type_code]
    dev_map = {"mobile_web": 0, "desktop_web": 1, "android_app": 2, "ios_app": 3}
    dev_feats = np.array([[float(dev_map.get(str(c), 4))] for c in dev_df["device_type"]], dtype=np.float32) if len(dev_df) else np.zeros((0, 1), dtype=np.float32)

    # 7. IP prefix features: [region_risk_score]
    ip_feats = np.array([[float(r)] for r in ip_df["region_risk_score"]], dtype=np.float32) if len(ip_df) else np.zeros((0, 1), dtype=np.float32)

    # 8. Address hash features: [order_sharing_count]
    addr_cnt = oa_df["address_id"].value_counts().to_dict() if len(oa_df) else {}
    addr_feats = np.array([[float(addr_cnt.get(aid, 0))] for aid in addr_df["address_id"]], dtype=np.float32) if len(addr_df) else np.zeros((0, 1), dtype=np.float32)

    node_features = {
        "user": u_feats,
        "seller": s_feats,
        "product": p_feats,
        "order": o_feats,
        "payment_method": pm_feats,
        "device": dev_feats,
        "ip_prefix": ip_feats,
        "address_hash": addr_feats,
    }

    graph: Any = PyGHeteroData() if (prefer_pyg and HAS_PYG) else HeteroGraphData()
    for ntype, feats in node_features.items():
        graph[ntype].x = _to_tensor(feats, "float32")
        graph[ntype].num_nodes = int(feats.shape[0])

    # Attach order labels & split masks (never in .x)
    lbl_df = _filter_ts(tables["labels/fraud_labels.csv"], "timestamp")
    lbl_map = dict(zip(lbl_df["order_id"], lbl_df["is_fraud"].astype(int)))
    split_map = dict(zip(lbl_df["order_id"], lbl_df["split"].astype(str)))
    y_arr = np.array([lbl_map.get(str(oid), 0) for oid in orders_df["order_id"]], dtype=np.int64)
    graph["order"].y = _to_tensor(y_arr, "int64")
    graph["order"].split = np.array([split_map.get(str(oid), "") for oid in orders_df["order_id"]])

    for etype, eidx in filtered_edges.items():
        graph[etype].edge_index = _to_tensor(eidx, "int64")
        if include_reverse_edges:
            src_t, rel_name, dst_t = etype
            rev_etype = (dst_t, f"rev_{rel_name}", src_t)
            rev_idx = eidx[[1, 0], :] if eidx.shape[1] > 0 else np.zeros((2, 0), dtype=np.int64)
            graph[rev_etype].edge_index = _to_tensor(rev_idx, "int64")

    return graph, mappings


def build_split_snapshots(
    dataset_dir: str | Path,
    include_reverse_edges: bool = True,
) -> Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]]:
    """Build chronological train/val/test HIN graph snapshots using each split's max timestamp cutoff."""
    tables = load_hin_tables(dataset_dir)
    orders_df = tables["nodes/orders.csv"]
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]] = {}
    for split_name in ("train", "val", "test"):
        sub = orders_df[orders_df["split"] == split_name]
        if len(sub) == 0:
            raise GraphValidationError(f"Split '{split_name}' has no orders.")
        cutoff = str(_parse_ts(sub["timestamp"]).max().isoformat())
        snapshots[split_name] = build_hin_graph(tables, cutoff_ts=cutoff, include_reverse_edges=include_reverse_edges)
    return snapshots
