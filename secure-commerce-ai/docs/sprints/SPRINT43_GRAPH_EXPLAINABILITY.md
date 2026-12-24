# SHOPIVO Sprint 43 — Privacy-Safe Graph Explainability

**Module:** `ml/src/explainability/graph_explainer.py`  
**Artifact:** `ml/reports/graph_experiments/sprint43/sprint43_summary.json` (`explainability_samples`)

## 1. Design & Privacy Guarantees

- Uses relation-type ablation deltas (`score_delta`, `abs_importance`) and sanitized 1-hop incident counts (`local_subgraph_summary`) on synthetic test graphs.
- Zero PII exposure: no email, phone, IP address, street address, or card number fields are accessed or emitted.
- Includes explicit disclaimer that ablation deltas reflect associative structural sensitivity, not causal fraud proof.

## 2. Observed Sample Explanations (`HeteroGraphSAGE`, `test` split)

| Order ID | True Label | Risk Score | Top Relation | `score_delta` | 5% Edge-Drop `top1_consistent` | `score_shift` |
| :--- | :---: | :---: | :--- | :---: | :---: | :---: |
| `ord_002880` | `1` | `0.0` | `contains` | `0.0` | `True` | `0.0` |
| `ord_002881` | `1` | `0.0` | `contains` | `-1.0` | `True` | `0.0` |
| `ord_002000` | `0` | `0.0` | `contains` | `0.0` | `False` (`-> placed`) | `0.0` |
| `ord_002001` | `0` | `0.0` | `contains` | `0.0` | `True` | `1.0` |

## 3. Observations

- Because `HeteroGraphSAGE` underperformed on `realistic_ambiguity=True` (`PR-AUC 0.3628 ± 0.1090`), several test scores saturated near `0.0` or `1.0`, making `score_shift` sensitive to small edge drops on borderline nodes (`ord_002001`).
- Pairing `graph_explainer` with the stronger `HGT` model (and probability calibration) is recommended in Sprint 44.
