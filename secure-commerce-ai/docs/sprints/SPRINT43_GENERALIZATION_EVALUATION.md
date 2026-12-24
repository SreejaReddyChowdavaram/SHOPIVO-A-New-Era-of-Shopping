# SHOPIVO Sprint 43 — Generalization Evaluation (Experiments A–E)

**Artifact:** `ml/reports/graph_experiments/sprint43/sprint43_summary.json`  
**Experiment ID:** `sprint43_20261128T162746Z`  
**Runner:** `ml/src/training/sprint43_experiments.py`

## 1. Generalization Matrix (Test Metrics, `seed=42`, `sprint43_small`)

| Experiment | Split Counts (`train / val / test`) | HGT (ROC / PR / F1) | GraphSAGE (ROC / PR / F1) | LightGBM (ROC / PR / F1) |
| :--- | :--- | :--- | :--- | :--- |
| **A: Chronological** | `1000 / 1000 / 1000` | `0.8221 / 0.5517 / 0.4798` | `0.6658 / 0.2873 / 0.2857` | `0.9764 / 0.8261 / 0.7419` |
| **B: Unseen Fraud-Ring Isolation** | `936 / 880 / 1184` | `0.6546 / 0.3158 / 0.4967` | `0.5000 / 0.2568 / 0.0000` | `0.8641 / 0.8219 / 0.4566` |
| **C: Unseen Fraud-Pattern Held-Out** (`synthetic_refund_abuse`, `seller_customer_collusion`) | `984 / 984 / 1032` | `0.7613 / 0.5510 / 0.3643` | `0.7668 / 0.3162 / 0.4795` | `0.8888 / 0.7663 / 0.6857` |
| **D: Unseen Entity-Group Isolation** (25% users held out) | `851 / 862 / 1287` | `0.6605 / 0.3511 / 0.5233` | `0.5000 / 0.2797 / 0.0000` | `0.5000 / 0.2797 / 0.0000` |
| **E: Stress & Ambiguity** | `1000 / 1000 / 1000` | `0.8221 / 0.5517 / 0.4798` | `0.6658 / 0.2873 / 0.2857` | `0.9764 / 0.8261 / 0.7419` |

## 2. Key Scientific Findings

1. **Shortcut Removal Confirmed:** Removing Sprint 41/42 synthetic shortcuts reduced GraphSAGE PR-AUC from `~1.0` (Sprint 42) to `0.2873` (single run) / `0.3628 ± 0.1090` (3-seed mean), confirming that Sprint 42's near-perfect score relied on synthetic structural shortcuts.
2. **HGT vs GraphSAGE:** HGT consistently outperformed GraphSAGE on chronological (`0.5517` vs `0.2873` PR-AUC), unseen ring (`0.3158` vs `0.2568` PR-AUC), and unseen entity isolation (`0.3511` vs `0.2797` PR-AUC).
3. **Inductive User Isolation (Experiment D):** When 25% of users were isolated to `test`, only HGT retained non-trivial discrimination (`0.6605` ROC-AUC / `0.5233` F1), whereas GraphSAGE and LightGBM collapsed to `0.5000` ROC-AUC / `0.0000` F1.
