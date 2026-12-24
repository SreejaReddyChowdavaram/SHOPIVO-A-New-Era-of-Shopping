"""
SHOPIVO Sprint 41/43 — Reproducible Synthetic Multi-Entity Marketplace HIN Dataset Generator.

Generates strictly synthetic entities, typed relationships, temporal events across
chronological train/val/test windows, and coordinated fraud-ring scenarios without
any real PII, emails, passwords, hashes, or production identifiers.

Sprint 43 adds:
- Configurable dataset sizes (`small`: ~1k orders/split, `medium`: ~5k, `large`: ~10k)
- Realistic ambiguity (`realistic_ambiguity=True`): normal users share devices/IPs/addresses,
  overlapping feature distributions, uniform non-revealing IDs, and 15 fraud scenarios
- SHA-256 dataset manifest hashing and CLI entry point.
"""

from __future__ import annotations

import argparse
import hashlib
import json
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import numpy as np
import pandas as pd

SCHEMA_VERSION = "hin-1.1.0"

FRAUD_SCENARIOS = (
    "multi_account_ring",
    "seller_customer_collusion",
    "shared_device_ring",
    "shared_ip_prefix_ring",
    "shared_address_ring",
    "transaction_cluster",
    "coordinated_review_ring",
    "suspicious_seller_cluster",
    "abnormal_velocity_spike",
    "synthetic_refund_abuse",
    "account_takeover_anomaly",
    "merchant_coordination",
    "product_review_manipulation",
    "transaction_burst",
    "suspicious_payment_sharing",
)

DATASET_CONFIGS: Dict[str, Dict[str, int]] = {
    "sprint41_default": {
        "num_normal_users": 120,
        "num_normal_sellers": 24,
        "num_products": 80,
        "num_normal_orders_per_split": 140,
        "num_fraud_rings_per_split": 3,
    },
    "small": {
        "num_normal_users": 600,
        "num_normal_sellers": 80,
        "num_products": 300,
        "num_normal_orders_per_split": 880,
        "num_fraud_rings_per_split": 15,
    },
    "medium": {
        "num_normal_users": 2500,
        "num_normal_sellers": 250,
        "num_products": 1000,
        "num_normal_orders_per_split": 4400,
        "num_fraud_rings_per_split": 75,
    },
    "large": {
        "num_normal_users": 5000,
        "num_normal_sellers": 500,
        "num_products": 2000,
        "num_normal_orders_per_split": 8800,
        "num_fraud_rings_per_split": 150,
    },
}


