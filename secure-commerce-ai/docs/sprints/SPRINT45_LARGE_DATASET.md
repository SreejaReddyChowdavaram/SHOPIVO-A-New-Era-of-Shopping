# SHOPIVO Sprint 45 — 30,000-Order Large Dataset (`sprint45_large_30k`)

**Dataset Directory:** `ml/data/synthetic_hin/sprint45_large_30k/`  
**Schema Version:** `hin-1.1.0` (`config_name="large"`, `seed=42`, `realistic_ambiguity=True`)  
**Generation Time:** `1.17s` | **Snapshot Build Time:** `4.61s`  
**Leakage Audit (`large_30k_leakage_audit.json`):** **8 PASS, 0 WARNING, 0 FAIL**

## 1. Entity & Relation Counts
- **Nodes:** `users=6,800`, `sellers=950`, `products=2,450`, `orders=30,000`, `payment_methods=4,825`, `devices=5,314`, `ip_prefixes=4,825`, `addresses=4,825`
- **Edges:** `user_order=30,000`, `order_product=30,000`, `seller_product=2,450`, `order_payment_method=30,000`, `user_review_product=8,342`, `user_device=6,800`, `user_ip=6,800`, `order_address=30,000`
- **Splits:** `train=10,000` (1,200 fraud, 12.0%), `val=10,000` (1,200 fraud, 12.0%), `test=10,000` (1,200 fraud, 12.0%)
