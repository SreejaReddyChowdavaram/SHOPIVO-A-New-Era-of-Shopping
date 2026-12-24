# SHOPIVO Sprint 45 — Cold-Start Experiment Matrix (8 Scenarios)

**Module:** `ml/src/training/sprint45_cold_start.py` (`run_cold_start_matrix`)  
**Dataset:** `sprint43_small` (`dataset_hash = a29f77d726c9f9f6eb4a933fe42376f724845df7dbb1e22306ddc7857f2ea57a`, `seed=42`)

| Scenario | Test Total (`Unseen / Seen`) | Isolated Entities |
| :--- | :--- | :--- |
| `S1_chronological` | `1000` (`0 / 1000`) | None (chronological baseline) |
| `S2_unseen_user_25pct` | `1287` (`423 / 864`) | Top 25% sorted `user_id`s |
| `S3_unseen_user_50pct` | `1835` (`1242 / 593`) | Top 50% sorted `user_id`s |
| `S4_unseen_device_25pct` | `1439` (`671 / 768`) | Top 25% sorted `device_id`s |
| `S5_combined_user_device_25pct` | `1484` (`732 / 752`) | Top 25% `user_id`s + `device_id`s |
| `S6_cold_start_feature_degradation` | `1287` (`423 / 864`) | 25% users + zeroed historical order features |
| `S7_cold_start_graph_degradation` | `1287` (`423 / 864`) | 25% users + 50% test edge drop |
| `S8_infra_sharing_shift` | `1000` (`0 / 1000`) | 50% normal test users shifted to shared devices |

## Critical Methodological Finding on S2–S7
In `sprint43_small`, fraud-ring `user_id`s and `device_id`s are generated after normal entities, so slicing the top 25%–50% of sorted IDs into `test` removed nearly all fraud positives from `train`/`val` and left `seen_entities` in `test` single-class (`SINGLE_CLASS_OR_EMPTY`). Future cold-start splits must stratify entity isolation across fraud and normal entity pools separately.
