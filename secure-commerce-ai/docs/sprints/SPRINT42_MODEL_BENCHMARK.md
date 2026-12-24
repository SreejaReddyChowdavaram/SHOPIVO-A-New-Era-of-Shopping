# SHOPIVO — Sprint 42: Offline Model Benchmark (`gexp_20261128T154755Z_s42`)

**Dataset:** `ml/data/synthetic_hin/` (`seed=42`, `164` train / `164` val / `164` test orders; `24` fraud positives per split).  
**Artifacts:** `ml/reports/graph_experiments/gexp_20261128T154755Z_s42/` (`checkpoints/hgt_best.pt`, `checkpoints/graphsage_best.pt`, `benchmark_comparison.json`).

## Test-Split Results (Threshold Selected Strictly on Validation Set)

| Model | Val Th | Train (ms) | Test Inf (ms) | ROC-AUC | PR-AUC | F1 | Precision | Recall | Spec | Brier | P@10 | R@10 | P@20 | R@20 | CM (`tn/fp/fn/tp`) |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| **HGT** | `0.65` | `2310.36` | `21.73` | `0.9476` | `0.8370` | `0.6538` | `0.6071` | `0.7083` | `0.9214` | `0.1703` | `1.0` | `0.4167` | `0.80` | `0.6667` | `129/11/7/17` |
| **HeteroGraphSAGE** | `0.50` | `3038.92` | `25.04` | `1.0000` | `1.0000` | `0.9600` | `0.9231` | `1.0000` | `0.9857` | `0.0090` | `1.0` | `0.4167` | `1.00` | `0.8333` | `138/2/0/24` |
| **LightGBM** | `0.10` | `1724.31` | `1.36` | `0.9829` | `0.9028` | `0.8837` | `1.0000` | `0.7917` | `1.0000` | `0.0303` | `1.0` | `0.4167` | `0.95` | `0.7917` | `140/0/5/19` |

## Limitations

- Synthetic dataset (`164` test orders, `24` positives); does **not** demonstrate real-world production fraud performance.
- `HGT` at 40 epochs with `lr=0.01` underperformed `HeteroGraphSAGE` and `LightGBM` and needs hyperparameter/learning-rate tuning on larger synthetic/real graphs in Sprint 43.
