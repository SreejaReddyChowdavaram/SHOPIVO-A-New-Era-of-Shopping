# SHOPIVO Sprint 44 — Hybrid Fusion Architecture & Explainability

**Module:** `ml/src/training/sprint44_fusion.py`

## 1. Evaluated Configurations
- **Baseline A (`lightgbm`):** `LGBMClassifier` on `5` point-in-time `order` tabular features.
- **Baseline B (`hgt`):** `HGTFraudClassifier` (`hidden=48, heads=2, layers=2`).
- **Baseline C (`graphsage`):** `HeteroGraphSAGEClassifier` (`hidden=48, layers=2`).
- **Experiment D (`hgt_emb_lgb`):** `LGBMClassifier` on `[5 tabular features + 48-dim HGT order embeddings]` (`53` dims), aligned by sorted `order_id`.
- **Experiment E (`sage_emb_lgb`):** `LGBMClassifier` on `[5 tabular features + 48-dim GraphSAGE order embeddings]` (`53` dims).
- **Experiment F (`calibrated_blend`):** Logistic Regression stacker fitted on `val` over `[LightGBM prob, Platt-calibrated HGT prob]`.

## 2. Fusion TreeSHAP Attribution (`seed=42`, `val` split `n=1,000`)
- **Tabular features (`5` dims):** `mean |SHAP| sum = 1.3939` (**`38.76%`** share)
- **Graph embedding (`48` dims):** `mean |SHAP| sum = 2.2019` (**`61.24%`** share)
- **Caveat:** TreeSHAP measures associative feature attribution in the fusion classifier, not causal proof; individual embedding dimensions are not semantically interpretable.
