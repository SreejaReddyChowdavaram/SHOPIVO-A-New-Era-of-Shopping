# SHOPIVO Sprint 44 — Next Sprint Plan (Recommended)

Based on Sprint 43 empirical findings (`sprint43_20261128T162746Z`):

1. **Graph + Tabular Feature Fusion & Probability Calibration:**
   - LightGBM achieved `0.8261` PR-AUC with zero variance on chronological splits, while HGT achieved `0.7116 ± 0.2256` (peaking at `0.9632` PR-AUC) and uniquely generalized to unseen user groups (`0.6605` ROC-AUC vs `0.5000` for LightGBM/GraphSAGE in Experiment D).
   - Sprint 44 should evaluate calibrated HGT probability outputs (temperature scaling / Platt scaling) and a hybrid HGT-embedding + LightGBM fusion model.
2. **Stabilize HGT Seed Variance:**
   - HGT PR-AUC ranged from `0.4159` (`seed=2026`) to `0.9632` (`seed=123`). Investigate cosine LR scheduling, gradient clipping, and LayerNorm to reduce seed variance.
3. **Scale to `medium` (15,000 orders) & `large` (30,000 orders):**
   - Install `pyg-lib` / `torch-sparse` (or optimize vectorized pure-PyTorch batch sampling) so `NeighborLoader` mini-batch training runs within tight CPU budgets on `medium` and `large` datasets.
4. **Governance & Shadow Readiness (Still Offline):**
   - Keep `ml_scoring_enabled=false` and rule-based fraud engine authoritative until calibration, latency, and drift monitoring gates are satisfied.
