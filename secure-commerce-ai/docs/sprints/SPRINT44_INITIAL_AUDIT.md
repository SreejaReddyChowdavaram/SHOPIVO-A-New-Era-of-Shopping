# SHOPIVO Sprint 44 — Initial Audit of Sprint 43

**Audit Date:** 2026-11-28  
**Audited Experiment:** `sprint43_20261128T162746Z` (`ml/reports/graph_experiments/sprint43/sprint43_summary.json`)  
**Audited Dataset:** `ml/data/synthetic_hin/sprint43_small` (`SCHEMA_VERSION = "hin-1.1.0"`, `dataset_hash = a29f77d726c9f9f6eb4a933fe42376f724845df7dbb1e22306ddc7857f2ea57a`)

## 1. Dataset & Split Methodology
- `sprint43_small` contains `3,000` orders (`1,000` train / `1,000` val / `1,000` test, `12.0%` fraud rate each) across `8` node types and `8` directed relation types (plus reverse edges).
- `realistic_ambiguity=True` removed Sprint 41/42 shortcuts (`25%` normal infra sharing, overlapping `region_risk_score`, uniform IDs, `8/8` leakage checks `PASS`).
- Chronological point-in-time snapshots (`build_split_snapshots`) filter orders and edges by split cutoff timestamps.

## 2. Model Architectures & Training Configuration
- **HGT (`HGTFraudClassifier`):** Linear input projection per node type, `num_layers` `HGTConv` layers with **per-node-type `LayerNorm`** and residual connections, `ReLU`, `Dropout`, linear classifier.
- **HeteroGraphSAGE (`HeteroGraphSAGEClassifier`):** Linear input projection per node type, `HeteroConv` wrapping `SAGEConv((-1, -1), hidden_channels)` (`aggr="mean"`), residual connections, **`ReLU` + `Dropout`, NO `LayerNorm`**.
- **LightGBM:** `LGBMClassifier(n_estimators=100, learning_rate=0.05, num_leaves=15, class_weight="balanced")` on `order` node tabular features only (`5` features).
- **Training (`train_graph_model`):** `BCEWithLogitsLoss(pos_weight=neg/pos)` (~`7.33`), `AdamW`, no gradient clipping, no LR scheduler, early stopping on `val_pr_auc`, threshold grid search `[0.1..0.9]` on `val` F1.

## 3. Observed Seed Variance & Weaknesses
1. **HGT Instability:** Across seeds `(42, 123, 2026)`, HGT `PR-AUC` varied from `0.4159` (`seed=2026`) to `0.9632` (`seed=123`) (`mean=0.7116, std=0.2256`), and `F1` varied from `0.2979` to `0.8796`.
2. **GraphSAGE Degradation:** Under `realistic_ambiguity=True`, GraphSAGE `PR-AUC` dropped to `0.3628 ± 0.1090` (`ROC-AUC 0.6901 ± 0.0807`), with high `log_loss` (`1.67`–`3.99`) and saturated probabilities (`0.0` / `1.0`). Lack of `LayerNorm` and unnormalized mean aggregation over mixed-scale node types are primary architectural suspects.
3. **Tabular vs Graph:** LightGBM achieved `0.8261 ± 0.0000` `PR-AUC` chronologically, but collapsed to `0.5000` `ROC-AUC` in Experiment D (unseen user isolation), where HGT retained `0.6605` `ROC-AUC` / `0.5233` `F1`.
4. **Compute & Sampling:** `NeighborLoader` is unavailable locally (`ImportError: pyg-lib or torch-sparse`); pure-PyTorch `sample_hetero_subgraph` works (`0.48 MB` peak traced memory) but took `122.27s` on `small`.