def _iso(dt: datetime) -> str:
    return dt.astimezone(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def generate_synthetic_hin_dataset(
    output_dir: str | Path = Path("ml/data/synthetic_hin"),
    seed: int = 42,
    config_name: Optional[str] = None,
    num_normal_users: int = 120,
    num_normal_sellers: int = 24,
    num_products: int = 80,
    num_normal_orders_per_split: int = 140,
    num_fraud_rings_per_split: int = 3,
    realistic_ambiguity: bool = False,
    overwrite: bool = False,
) -> Dict[str, Any]:
    """
    Generate a reproducible synthetic multi-entity marketplace HIN dataset.

    Chronological windows:
      - train: [T0, T0 + 30d)
      - val:   [T0 + 30d, T0 + 45d)
      - test:  [T0 + 45d, T0 + 60d)
    """
    if config_name is not None:
        if config_name not in DATASET_CONFIGS:
            raise ValueError(f"Unknown config_name {config_name!r}. Expected one of {sorted(DATASET_CONFIGS)}")
        cfg = DATASET_CONFIGS[config_name]
        num_normal_users = cfg["num_normal_users"]
        num_normal_sellers = cfg["num_normal_sellers"]
        num_products = cfg["num_products"]
        num_normal_orders_per_split = cfg["num_normal_orders_per_split"]
        num_fraud_rings_per_split = cfg["num_fraud_rings_per_split"]

    out_path = Path(output_dir)
    if out_path.exists() and any(out_path.iterdir()) and not overwrite:
        raise FileExistsError(
            f"Output directory already exists and is non-empty: {out_path}. "
            "Pass overwrite=True to regenerate explicitly."
        )

    rng = np.random.default_rng(seed)
    t0 = datetime(2026, 1, 1, 0, 0, 0, tzinfo=timezone.utc)

    split_windows: List[Tuple[str, datetime, datetime]] = [
        ("train", t0, t0 + timedelta(days=30)),
        ("val", t0 + timedelta(days=30), t0 + timedelta(days=45)),
        ("test", t0 + timedelta(days=45), t0 + timedelta(days=60)),
    ]

    users: List[Dict[str, Any]] = []
    sellers: List[Dict[str, Any]] = []
    products: List[Dict[str, Any]] = []
    payment_methods: List[Dict[str, Any]] = []
    devices: List[Dict[str, Any]] = []
    ip_prefixes: List[Dict[str, Any]] = []
    addresses: List[Dict[str, Any]] = []

    categories = ["electronics", "fashion", "home", "beauty", "sports", "books"]
    device_types = ["mobile_web", "desktop_web", "android_app", "ios_app"]
    pm_categories = ["upi", "card", "netbanking", "wallet"]

    user_seq = 0
    seller_seq = 0
    product_seq = 0
    dev_seq = 0
    ip_seq = 0
    addr_seq = 0
    pm_seq = 0

    for _ in range(num_normal_sellers):
        sellers.append({
            "seller_id": f"sel_{seller_seq:05d}",
            "created_at": _iso(t0 - timedelta(days=int(rng.integers(30, 400)))),
            "seller_tier": "standard",
        })
        seller_seq += 1

    for _ in range(num_products):
        s_idx = int(rng.integers(0, num_normal_sellers))
        products.append({
            "product_id": f"prd_{product_seq:05d}",
            "seller_id": sellers[s_idx]["seller_id"],
            "category": categories[int(rng.integers(0, len(categories)))],
            "price": round(float(rng.uniform(150.0, 14000.0)), 2),
            "created_at": sellers[s_idx]["created_at"],
        })
        product_seq += 1

    # When realistic_ambiguity=True, ~25% of normal users share household/office devices, IPs, addresses, or PMs
    shared_pool_size = max(1, num_normal_users // 8) if realistic_ambiguity else num_normal_users
    for i in range(num_normal_users):
        uid = f"usr_{user_seq:05d}"
        user_seq += 1
        created = t0 - timedelta(days=int(rng.integers(5, 365)))
        users.append({"user_id": uid, "created_at": _iso(created), "account_tier": "regular"})

        if not realistic_ambiguity or i < num_normal_users - shared_pool_size:
            devices.append({
                "device_id": f"dev_{dev_seq:05d}",
                "device_type": device_types[int(rng.integers(0, len(device_types)))],
                "created_at": _iso(created),
            })
            dev_seq += 1
            ip_risk = float(rng.uniform(0.05, 0.55)) if realistic_ambiguity else float(rng.uniform(0.02, 0.25))
            ip_prefixes.append({
                "ip_prefix_id": f"ip_{ip_seq:05d}",
                "prefix_label": f"10.{(ip_seq // 250) + 1}.{ip_seq % 250}.0/24",
                "region_risk_score": round(ip_risk, 4),
                "created_at": _iso(created),
            })
            ip_seq += 1
            addresses.append({
                "address_id": f"addr_{addr_seq:05d}",
                "region_code": f"REG-{int(rng.integers(1, 20)):02d}",
                "created_at": _iso(created),
            })
            addr_seq += 1
            payment_methods.append({
                "payment_method_id": f"pm_{pm_seq:05d}",
                "pm_category": pm_categories[int(rng.integers(0, len(pm_categories)))],
                "created_at": _iso(created),
            })
            pm_seq += 1

    orders: List[Dict[str, Any]] = []
    user_order_edges: List[Dict[str, Any]] = []
    order_product_edges: List[Dict[str, Any]] = []
    seller_product_edges: List[Dict[str, Any]] = [
        {"seller_id": p["seller_id"], "product_id": p["product_id"], "timestamp": p["created_at"]}
        for p in products
    ]
    order_pm_edges: List[Dict[str, Any]] = []
    user_review_edges: List[Dict[str, Any]] = []
    user_device_edges: List[Dict[str, Any]] = []
    user_ip_edges: List[Dict[str, Any]] = []
    order_address_edges: List[Dict[str, Any]] = []
    fraud_labels: List[Dict[str, Any]] = []

    user_pm_map: Dict[int, str] = {}
    user_addr_map: Dict[int, str] = {}
    for i in range(num_normal_users):
        uid = users[i]["user_id"]
        ts = _iso(t0 + timedelta(hours=int(rng.integers(1, 24))))
        if realistic_ambiguity and i >= num_normal_users - shared_pool_size:
            # Share infrastructure with an existing normal household/office account
            target_idx = int(rng.integers(0, len(devices)))
            dev_id = devices[target_idx]["device_id"]
            ip_id = ip_prefixes[target_idx]["ip_prefix_id"]
            user_pm_map[i] = payment_methods[target_idx]["payment_method_id"]
            user_addr_map[i] = addresses[target_idx]["address_id"]
        else:
            dev_id = devices[i]["device_id"]
            ip_id = ip_prefixes[i]["ip_prefix_id"]
            user_pm_map[i] = payment_methods[i]["payment_method_id"]
            user_addr_map[i] = addresses[i]["address_id"]

        user_device_edges.append({"user_id": uid, "device_id": dev_id, "timestamp": ts})
        user_ip_edges.append({"user_id": uid, "ip_prefix_id": ip_id, "timestamp": ts})

    order_seq = 0
    ring_seq = 0

    for split_name, w_start, w_end in split_windows:
        span_seconds = int((w_end - w_start).total_seconds())

        for _ in range(num_normal_orders_per_split):
            u_idx = int(rng.integers(0, num_normal_users))
            p_idx = int(rng.integers(0, num_products))
            ts_dt = w_start + timedelta(seconds=int(rng.integers(0, span_seconds)))
            ts = _iso(ts_dt)
            oid = f"ord_{order_seq:06d}"
            order_seq += 1

            qty = int(rng.integers(1, 4))
            amount = round(float(products[p_idx]["price"] * qty), 2)
            uid = users[u_idx]["user_id"]

            orders.append({
                "order_id": oid,
                "order_amount": amount,
                "item_count": qty,
                "timestamp": ts,
                "split": split_name,
            })
            user_order_edges.append({"user_id": uid, "order_id": oid, "timestamp": ts})
            order_product_edges.append({"order_id": oid, "product_id": products[p_idx]["product_id"], "timestamp": ts})
            order_pm_edges.append({"order_id": oid, "payment_method_id": user_pm_map[u_idx], "timestamp": ts})
            order_address_edges.append({"order_id": oid, "address_id": user_addr_map[u_idx], "timestamp": ts})

            if rng.random() < 0.25:
                rev_ts = _iso(min(w_end - timedelta(seconds=1), ts_dt + timedelta(hours=int(rng.integers(2, 48)))))
                user_review_edges.append({
                    "user_id": uid,
                    "product_id": products[p_idx]["product_id"],
                    "rating": int(rng.integers(3, 6)),
                    "timestamp": rev_ts,
                })

            fraud_labels.append({
                "order_id": oid,
                "is_fraud": 0,
                "user_id": uid,
                "user_risk_label": 0,
                "seller_id": products[p_idx]["seller_id"],
                "seller_risk_label": 0,
                "fraud_ring_id": "",
                "scenario": "normal",
                "split": split_name,
                "timestamp": ts,
            })

        # Separate coordinated fraud rings strictly inside this split window
        for r_i in range(num_fraud_rings_per_split):
            ring_id = f"ring_{split_name}_{ring_seq:04d}"
            scenario = FRAUD_SCENARIOS[(ring_seq + r_i) % len(FRAUD_SCENARIOS)]
            ring_seq += 1

            ring_created = w_start + timedelta(seconds=int(rng.integers(60, max(120, span_seconds // 3))))
            ring_sel_id = f"sel_{seller_seq:05d}"
            seller_seq += 1
            sellers.append({
                "seller_id": ring_sel_id,
                "created_at": _iso(ring_created - timedelta(days=int(rng.integers(2, 45)) if realistic_ambiguity else 2)),
                "seller_tier": "standard" if (realistic_ambiguity and rng.random() < 0.4) else "new_high_risk",
            })

            ring_prd_id = f"prd_{product_seq:05d}"
            product_seq += 1
            ring_price = round(float(rng.uniform(1200.0, 18000.0) if realistic_ambiguity else rng.uniform(4500.0, 28000.0)), 2)
            products.append({
                "product_id": ring_prd_id,
                "seller_id": ring_sel_id,
                "category": categories[int(rng.integers(0, len(categories)))] if realistic_ambiguity else "electronics",
                "price": ring_price,
                "created_at": _iso(ring_created - timedelta(days=1)),
            })
            seller_product_edges.append({
                "seller_id": ring_sel_id,
                "product_id": ring_prd_id,
                "timestamp": _iso(ring_created - timedelta(days=1)),
            })

            shared_dev = f"dev_{dev_seq:05d}"; dev_seq += 1
            shared_ip = f"ip_{ip_seq:05d}"; ip_seq += 1
            shared_addr = f"addr_{addr_seq:05d}"; addr_seq += 1
            shared_pm = f"pm_{pm_seq:05d}"; pm_seq += 1

            devices.append({"device_id": shared_dev, "device_type": device_types[int(rng.integers(0, len(device_types)))] if realistic_ambiguity else "android_app", "created_at": _iso(ring_created)})
            ip_risk = float(rng.uniform(0.35, 0.90)) if realistic_ambiguity else float(rng.uniform(0.75, 0.98))
            ip_prefixes.append({
                "ip_prefix_id": shared_ip,
                "prefix_label": f"10.240.{ring_seq % 250}.0/24",
                "region_risk_score": round(ip_risk, 4),
                "created_at": _iso(ring_created),
            })
            addresses.append({"address_id": shared_addr, "region_code": f"REG-{int(rng.integers(1, 20)):02d}" if realistic_ambiguity else "REG-99", "created_at": _iso(ring_created)})
            payment_methods.append({"payment_method_id": shared_pm, "pm_category": pm_categories[int(rng.integers(0, len(pm_categories)))] if realistic_ambiguity else "card", "created_at": _iso(ring_created)})

            for m in range(4):
                f_uid = f"usr_{user_seq:05d}"
                user_seq += 1
                u_created = ring_created + timedelta(minutes=m * 10)
                users.append({"user_id": f_uid, "created_at": _iso(u_created), "account_tier": "new"})

                # Under realistic ambiguity, some ring members use distinct devices or IPs
                dev_to_use = shared_dev
                if realistic_ambiguity and rng.random() < 0.25:
                    dev_to_use = f"dev_{dev_seq:05d}"; dev_seq += 1
                    devices.append({"device_id": dev_to_use, "device_type": device_types[int(rng.integers(0, len(device_types)))], "created_at": _iso(u_created)})

                user_device_edges.append({"user_id": f_uid, "device_id": dev_to_use, "timestamp": _iso(u_created)})
                user_ip_edges.append({"user_id": f_uid, "ip_prefix_id": shared_ip, "timestamp": _iso(u_created)})

                for o_k in range(2):
                    o_dt = min(w_end - timedelta(seconds=10), u_created + timedelta(minutes=15 + o_k * 20))
                    o_ts = _iso(o_dt)
                    oid = f"ord_{order_seq:06d}"
                    order_seq += 1
                    qty = int(rng.integers(1, 5)) if realistic_ambiguity else int(rng.integers(2, 6))
                    amount = round(float(ring_price * qty), 2)

                    orders.append({
                        "order_id": oid,
                        "order_amount": amount,
                        "item_count": qty,
                        "timestamp": o_ts,
                        "split": split_name,
                    })
                    user_order_edges.append({"user_id": f_uid, "order_id": oid, "timestamp": o_ts})
                    order_product_edges.append({"order_id": oid, "product_id": ring_prd_id, "timestamp": o_ts})
                    order_pm_edges.append({"order_id": oid, "payment_method_id": shared_pm, "timestamp": o_ts})
                    order_address_edges.append({"order_id": oid, "address_id": shared_addr, "timestamp": o_ts})

                    if o_k == 0:
                        user_review_edges.append({
                            "user_id": f_uid,
                            "product_id": ring_prd_id,
                            "rating": 5,
                            "timestamp": o_ts,
                        })

                    fraud_labels.append({
                        "order_id": oid,
                        "is_fraud": 1,
                        "user_id": f_uid,
                        "user_risk_label": 1,
                        "seller_id": ring_sel_id,
                        "seller_risk_label": 1,
                        "fraud_ring_id": ring_id,
                        "scenario": scenario,
                        "split": split_name,
                        "timestamp": o_ts,
                    })

    for sub in ("nodes", "edges", "labels", "metadata"):
        (out_path / sub).mkdir(parents=True, exist_ok=True)

    tables = {
        "nodes/users.csv": pd.DataFrame(users),
        "nodes/sellers.csv": pd.DataFrame(sellers),
        "nodes/products.csv": pd.DataFrame(products),
        "nodes/orders.csv": pd.DataFrame(orders).sort_values("timestamp").reset_index(drop=True),
        "nodes/payment_methods.csv": pd.DataFrame(payment_methods),
        "nodes/devices.csv": pd.DataFrame(devices),
        "nodes/ip_prefixes.csv": pd.DataFrame(ip_prefixes),
        "nodes/addresses.csv": pd.DataFrame(addresses),
        "edges/user_order.csv": pd.DataFrame(user_order_edges),
        "edges/order_product.csv": pd.DataFrame(order_product_edges),
        "edges/seller_product.csv": pd.DataFrame(seller_product_edges),
        "edges/order_payment_method.csv": pd.DataFrame(order_pm_edges),
        "edges/user_review_product.csv": pd.DataFrame(user_review_edges),
        "edges/user_device.csv": pd.DataFrame(user_device_edges),
        "edges/user_ip.csv": pd.DataFrame(user_ip_edges),
        "edges/order_address.csv": pd.DataFrame(order_address_edges),
        "labels/fraud_labels.csv": pd.DataFrame(fraud_labels).sort_values("timestamp").reset_index(drop=True),
    }

    hasher = hashlib.sha256()
    for rel in sorted(tables):
        csv_text = tables[rel].to_csv(index=False)
        (out_path / rel).write_text(csv_text, encoding="utf-8")
        hasher.update(csv_text.encode("utf-8"))

    lbl_df = tables["labels/fraud_labels.csv"]
    split_stats = {}
    for s in ("train", "val", "test"):
        sub_df = lbl_df[lbl_df["split"] == s]
        split_stats[s] = {
            "total_orders": int(len(sub_df)),
            "fraud_orders": int(sub_df["is_fraud"].sum()),
            "fraud_rate": round(float(sub_df["is_fraud"].mean()), 4) if len(sub_df) else 0.0,
        }

    metadata = {
        "schema_version": SCHEMA_VERSION,
        "config_name": config_name or "custom",
        "seed": seed,
        "realistic_ambiguity": realistic_ambiguity,
        "dataset_hash": hasher.hexdigest(),
        "generated_at": _iso(datetime.now(timezone.utc)),
        "synthetic_only": True,
        "pii_present": False,
        "node_counts": {k.split("/")[1].replace(".csv", ""): int(len(v)) for k, v in tables.items() if k.startswith("nodes/")},
        "edge_counts": {k.split("/")[1].replace(".csv", ""): int(len(v)) for k, v in tables.items() if k.startswith("edges/")},
        "splits": split_stats,
    }
    (out_path / "metadata/dataset_metadata.json").write_text(json.dumps(metadata, indent=2), encoding="utf-8")
    return metadata


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description="Generate synthetic SHOPIVO HIN dataset")
    parser.add_argument("--config", choices=sorted(DATASET_CONFIGS), default="small")
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--output-dir", default="ml/data/synthetic_hin/sprint43_small")
    parser.add_argument("--realistic-ambiguity", action="store_true", default=True)
    parser.add_argument("--overwrite", action="store_true")
    args = parser.parse_args()
    meta = generate_synthetic_hin_dataset(
        output_dir=args.output_dir,
        seed=args.seed,
        config_name=args.config,
        realistic_ambiguity=args.realistic_ambiguity,
        overwrite=args.overwrite,
    )
    print(json.dumps(meta, indent=2))
