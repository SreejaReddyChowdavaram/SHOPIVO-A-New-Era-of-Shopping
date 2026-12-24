# SHOPIVO Sprint 44 — Split-Aware Graph Embedding Extraction

**Module:** `ml/src/models/graph/graph_embeddings.py`  
**Artifacts:** `ml/reports/graph_experiments/sprint44/embeddings/`

## 1. Extracted Artifacts (`seed=42`)
- `hgt_seed42_{train,val,test}_embeddings.npz` + `hgt_seed42_embedding_manifest.json` (`dim=48`)
- `graphsage_seed42_{train,val,test}_embeddings.npz` + `graphsage_seed42_embedding_manifest.json` (`dim=48`)

## 2. Leakage & Integrity Controls
- Each split (`train`, `val`, `test`) is extracted strictly from its own chronological point-in-time snapshot (`build_split_snapshots`).
- Order rows are sorted deterministically by `order_id` (`sorted(...)`) and aligned 1-to-1 with tabular features during fusion.
- Manifests record `dataset_hash`, `model_hash` (SHA-256 of state_dict), `model_config`, `seed`, `timestamp`, and Python/PyTorch versions.
- Zero `is_fraud`, `fraud_ring_id`, or `scenario` fields are included in embedding extraction or written to production DBs.
