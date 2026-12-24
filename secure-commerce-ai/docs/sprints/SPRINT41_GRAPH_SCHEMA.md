# SHOPIVO — Sprint 41: HIN Graph Schema (`hin-1.0.0`)

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 41

## 1. Node Types & Leakage-Free Feature Dimensions

| Node Type | Feature Dim | Features (Strictly `<= cutoff_ts`, Zero Target Labels) |
|---|---|---|
| `user` | `4` | `account_age_days`, `hist_order_count`, `hist_avg_amount`, `hist_max_amount` |
| `seller` | `3` | `account_age_days`, `product_count`, `hist_order_count` |
| `product` | `2` | `price`, `category_code` |
| `order` | `5` | `order_amount`, `item_count`, `hour_sin`, `hour_cos`, `user_prior_order_count` |
| `payment_method` | `1` | `pm_category_code` |
| `device` | `1` | `device_type_code` |
| `ip_prefix` | `1` | `region_risk_score` |
| `address_hash` | `1` | `order_sharing_count` |

## 2. Typed Edge Relations (Forward + Reverse `rev_*`)

- `(user, placed, order)` / `(order, rev_placed, user)`
- `(order, contains, product)` / `(product, rev_contains, order)`
- `(seller, owns, product)` / `(product, rev_owns, seller)`
- `(order, paid_by, payment_method)` / `(payment_method, rev_paid_by, order)`
- `(user, reviewed, product)` / `(product, rev_reviewed, user)`
- `(user, logged_in_from, device)` / `(device, rev_logged_in_from, user)`
- `(user, logged_in_ip, ip_prefix)` / `(ip_prefix, rev_logged_in_ip, user)`
- `(order, ships_to, address_hash)` / `(address_hash, rev_ships_to, order)`

## 3. Labels & Privacy

- `graph["order"].y` stores binary `is_fraud` (`0`/`1`); `fraud_ring_id`, `user_risk_label`, and `seller_risk_label` are stored only in `labels/fraud_labels.csv` for synthetic evaluation and **never** placed in `.x`.
- All identifiers are synthetic (`usr_...`, `sel_...`, `prd_...`, `ord_...`, `pm_...`, `dev_...`, `ip_...`, `addr_...`, `ring_...`) with zero emails, passwords, hashes, or real IPs.
