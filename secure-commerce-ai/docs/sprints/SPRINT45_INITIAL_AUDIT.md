# SHOPIVO Sprint 45 — Initial Audit of Sprint 44 & Cold-Start Mechanism

**Audit Date:** 2026-11-29  
**Audited Experiment:** `sprint44_20261128T165338Z` (`ml/reports/graph_experiments/sprint44/sprint44_summary.json`)  
**Audited Code:** `ml/src/models/graph/hetero_graphsage_model.py`, `ml/src/training/sprint44_experiments.py`, `ml/src/training/sprint44_fusion.py`

## 1. GraphSAGE Normalization Audit
- `HeteroGraphSAGEClassifier` (`ml/src/models/graph/hetero_graphsage_model.py`) currently applies `SAGEConv((-1, -1), hidden_channels)` + residual `h_msg + h_prev` + `ReLU` + `Dropout` **without any per-node-type normalization**.
- Sprint 44 proved that missing `LayerNorm` caused embedding L2 norm explosion (`mean_l2_norm = 7,046.50`), stalling training (`train_loss = 95.8946`, `test PR-AUC = 0.4111`).
- Adding per-node-type `LayerNorm(hidden_channels)` (`LayerNormHeteroGraphSAGE`) stabilized loss (`0.6200` train / `0.4145` val) and improved Test PR-AUC to `0.7603` (`ROC-AUC 0.8925`, `F1 0.6769`).

## 2. Cold-Start Experiment D Audit
- **Mechanism in Sprint 43/44:** 25% of `user_id`s were reassigned so all their orders had `split = "test"`.
- **What remained available:** Order tabular features (`5` dims) and non-user graph connections (products, sellers, payment methods, addresses) remained valid; only the isolated users had zero prior orders in `train`/`val` snapshots (`partial cold-start` with unseen users).
- **Why tree fusion collapsed (`0.5000` ROC-AUC / `0.0000` F1):**
  1. In `run_calibrated_blend` / `_select_validation_threshold`, `val` contained only seen users, whereas `test` had a different fraud/user-degree distribution from reassigned unseen users.
  2. Tree splits learned on `HGT` embeddings from seen-user neighborhoods did not transfer to unseen-user embeddings, and separate **seen vs unseen** entity metrics were not disaggregated.

## 3. Compute & Optimization Environment
- `NeighborLoader` remains unavailable locally without `pyg-lib` / `torch-sparse`.
- Sprint 45 must verify CPU/GPU/psutil availability and benchmark `30,000`-order (`large`) scaling safely without modifying Sprint 41–44 artifacts.
