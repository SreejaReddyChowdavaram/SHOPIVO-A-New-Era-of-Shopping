# SHOPIVO Sprint 44 — GraphSAGE Failure Analysis

**Module:** `ml/src/training/sprint44_experiments.py` (`LayerNormHeteroGraphSAGE`, `run_graphsage_failure_analysis`)

## 1. Root Cause Identified
Comparing `HeteroGraphSAGEClassifier` (Sprint 42/43) against `LayerNormHeteroGraphSAGE` (adding per-node-type `LayerNorm(hidden_channels)` after each `HeteroConv`+residual step) on `sprint43_small` (`seed=42`):

| Variant | Val PR-AUC | Final Train Loss | Final Val Loss | Test ROC-AUC | Test PR-AUC | Test F1 | Test Log Loss |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **Original GraphSAGE (no `LayerNorm`)** | `0.3981` | `95.8946` | `82.3370` | `0.7941` | `0.4111` | `0.5551` | `1.5459` |
| **`LayerNormHeteroGraphSAGE`** | **`0.8851`** | **`0.6200`** | **`0.4145`** | **`0.8925`** | **`0.7603`** | **`0.6769`** | **`0.3334`** |

## 2. Diagnostic Evidence
1. **Unbounded Activation / Norm Explosion:** Without `LayerNorm`, `HeteroGraphSAGEClassifier` validation embeddings exploded to `mean_l2_norm = 7,046.50` (`std = 4,881.12`), causing `BCEWithLogitsLoss` to stall at `95.89` train / `82.34` val and logits to saturate.
2. **Relation Ablations on Original GraphSAGE:**
   - `graph_disabled`: `ROC-AUC = 0.4989`, `PR-AUC = 0.1200`, `F1 = 0.0000`.
   - `without_payment_method`: `ROC-AUC = 0.5887`, `PR-AUC = 0.1721`, `F1 = 0.1410`.
   - `without_address_hash`: `ROC-AUC = 0.7280`, `PR-AUC = 0.2626`, `F1 = 0.4176`.
3. **Conclusion:** The GraphSAGE architecture itself is viable when normalized (`LayerNorm` raised Test PR-AUC from `0.4111` to `0.7603`); Sprint 43's collapse was caused by missing per-node-type normalization under ambiguous heterogeneous degrees.
