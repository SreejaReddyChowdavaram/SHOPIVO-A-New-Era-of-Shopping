# SHOPIVO — Sprint 41: Synthetic Multi-Entity Fraud Dataset + HIN Graph Foundation

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 41  
**Date:** 2026-11-28  
**Verdict:** **PASS** (Synthetic multi-entity HIN dataset generator, leakage-safe HIN graph builder, `Precision@K`/`Recall@K` evaluation metrics, research-only graph dependency manifest, and 7 new Sprint 41 tests implemented and verified; no GNN training implemented, no ML scoring activated, `securecommerce` untouched).

---

## 1. Implementation Summary

- **`ml/src/data/hin_dataset_generator.py`:** Reproducible (`seed=42`) synthetic marketplace dataset generator producing 8 entity types, 8 typed edge tables, chronological `train`/`val`/`test` splits (`[T0, T0+30d)`, `[T0+30d, T0+45d)`, `[T0+45d, T0+60d)`), and 10 coordinated fraud-ring scenarios.
- **`ml/src/graph/hin_builder.py`:** Deterministic, point-in-time HIN graph builder (`build_hin_graph`, `build_split_snapshots`, `validate_hin_tables`) supporting PyTorch Geometric `HeteroData` when `torch_geometric` is installed and a PyG-compatible `HeteroGraphData` fallback otherwise.
- **`ml/src/evaluation/advanced_research_eval.py`:** Added `compute_precision_recall_at_k` with deterministic tie handling and edge-case guards (empty inputs, `k <= 0`, `NaN`/`Inf`, zero positives).
- **`ml/requirements-graph.txt`:** Isolated research-only graph dependencies (`torch>=2.3.0`, `torch-geometric>=2.5.0`, `networkx>=3.2.0`), keeping `ml/inference/requirements-inference.txt` unaffected.

## 2. Generated Dataset Dimensions (`ml/data/synthetic_hin/`, `seed=42`)

- **Nodes (`1,286` total):** `users` (`156`), `sellers` (`33`), `products` (`89`), `orders` (`492`), `payment_methods` (`129`), `devices` (`129`), `ip_prefixes` (`129`), `addresses` (`129`).
- **Forward Edges (`2,178` total; `4,356` with reverse edges):** `user_order` (`492`), `order_product` (`492`), `seller_product` (`89`), `order_payment_method` (`492`), `user_review_product` (`149`), `user_device` (`156`), `user_ip` (`156`), `order_address` (`492`).
- **Splits:** `train` (`164` orders, `24` fraud, `0.1463`), `val` (`164` orders, `24` fraud, `0.1463`), `test` (`164` orders, `24` fraud, `0.1463`).

## 3. Verification & Safety

- `pytest ml/tests/test_sprint41_hin_and_graph.py -v`: **7 passed** (`30.25s`).
- `pytest ml/tests -q`: **71 passed** (`72.45s`).
- `pytest ml/inference/tests -q`: **14 passed** (`19.10s`).
- Production `securecommerce` untouched, no commit/push/deploy, ML scoring inactive.
