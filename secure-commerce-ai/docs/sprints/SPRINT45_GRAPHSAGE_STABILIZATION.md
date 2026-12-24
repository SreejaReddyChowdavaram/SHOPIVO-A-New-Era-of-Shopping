# SHOPIVO Sprint 45 — GraphSAGE Stabilization (`use_layer_norm=True`)

**Module:** `ml/src/models/graph/hetero_graphsage_model.py`  
**Experiment ID:** `sprint45_20261129T044158Z` (`sprint43_small`, `seeds = [42, 123, 2026]`)

## 1. Architecture Change
`HeteroGraphSAGEClassifier` now enables per-node-type `nn.LayerNorm(hidden_channels)` by default (`use_layer_norm=True`, `norm_position="post_residual"`), plus configurable `feature_dropout: float = 0.0` and safe empty-edge handling (`out_dict = conv(h_dict, active_edges) if active_edges else {}`).

## 2. 3-Seed Normalization Ablation Results (`seeds = [42, 123, 2026]`)

| Variant | PR-AUC (Mean ± Std) | ROC-AUC (Mean ± Std) | F1 (Mean ± Std) | Log Loss (Mean ± Std) | Mean Emb L2 Norm |
| :--- | :--- | :--- | :--- | :--- | ---: |
| `unnormalized` (`use_layer_norm=False`) | `0.3065 ± 0.1092` | `0.7449 ± 0.0906` | `0.4023 ± 0.1671` | `2.4249 ± 1.0429` | `9,729.66` |
| **`layernorm_post_residual` (Default)** | **`0.7649 ± 0.0348`** | **`0.9099 ± 0.0314`** | **`0.7084 ± 0.0248`** | **`0.4048 ± 0.0812`** | **`5.37`** |
| `layernorm_post_agg` | `0.2107 ± 0.1167` | `0.5571 ± 0.0363` | `0.2286 ± 0.0157` | `9.4147 ± 5.2062` | `18,800.39` |

## 3. Conclusion
Normalizing **after** residual addition (`post_residual`) prevents L2 norm explosion (`9,729.66 -> 5.37`), boosts PR-AUC by `+0.4584`, cuts PR-AUC seed std by `3.1x`, and reduces log loss from `2.4249` to `0.4048`. Normalizing before residual addition (`post_agg`) fails to bound the residual stream (`18,800.39`).
