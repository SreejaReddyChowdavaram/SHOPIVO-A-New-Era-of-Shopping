# SHOPIVO Sprint 45 — Cold-Start Results (Seen vs Unseen)

**Artifact:** `ml/reports/graph_experiments/sprint45/sprint45_summary.json` (`cold_start_matrix_8_scenarios`)

| Scenario | LightGBM (`ROC / PR / F1`) | HGT (`ROC / PR / F1`) | LayerNorm GraphSAGE (`ROC / PR / F1`) | HGT Emb + LGB (`ROC / PR / F1`) |
| :--- | :--- | :--- | :--- | :--- |
| `S1_chronological` | `0.9764 / 0.8261 / 0.7419` | `0.9648 / 0.8822 / 0.8186` | `0.8021 / 0.5925 / 0.3980` | **`0.9847 / 0.9604 / 0.9345`** |
| `S2_unseen_user_25pct` *(overall)* | `0.5000 / 0.2797 / 0.0000` | `0.5505 / 0.2875 / 0.0000` | `0.2500 / 0.1877 / 0.0000` | `0.5000 / 0.2797 / 0.0000` |
| `S3_unseen_user_50pct` *(overall)* | `0.5000 / 0.1962 / 0.0000` | `0.5591 / 0.2067 / 0.0000` | `0.2486 / 0.1265 / 0.0000` | `0.5000 / 0.1962 / 0.0000` |
| `S4_unseen_device_25pct` *(overall)* | `0.5000 / 0.2502 / 0.0000` | `0.5529 / 0.2591 / 0.0000` | `0.2524 / 0.1660 / 0.0000` | `0.5000 / 0.2502 / 0.0000` |
| `S5_combined_user_device_25pct` | `0.5000 / 0.2426 / 0.0000` | `0.5565 / 0.2534 / 0.0000` | `0.2496 / 0.1602 / 0.0000` | `0.5000 / 0.2426 / 0.0000` |
| `S6_cold_start_feature_degradation` | `0.5000 / 0.2797 / 0.0000` | `0.5553 / 0.2899 / 0.0000` | `0.2496 / 0.1876 / 0.0000` | `0.5000 / 0.2797 / 0.0000` |
| `S7_cold_start_graph_degradation` | `0.5000 / 0.2797 / 0.0000` | `0.5127 / 0.2701 / 0.0000` | `0.4198 / 0.2314 / 0.0000` | `0.5000 / 0.2797 / 0.0000` |
| `S8_infra_sharing_shift` | `0.9764 / 0.8261 / 0.7419` | `0.8842 / 0.5987 / 0.4884` | `0.8039 / 0.5946 / 0.3844` | **`1.0000 / 0.9999 / 0.9917`** |

- Under `S8_infra_sharing_shift` (where normal users share devices more heavily at test time), `HGT Emb + LightGBM` maintained `0.9999` PR-AUC (`ECE=0.0090`), whereas standalone HGT dropped from `0.8822` to `0.5987` PR-AUC.
- In S2–S7, `unseen_entities` had `ROC=0.5080–0.5586` for HGT and `0.5000` for LightGBM/Fusion due to the sorted-ID positive depletion in `train`/`val` noted in `SPRINT45_COLD_START_EXPERIMENTS.md`.
