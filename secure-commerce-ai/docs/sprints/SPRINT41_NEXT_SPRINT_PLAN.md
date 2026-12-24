# SHOPIVO — Sprint 41: Next Sprint Plan (Sprint 42)

**Target:** **Sprint 42 — Offline HGT & GraphSAGE Training Pipeline + Baseline Comparison**

1. Install/verify `torch_geometric` in the offline research environment (`ml/requirements-graph.txt`).
2. Implement an offline HGT (`HGTConv`) and `to_hetero(GraphSAGE)` inductive training script (`ml/src/training/gnn_trainer.py`) consuming `build_split_snapshots("ml/data/synthetic_hin")`.
3. Benchmark HGT vs `to_hetero(GraphSAGE)` vs tabular `LightGBM` using `ROC-AUC`, `PR-AUC`, `Precision@K`, `Recall@K`, and `Brier` calibration.
4. Keep live ML inference, shadow scoring, canary scoring, and hybrid scoring **disabled**.
