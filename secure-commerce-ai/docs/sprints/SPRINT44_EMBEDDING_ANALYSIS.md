# SHOPIVO Sprint 44 — Graph Embedding Quality Analysis

**Module:** `ml/src/models/graph/graph_embeddings.py` (`analyze_embedding_quality`)  
**Plots:** `ml/reports/graph_experiments/sprint44/plots/hgt_val_pca.png`, `graphsage_val_pca.png`

## 1. Validation Embedding Diagnostics (`sprint43_small`, `val` split, `n=1,000`, `dim=48`)

| Metric | HGT (`val`) | Original GraphSAGE (`val`) |
| :--- | ---: | ---: |
| `mean_l2_norm` | `5.7828` | `7,046.5044` |
| `std_l2_norm` | `0.1523` | `4,881.1214` |
| `mean_dim_std` | `0.1794` | `500.1228` |
| `dead_dims` (`std < 1e-6`) | `26 / 48` | `11 / 48` |
| `collapsed` | `False` | `False` |
| `intra_class_cosine_sim` | `0.8514` | `0.7862` |
| `inter_class_cosine_sim` | `0.8782` | `0.8131` |
| `silhouette_cosine` | `-0.3106` | `-0.1351` |
| `pca_explained_variance_ratio` | `[0.8803, 0.0734]` | `[0.8901, 0.0542]` |

## 2. Interpretation
- Neither model suffered full rank-0 collapse, though HGT had `26/48` dead ReLU dimensions and GraphSAGE exhibited extreme norm explosion (`7,046.50`).
- Global linear cosine silhouette was negative (`-0.3106` / `-0.1351`) because fraud clusters form localized, multi-modal pockets inside a dominant normal manifold; non-linear tree splits (`LightGBM` on embeddings) successfully extracted those pockets (`0.9701` PR-AUC).
