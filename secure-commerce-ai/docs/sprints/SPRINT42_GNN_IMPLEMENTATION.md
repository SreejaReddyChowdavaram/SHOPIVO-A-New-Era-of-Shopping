# SHOPIVO — Sprint 42: Heterogeneous Graph Neural Network Implementation

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 42  
**Date:** 2026-11-28  
**Verdict:** **PASS** (First genuine PyTorch Geometric message-passing GNN models — `HGTFraudClassifier` and `HeteroGraphSAGEClassifier` — implemented, trained on chronological synthetic HIN snapshots, benchmarked against tabular `LightGBM`, and verified via 75 ML + 14 Inference tests; live ML inference remains disabled and rule-based fraud engine remains authoritative).

---

## 1. Modules Implemented

- `ml/src/models/graph/graph_model_utils.py`: Deterministic seeding (`set_graph_seed`), `get_input_dims`, `extract_order_split_mask`, `extract_order_features_for_tabular`.
- `ml/src/models/graph/hgt_fraud_model.py`: `HGTFraudClassifier` using `torch_geometric.nn.HGTConv`.
- `ml/src/models/graph/hetero_graphsage_model.py`: `HeteroGraphSAGEClassifier` using `torch_geometric.nn.HeteroConv` + `SAGEConv((-1, -1), hidden_channels)`.
- `ml/src/training/graph_training.py`: Full-graph inductive temporal training (`BCEWithLogitsLoss` with class-imbalance `pos_weight`, validation early stopping, validation-only threshold selection, LightGBM tabular baseline, and artifact saving under `ml/reports/graph_experiments/`).
- `ml/tests/test_sprint42_gnn_models.py`: 4 unit/integration tests covering forward passes, loss decrease, determinism, split leakage isolation, and end-to-end benchmark artifacts.

## 2. Environment & Dependency Changes

- Installed `torch-geometric 2.8.1` locally alongside `torch 2.5.1+cu121`, `lightgbm 4.7.0`, `scikit-learn 1.8.0`, `numpy 2.4.4`, `pandas 3.0.3`.
- `ml/inference/requirements-inference.txt` and `ml/inference/Dockerfile` were **not** modified.

## 3. Safety Confirmation

- Research-only execution on `ml/data/synthetic_hin/` (`seed=42`).
- Production `securecommerce` untouched, no commit/push/deploy, ML/shadow/canary/hybrid scoring disabled.
