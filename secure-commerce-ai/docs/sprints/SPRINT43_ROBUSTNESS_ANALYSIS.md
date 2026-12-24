# SHOPIVO Sprint 43 — Graph Perturbation & Robustness Analysis

**Module:** `ml/src/evaluation/graph_robustness.py`  
**Artifact:** `ml/reports/graph_experiments/sprint43/sprint43_summary.json` (`robustness_suite`)

## 1. HGT Robustness (`seed=42`, `threshold=0.7`)

| Condition | ROC-AUC | PR-AUC | F1 |
| :--- | ---: | ---: | ---: |
| `clean_baseline` | `0.9239` | `0.7556` | `0.7458` |
| `edge_deletion.5pct` | `0.9050` | `0.7002` | `0.6695` |
| `edge_deletion.10pct` | `0.8760` | `0.6156` | `0.6009` |
| `edge_deletion.20pct` | `0.8444` | `0.5263` | `0.5366` |
| `edge_deletion.30pct` | `0.7919` | `0.4054` | `0.4100` |
| `edge_noise.10pct` | `0.8962` | `0.6357` | `0.6055` |
| `edge_noise.25pct` | `0.8233` | `0.5130` | `0.5161` |
| `feature_noise.sigma_0.1` | `0.9239` | `0.7556` | `0.7458` |
| `feature_noise.sigma_0.25` | `0.9239` | `0.7556` | `0.7458` |
| `missing_entity_relations.without_device` | `0.9239` | `0.7556` | `0.7458` |
| `missing_entity_relations.without_ip_prefix` | `0.9239` | `0.7556` | `0.7458` |
| `missing_entity_relations.without_address_hash` | `0.9242` | `0.7573` | `0.7149` |
| `missing_entity_relations.without_payment_method` | `0.8574` | `0.4370` | `0.0945` |
| `graph_disabled` | `0.9336` | `0.5417` | `0.0000` |

## 2. HeteroGraphSAGE Robustness (`seed=42`, `threshold=0.1`)

| Condition | ROC-AUC | PR-AUC | F1 |
| :--- | ---: | ---: | ---: |
| `clean_baseline` | `0.5771` | `0.2551` | `0.2353` |
| `edge_deletion.5pct` | `0.5684` | `0.1578` | `0.2093` |
| `edge_deletion.30pct` | `0.6091` | `0.1601` | `0.2835` |
| `edge_noise.25pct` | `0.6105` | `0.3012` | `0.3311` |
| `missing_entity_relations.without_address_hash` | `0.4972` | `0.1200` | `0.0000` |
| `graph_disabled` | `0.5000` | `0.1200` | `0.2143` |

## 3. Interpretation

- HGT exhibits smooth, monotonic degradation under edge deletion (`PR-AUC 0.7556 -> 0.4054` at 30% drop) and edge noise (`0.7556 -> 0.5130` at 25% noise), and strongly depends on `payment_method` edges (`without_payment_method` drops PR-AUC to `0.4370` and F1 to `0.0945`).
- Removing all graph edges (`graph_disabled`) collapses HGT F1 to `0.0000` and GraphSAGE ROC-AUC to `0.5000`.
