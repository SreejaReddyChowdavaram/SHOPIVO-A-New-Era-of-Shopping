# SHOPIVO Sprint 43 — Dataset Scaling & Realistic Ambiguity

**Status:** COMPLETED (Offline Research)  
**Generator:** `ml/src/data/hin_dataset_generator.py` (`SCHEMA_VERSION = "hin-1.1.0"`)  
**Generated Dataset:** `ml/data/synthetic_hin/sprint43_small/`  
**Dataset Hash:** `a29f77d726c9f9f6eb4a933fe42376f724845df7dbb1e22306ddc7857f2ea57a`

## 1. Scaling Profiles (`DATASET_CONFIGS`)

| Profile | Normal Users | Normal Sellers | Products | Normal Orders / Split | Fraud Rings / Split |
| :--- | ---: | ---: | ---: | ---: | ---: |
| `sprint41_default` | 120 | 24 | 80 | 140 | 3 |
| `small` | 500 | 50 | 200 | 880 | 15 |
| `medium` | 2,500 | 250 | 1,000 | 4,400 | 75 |
| `large` | 5,000 | 500 | 2,000 | 8,800 | 150 |

## 2. Sprint 43 Generated `sprint43_small` Statistics (`realistic_ambiguity=True`, `seed=42`)

- **Nodes:** `users=780`, `sellers=125`, `products=345`, `orders=3,000`, `payment_methods=570`, `devices=616`, `ip_prefixes=570`, `addresses=570`
- **Edges:** `user_order=3,000`, `order_product=3,000`, `seller_product=345`, `order_payment_method=3,000`, `user_review_product=858`, `user_device=780`, `user_ip=780`, `order_address=3,000`
- **Splits:** `train=1,000` (120 fraud, 12.0%), `val=1,000` (120 fraud, 12.0%), `test=1,000` (120 fraud, 12.0%)
- **Fraud Scenarios (15):** `abnormal_velocity_spike`, `account_takeover_anomaly`, `coordinated_review_ring`, `merchant_coordination`, `multi_account_ring`, `product_review_manipulation`, `seller_customer_collusion`, `shared_address_ring`, `shared_device_ring`, `shared_ip_prefix_ring`, `suspicious_payment_sharing`, `suspicious_seller_cluster`, `synthetic_refund_abuse`, `transaction_burst`, `transaction_cluster` (24 orders each in `sprint43_small`).

## 3. Realistic Ambiguity Controls

1. **Normal Infrastructure Sharing:** 25% of normal users share devices/IPs/addresses/payment methods (eliminating the Sprint 41/42 degree-1 normal shortcut).
2. **Overlapping Feature Distributions:** `region_risk_score` overlaps (`[0.05, 0.55]` normal vs `[0.35, 0.90]` fraud).
3. **Uniform Identifiers:** All node IDs use uniform prefixes (`usr_`, `sel_`, `prd_`, `ord_`, `pm_`, `dev_`, `ip_`, `addr_`) with zero `_f_` or `_n_` class prefixes.
4. **Safety:** `synthetic_only=true`, `pii_present=false`. Sprint 41 `ml/data/synthetic_hin/` remains untouched.
