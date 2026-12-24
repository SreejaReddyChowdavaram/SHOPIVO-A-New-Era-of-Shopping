# SHOPIVO Sprint 44 — Medium Dataset Benchmark (`15,000` Orders)

**Dataset:** `ml/data/synthetic_hin/sprint44_medium/` (`config_name="medium"`, `realistic_ambiguity=True`, `seed=42`)  
**Dataset Hash:** Verified in `ml/data/synthetic_hin/sprint44_medium/metadata/dataset_metadata.json`  
**Leakage Audit (`medium_leakage_audit.json`):** **8 PASS, 0 WARNING, 0 FAIL**

## 1. Dataset Statistics
- **Nodes:** `users=3,400`, `sellers=475`, `products=1,225`, `orders=15,000`, `payment_methods=2,413`, `devices=2,636`, `ip_prefixes=2,413`, `addresses=2,413`
- **Edges:** `user_order=15,000`, `order_product=15,000`, `seller_product=1,225`, `order_payment_method=15,000`, `user_review_product=4,266`, `user_device=3,400`, `user_ip=3,400`, `order_address=15,000`
- **Splits:** `train=5,000` (600 fraud, 12.0%), `val=5,000` (600 fraud, 12.0%), `test=5,000` (600 fraud, 12.0%)

## 2. Benchmark Results (`seed=42`)

| Model | ROC-AUC | PR-AUC | F1 | Train Time | Peak Traced Memory |
| :--- | ---: | ---: | ---: | ---: | ---: |
| **LightGBM (Tabular)** | `0.9922` | `0.9342` | `0.9181` | — | — |
| **HGT (20 epochs)** | `0.9557` | `0.7969` | `0.5740` | `60.85s` | `0.98 MB` |
| **HGT Emb + LightGBM** | **`1.0000`** | **`0.9999`** | **`0.9924`** | — | — |
