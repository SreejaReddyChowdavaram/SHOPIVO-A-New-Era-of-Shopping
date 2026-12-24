# SHOPIVO Sprint 44 — Fusion Generalization Evaluation

**Experiment ID:** `sprint44_20261128T165338Z` (`seed=42`, `sprint43_small`)  
*Note: Generalization splits use `LayerNormHeteroGraphSAGE` for GraphSAGE comparisons.*

## 1. Generalization Matrix (ROC-AUC / PR-AUC / F1)

| Experiment & Setting | LightGBM | HGT | LayerNorm GraphSAGE | HGT Emb + LGB | GraphSAGE Emb + LGB |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **A: Chronological** *(Temporally Inductive)* | `0.9764 / 0.8261 / 0.7419` | `0.9170 / 0.8907 / 0.8177` | `0.9734 / 0.8645 / 0.7442` | **`1.0000 / 1.0000 / 1.0000`** | `0.8995 / 0.8621 / 0.7882` |
| **B: Unseen Fraud-Ring Isolation** *(Inductive Rings)* | `0.8641 / 0.8219 / 0.4566` | `0.6087 / 0.4964 / 0.1000` | `0.8012 / 0.5217 / 0.4196` | **`0.9883 / 0.9875 / 0.9201`** | `0.9888 / 0.9605 / 0.6624` |
| **C: Unseen Fraud-Pattern Held-Out** *(Inductive Patterns)* | `0.8888 / 0.7663 / 0.6857` | `0.8242 / 0.4922 / 0.3481` | `0.9673 / 0.8708 / 0.6908` | **`0.9965 / 0.9729 / 0.8539`** | `0.9755 / 0.9325 / 0.8982` |
| **D: Unseen Entity-Group Isolation** *(25% Users Isolated)* | `0.5000 / 0.2797 / 0.0000` | **`0.5556 / 0.4763 / 0.0000`** | `0.4066 / 0.2346 / 0.0000` | `0.5000 / 0.2797 / 0.0000` | `0.5000 / 0.2797 / 0.0000` |

## 2. Key Insights
- **Unseen Rings (B) & Unseen Patterns (C):** `HGT Emb + LightGBM` improved PR-AUC over `LightGBM` by `+0.1656` on unseen rings (`0.8219 -> 0.9875`) and `+0.2066` on unseen patterns (`0.7663 -> 0.9729`).
- **Unseen Entity Isolation (D):** When 25% of users have zero prior history in `train`/`val`, only standalone `HGT` retained above-random ranking (`0.5556` ROC-AUC / `0.4763` PR-AUC), while tree-based fusion collapsed to `0.5000` ROC-AUC (`0.0000` F1 at `val` threshold).
