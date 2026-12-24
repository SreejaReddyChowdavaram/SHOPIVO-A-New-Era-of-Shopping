# SHOPIVO Sprint 43 — Formal Graph & Label Leakage Audit

**Module:** `ml/src/evaluation/graph_leakage_audit.py`  
**Artifact:** `ml/reports/graph_experiments/sprint43/graph_leakage_audit.json`  
**Dataset Audited:** `ml/data/synthetic_hin/sprint43_small`

## Audit Summary

- **PASS:** `8`
- **WARNING:** `0`
- **FAIL:** `0`

## Check-by-Check Results

| Check | Status | Observed Detail |
| :--- | :--- | :--- |
| `1_label_leakage` | `PASS` | Checked 5 order feature columns; `exact_label_match=False`. |
| `2_ring_leakage` | `PASS` | `fraud_ring_id` in node/edge tables=`False`. |
| `3_scenario_leakage` | `PASS` | `scenario` in node/edge tables=`False`. |
| `4_temporal_leakage` | `PASS` | Train snapshot order splits=`['train']`. |
| `5_split_leakage` | `PASS` | Cross-split fraud rings=`0`. |
| `6_feature_leakage` | `PASS` | Max absolute feature-target correlation=`0.4961`. |
| `7_id_leakage` | `PASS` | Class-revealing ID prefixes found=`0` (IDs are not fed to model features). |
| `8_graph_leakage` | `PASS` | Normal users sharing devices=`145` (`0` would indicate structural degree shortcut). |
