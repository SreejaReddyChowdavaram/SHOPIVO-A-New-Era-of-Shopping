# SHOPIVO Sprint 45 — 30,000-Order Scalability Benchmark

**Experiment ID:** `sprint45_20261129T044158Z`  
**Dataset:** `ml/data/synthetic_hin/sprint45_large_30k/` (`10,000` train / `10,000` val / `10,000` test, `seed=42`)

| Model | ROC-AUC | PR-AUC | F1 | Precision | Recall | Train Time | Test Inf / Emb Time |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| **LightGBM** | `0.9930` | `0.9427` | `0.9139` | `0.8415` | `1.0000` | `66.62 ms` | — |
| **HGT (18 epochs)** | `0.9208` | `0.7350` | `0.6183` | `0.7660` | `0.5183` | `36,931.08 ms` | `426.36 ms` |
| **LayerNorm GraphSAGE (18 epochs)** | `0.9772` | `0.9108` | `0.8312` | `0.9679` | `0.7283` | `11,384.93 ms` | `167.45 ms` |
| **HGT Emb + LightGBM** | **`0.9998`** | **`0.9987`** | **`0.9937`** | `0.9975` | `0.9900` | `100.58 ms` *(fusion)* | `1,225.12 ms` *(emb)* + `9.07 ms` |
| **GraphSAGE Emb + LightGBM** | `0.9996` | `0.9984` | `0.9713` | `1.0000` | `0.9442` | `197.66 ms` *(fusion)* | `572.25 ms` *(emb)* + `8.19 ms` |

- `LayerNorm GraphSAGE` trained `3.2x` faster than `HGT` (`11.38s` vs `36.93s`) and achieved `0.9108` PR-AUC standalone (`0.9984` fused with LightGBM).
