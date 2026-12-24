# SHOPIVO — Sprint 40: GNN + HIN Implementation Gap Matrix

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 40  
**Date:** 2026-11-28

| Component | Existing Implementation | Evidence | Gap | Priority |
|---|---|---|---|---|
| **Dataset Engineering** | CSV export endpoint (`/admin/fraud/dataset/export`) & `dataset_loader.py`; `ml/data/` empty; `ds-sprint8-sim` has 120 rows | `AdminFraudController.java`, `dataset_loader.py`, `exp_*/experiment_report.json` | No multi-entity relational snapshot/event dataset or synthetic HIN fraud-ring generator | **P0 (Critical)** |
| **Label Engineering** | `FraudTrustedLabel`, `FraudAdjudicationHistory`, `trusted_label_manager.py` | `V39`, `V44`, `TrustedLabelServiceImpl.java` | Labels are order-level only; no user/seller/ring-level labels or temporal label-cutoff enforcement on graph edges | **P0 (Critical)** |
| **HIN Construction** | Relational tables exist (`users`, `orders`, `products`, `payments`, `addresses`, `reviews`, `user_login_events`) | `V1`–`V28` migrations, `UserLoginEvent.java` | No `HeteroData` graph builder, no normalized `Device`/`Session`/`PaymentToken`/`AddressHash` nodes, no typed edge extraction | **P0 (Critical)** |
| **Graph Storage** | PostgreSQL relational tables only | `application.yml`, `V1`–`V51` | No graph snapshot store (Parquet/PyG `.pt` artifacts) or adjacency table for fast neighborhood lookup | **P1 (High)** |
| **Graph Sampling** | None | `ml/src/` has tabular splitters only | No inductive neighbor sampling (`NeighborLoader` / HGT mini-batch) with strict `timestamp <= t_i` leakage prevention | **P0 (Critical)** |
| **Graph Features** | 5 tabular point-in-time groups (`core_transaction`, `customer_behavioral`, `velocity`, `temporal`, `merchant_aggregates`) | `advanced_research_features.py` | No structural node features (degree, PageRank, shared-IP/device/address fan-out, bipartite centrality) or learned GNN embeddings | **P1 (High)** |
| **GNN Architecture** | None (`torch`, `torch_geometric`, `dgl` absent) | `ml/requirements.txt`, `ml/inference/requirements-inference.txt` | No heterogeneous GNN model (`HGT` / `R-GCN` / `HAN` / hetero `GraphSAGE`) implemented | **P0 (Critical)** |
| **Training** | Tabular `sklearn`/`lightgbm` trainer (`ml/train.py`, `experiment_runner.py`) | `ml/train.py`, `advanced_research_features.py` | No PyTorch/PyG training loop, focal/weighted BCE loss, inductive temporal split, or GPU/CPU reproducible seed harness | **P0 (Critical)** |
| **Evaluation** | Tabular metrics (`ROC-AUC`, `PR-AUC`, `F1`, `Brier`, `Recall@P`) | `advanced_research_eval.py`, `model_comparison.csv` | Missing `Precision@K`, `Recall@K`, ring-detection rate, and minimum-positive test-split guards | **P1 (High)** |
| **Inference** | FastAPI tabular v1.0.0 (`16` features, `extra="forbid"`, disabled by default) | `ml/inference/app/schemas/fraud.py`, `DisabledFraudModelScoringService.java` | No graph neighborhood context / embedding lookup or v2.0.0 graph-aware inference endpoint | **P1 (High)** |
| **Explainability** | SHAP & permutation importance on tabular features | `ml/src/evaluation/explainability.py` | No subgraph/attention/edge-importance explainability (`GNNExplainer` / HGT attention weights / ring path trace) | **P2 (Medium)** |
| **Integration** | `HttpFraudMlInferenceClient`, `ShadowEvaluationServiceImpl`, `CanaryAndHybridServiceImpl` (all disabled) | `application.yml`, `FraudMlInferenceProperties.java` | Backend `FraudFeatureExtractor` extracts only 16 tabular numbers; no graph-context payload or shadow comparison for GNN scores | **P2 (Medium)** |
| **Monitoring** | `MlMonitoringServiceImpl`, `drift_detector.py`, `ShadowMlMetricsTracker` | `V43`, `ml/src/monitoring/` | No graph structural drift (node degree shift, new-entity cold-start rate, embedding drift) | **P2 (Medium)** |
| **Dashboard** | `FraudIntelligence.jsx` tabular KPIs & alerts | `frontend/src/pages/admin/FraudIntelligence.jsx` | No interactive fraud-ring / entity-relationship graph visualization or subgraph evidence panel | **P2 (Medium)** |
