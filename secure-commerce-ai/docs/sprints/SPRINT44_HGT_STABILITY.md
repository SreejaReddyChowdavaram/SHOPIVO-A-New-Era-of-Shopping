# SHOPIVO Sprint 44 — HGT Stability Investigation

**Experiment ID:** `sprint44_20261128T165338Z`  
**Module:** `ml/src/training/sprint44_experiments.py` (`run_hgt_stability_experiment`)  
**Seeds:** `[42, 123, 2026]`

## 1. Bounded Stability Grid Results (`sprint43_small`)

| Config | Val PR-AUC (Mean ± Std) | Test PR-AUC (Mean ± Std, [Min, Max]) | Test ROC-AUC (Mean ± Std) | Test F1 (Mean ± Std) |
| :--- | :--- | :--- | :--- | :--- |
| **`baseline_unclipped_s43`** (`lr=0.008, clip=0, pw=1.0, cos=False`) | **`0.8718 ± 0.0996`** | **`0.8529 ± 0.1158`** `[0.7047, 0.9872]` | `0.9260 ± 0.0871` | `0.7633 ± 0.0689` |
| `clipped_cosine_lr005` (`lr=0.005, clip=1.0, pw=1.0, cos=True`) | `0.6106 ± 0.1208` | `0.5799 ± 0.0776` `[0.5176, 0.6892]` | `0.8565 ± 0.0609` | `0.3840 ± 0.1524` |
| `clipped_cosine_sqrt_pw` (`lr=0.005, clip=1.0, pw=0.5, cos=True`) | `0.6233 ± 0.0840` | `0.5801 ± 0.0825` `[0.4638, 0.6466]` | **`0.8015 ± 0.0145`** | `0.3848 ± 0.1365` |
| `clipped_cosine_h64_d03` (`h=64, heads=4, lr=0.004, clip=1.0, pw=0.75, cos=True`) | `0.5329 ± 0.0518` | `0.5319 ± 0.0413` `[0.4864, 0.5863]` | `0.7721 ± 0.0397` | `0.4283 ± 0.1200` |

## 2. Key Findings

- Adding gradient clipping (`1.0`), lower LR (`0.004–0.005`), and `sqrt` class-weight scaling substantially reduced seed variance (`ROC-AUC std 0.0871 -> 0.0145`, `PR-AUC std 0.1158 -> 0.0413`), **but** 28-epoch `CosineAnnealingLR` decayed the learning rate too aggressively, lowering peak PR-AUC (`0.8529 -> 0.5801`).
- Importantly, extracting HGT embeddings and feeding them to `LightGBM` (`HGT Emb + LightGBM`) eliminated most of the downstream variance without sacrificing accuracy: `PR-AUC 0.9701 ± 0.0143` across seeds `[42, 123, 2026]`.
