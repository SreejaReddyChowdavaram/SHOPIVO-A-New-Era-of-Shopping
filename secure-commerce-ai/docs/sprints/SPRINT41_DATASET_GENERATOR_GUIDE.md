# SHOPIVO — Sprint 41: Synthetic HIN Dataset Generator Guide

## Quick Usage

```python
import sys
sys.path.insert(0, "ml")

from src.data.hin_dataset_generator import generate_synthetic_hin_dataset
from src.graph.hin_builder import build_hin_graph, build_split_snapshots, load_hin_tables

# 1. Generate dataset (overwrite=False prevents accidental clobbering)
metadata = generate_synthetic_hin_dataset(
    output_dir="ml/data/synthetic_hin",
    seed=42,
    overwrite=True,
)

# 2. Build point-in-time train/val/test graph snapshots
snapshots = build_split_snapshots("ml/data/synthetic_hin")
train_graph, train_mappings = snapshots["train"]
```

## Fraud Scenarios Simulated

`multi_account_ring`, `seller_customer_collusion`, `shared_device_ring`, `shared_ip_prefix_ring`, `shared_address_ring`, `transaction_cluster`, `coordinated_review_ring`, `suspicious_seller_cluster`, `abnormal_velocity_spike`, `synthetic_refund_abuse`.

## Optional PyTorch Geometric Installation (Research Only)

```bash
pip install -r ml/requirements-graph.txt
```

`ml/inference/requirements-inference.txt` remains untouched so the production inference container stays minimal.
