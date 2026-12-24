# SHOPIVO Sprint 43 — Multi-Seed & Sampling Benchmark Report

**Experiment ID:** `sprint43_20261128T162746Z`  
**Artifact:** `ml/reports/graph_experiments/sprint43/sprint43_summary.json`  
**Environment:** Python `3.11.9`, PyTorch `2.5.1+cu121`, PyG `2.8.1`, Windows 11 (16 CPUs)  
**Dataset:** `ml/data/synthetic_hin/sprint43_small` (`small`, `realistic_ambiguity=True`, 3,000 orders)

## 1. Multi-Seed Benchmark (`seeds = [42, 123, 2026]`)

| Model | ROC-AUC (Mean ± Std) | PR-AUC (Mean ± Std) | F1 (Mean ± Std) | Recall@20 (Mean ± Std) |
| :--- | :--- | :--- | :--- | :--- |
| **LightGBM (Tabular)** | `0.9764 ± 0.0000` | `0.8261 ± 0.0000` | `0.7419 ± 0.0000` | `0.1667 ± 0.0000` |
| **HGT** | `0.8938 ± 0.0962` (`[0.7639, 0.9936]`) | `0.7116 ± 0.2256` (`[0.4159, 0.9632]`) | `0.6411 ± 0.2488` (`[0.2979, 0.8796]`) | `0.1528 ± 0.0197` |
| **HeteroGraphSAGE** | `0.6901 ± 0.0807` (`[0.5771, 0.7599]`) | `0.3628 ± 0.1090` (`[0.2551, 0.5121]`) | `0.3297 ± 0.1069` (`[0.2353, 0.4791]`) | `0.0778 ± 0.0587` |

## 2. Full-Graph vs Bounded k-Hop Subgraph Sampling (`HeteroGraphSAGE`, `seed=42`)

- **PyG `NeighborLoader` Status:** Unavailable in local environment (`ImportError: 'NeighborSampler' requires either 'pyg-lib' or 'torch-sparse'`).
- **Fallback Implemented:** Pure-PyTorch `sample_hetero_subgraph` (`num_hops=2`, `fanout=[15, 10]`, `batch_size=128`).

| Mode | ROC-AUC | PR-AUC | F1 | Train Time | Peak Traced Memory |
| :--- | ---: | ---: | ---: | ---: | ---: |
| **Full-Graph (`seed=42`)** | `0.5771` | `0.2551` | `0.2353` | `15.01s` | N/A |
| **Sampled 2-Hop (`seed=42`)** | `0.7366` | `0.2282` | `0.3349` | `122.27s` | `0.48 MB` |

## 3. Safety State

- `ml_scoring_enabled: false`
- `shadow_scoring_enabled: false`
- `rule_based_engine_authoritative: true`
- `live_payments_enabled: false`
