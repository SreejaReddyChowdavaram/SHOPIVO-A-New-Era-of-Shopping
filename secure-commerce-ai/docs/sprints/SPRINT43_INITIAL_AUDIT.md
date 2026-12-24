# SHOPIVO — Sprint 43: Initial Audit of Sprint 41 & Sprint 42

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 43  
**Date:** 2026-11-28

---

## 1. Audited Components

- `ml/src/data/hin_dataset_generator.py` (Sprint 41)
- `ml/src/graph/hin_builder.py` (Sprint 41)
- `ml/src/models/graph/hgt_fraud_model.py`, `hetero_graphsage_model.py`, `graph_model_utils.py` (Sprint 42)
- `ml/src/training/graph_training.py` (Sprint 42)
- `ml/reports/graph_experiments/gexp_20261128T154755Z_s42/benchmark_comparison.json`

## 2. Root-Cause Findings Behind Sprint 42's `1.0000` GraphSAGE Score

1. **Zero Normal Infrastructure Sharing (Shortcut #1):** In Sprint 41's `hin_dataset_generator.py`, normal users received strictly 1-to-1 `dev_n_i`, `ip_n_i`, `addr_n_i`, and `pm_n_i` entities (`order_sharing_count` for normal addresses was much lower or isolated per user), whereas fraud rings always had 4 users sharing 1 device, 1 IP prefix, 1 address, and 1 payment method. Any 2-hop GNN could trivially detect degree > 1 on `device`/`ip_prefix`/`address_hash` as fraud!
2. **Non-Overlapping Feature Distributions (Shortcut #2):** Normal `region_risk_score` was `[0.02, 0.25]` while fraud `region_risk_score` was `[0.75, 0.98]` — a clean linear separator on `ip_prefix` nodes.
3. **ID Prefix Convention (Shortcut #3):** Although node IDs are not fed into `.x`, synthetic IDs used `usr_f_` / `sel_f_` / `dev_f_` prefixes. In Sprint 43, all entity IDs should be uniform (`usr_`, `sel_`, `dev_`, `ip_`, `addr_`, `pm_`) without class-revealing prefixes.
4. **Small Sample Size (Shortcut #4):** `164` orders per split (`24` fraud) is too small to measure real-world generalization, unseen-pattern transfer, or perturbation robustness.
5. **No Multi-Seed / Tuning / Sampling / Explainability:** Sprint 42 ran a single seed (`42`), fixed 40 epochs (`HGT` under-tuned at `F1=0.6538`), full-graph only, with no leakage audit or subgraph explainability.
