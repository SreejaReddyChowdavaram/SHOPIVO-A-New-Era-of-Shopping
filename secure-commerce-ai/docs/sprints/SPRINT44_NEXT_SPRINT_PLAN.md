# SHOPIVO Sprint 45 — Next Sprint Plan (Recommended)

Based on Sprint 44 empirical findings (`sprint44_20261128T165338Z`):

1. **Permanent `LayerNorm` Fix in `HeteroGraphSAGEClassifier`:**
   - Sprint 44 proved missing `LayerNorm` caused GraphSAGE's norm explosion (`7,046.50` -> `0.4111` PR-AUC vs `0.7603` with `LayerNorm`). Upstream this fix into `ml/src/models/graph/hetero_graphsage_model.py` behind a clean flag or default.
2. **Solve Unseen Entity-Group Threshold/Distribution Shift (Experiment D):**
   - Investigate inductive user/device cold-start regularization (node-feature dropout / inductive neighborhood sampling) so fusion does not collapse (`0.5000` ROC-AUC) when 25% of users are unseen.
3. **Large-Scale (`30,000` orders) & Inference Latency Benchmarking:**
   - Benchmark `HGT Emb + LightGBM` end-to-end latency on `large` (`30,000` orders) and evaluate whether `pyg-lib`/`torch-sparse` or vectorized subgraph batching can meet production SLA budgets.
4. **Governance:**
   - Keep `ml_scoring_enabled=false` and rule-based fraud engine authoritative until cold-start generalization and latency gates pass.
