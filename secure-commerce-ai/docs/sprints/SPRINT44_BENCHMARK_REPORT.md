# SHOPIVO Sprint 44 — Multi-Seed & Pipeline Benchmark Report

**Experiment ID:** `sprint44_20261128T165338Z`  
**Artifact:** `ml/reports/graph_experiments/sprint44/sprint44_summary.json`  
**Environment:** Python `3.11.9`, PyTorch `2.5.1+cu121`, PyG `2.8.1`, Windows 11 (16 CPUs)

## 1. Multi-Seed Comparison (`sprint43_small`, `seeds = [42, 123, 2026]`)

| Model | PR-AUC (Mean ± Std) | ROC-AUC (Mean ± Std) | F1 (Mean ± Std) | Precision | Recall |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **LightGBM (Tabular)** | `0.8261 ± 0.0000` | `0.9764 ± 0.0000` | `0.7419 ± 0.0000` | `0.7188` | `0.7667` |
| **HGT** | `0.7658 ± 0.1585` (`[0.5460, 0.9135]`) | `0.9054 ± 0.0894` | `0.6465 ± 0.2026` | `0.6843` | `0.6695` |
| **GraphSAGE (Unnormalized)** | `0.4669 ± 0.1373` (`[0.3208, 0.6508]`) | `0.8070 ± 0.0685` | `0.5010 ± 0.0212` | `0.4455` | `0.6861` |
| **HGT Emb + LightGBM** | **`0.9701 ± 0.0143`** (`[0.9522, 0.9872]`) | **`0.9943 ± 0.0032`** | **`0.8961 ± 0.0556`** | **`0.9792`** | **`0.8333`** |
| **GraphSAGE Emb + LightGBM** | `0.9368 ± 0.0027` (`[0.9341, 0.9404]`) | `0.9909 ± 0.0008` | `0.8417 ± 0.0179` | `0.8989` | `0.7944` |
| **Calibrated HGT + LGB Blend** | `0.8713 ± 0.0787` (`[0.7623, 0.9449]`) | `0.9645 ± 0.0305` | `0.8014 ± 0.0544` | `0.8629` | `0.7556` |

## 2. Safety Verification
- `ml_scoring_enabled: false`, `shadow_scoring_enabled: false`, `canary_scoring_enabled: false`, `hybrid_production_scoring_enabled: false`, `rule_based_engine_authoritative: true`, `live_payments_enabled: false`.
