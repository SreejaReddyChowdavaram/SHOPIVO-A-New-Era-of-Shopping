# SHOPIVO — Sprint 40: Target Graph Fraud Architecture & Model Selection

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 40  
**Date:** 2026-11-28  
**Status:** **DESIGN ONLY — NOT ACTIVATED** (Authoritative rule-based fraud engine remains unchanged).

---

## 1. Proposed End-to-End Target Pipeline

```
Marketplace Events (Order, Payment, Login, Review, Return)
        ↓
Fraud Data Pipeline (Point-in-Time Snapshot, PII-Hashed)
        ↓
Entity Resolution (Hashed Device, IP, Address, Payment Token)
        ↓
Heterogeneous Graph Builder (PyG HeteroData, strictly t <= t_eval)
        ↓
Graph Feature Engineering (Node attributes + structural degree/velocity)
        ↓
GNN Training Pipeline (Inductive Temporal Split, Weighted Loss)
        ↓
Model Evaluation (PR-AUC, ROC-AUC, Precision@K, Recall@K, Calibration)
        ↓
Model Registry (SHA-256 checksummed PyTorch/ONNX + schema v2.0.0)
        ↓
Graph Fraud Inference (FastAPI v2 endpoint, disabled/shadow first)
        ↓
Risk Score + Explanation (Top contributing edges / attention subgraph)
        ↓
Fraud Decision Integration (Shadow -> Canary -> Advisory; Rule Engine Authoritative)
        ↓
Monitoring and Feedback (Drift, Ring Emergence, Adjudication Labels)
```

---

## 2. Recommended SHOPIVO HIN Schema (Privacy-Preserving)

### Node Types (Hashed/Surrogate IDs Only — No Raw PII)
1. `user` (account age, historical order count, return rate, failed login count)
2. `seller` (account age, catalog size, historical fraud rate with label-cutoff)
3. `product` (category ID, price tier, review count)
4. `order` (amount, item count, hour sin/cos, velocity features)
5. `payment_method` (hashed gateway token / method type + failure rate)
6. `device` (hashed `browser + os + device_type` / future client fingerprint)
7. `ip_prefix` (hashed `/24` IPv4 or `/48` IPv6 prefix + geo risk)
8. `address_hash` (normalized SHA-256 shipping address hash)

### Typed Edge Relations (Directed / Reverse-Indexed)
- `(user, placed, order)`
- `(order, contains, product)`
- `(seller, owns, product)`
- `(order, paid_by, payment_method)`
- `(user, reviewed, product)`
- `(user, logged_in_from, device)`
- `(user, logged_in_ip, ip_prefix)`
- `(order, ships_to, address_hash)`

---

## 3. GNN Architecture Comparison

| Architecture | Heterogeneous Support | Edge-Type Awareness | Inductive Scalability | Explainability | Training Complexity | Suitability for SHOPIVO |
|---|---|---|---|---|---|---|
| **GCN** | Homogeneous only | None | Poor (transductive) | Low | Low | **Low** — cannot natively model multi-type entities/relations |
| **GraphSAGE** | Homogeneous (or via `to_hetero`) | Uniform across types unless wrapped | **High** (neighbor sampling) | Medium | Low–Medium | **Medium** — strong inductive baseline via `to_hetero(GraphSAGE)` |
| **GAT** | Homogeneous (or via `to_hetero`) | Uniform unless wrapped | Medium–High | **High** (edge attention) | Medium | **Medium** — attention aids explainability |
| **R-GCN** | **Native** (relational) | **Yes** (per-relation weights) | Medium | Medium | Medium | **High** — strong multi-relation baseline |
| **HAN** | **Native** (metapath-based) | **Yes** (metapath attention) | Medium | **High** (metapath + node attention) | Medium–High | **Medium–High** — requires manual metapath design |
| **HGT** (Heterogeneous Graph Transformer) | **Native** | **Yes** (type-specific Q/K/V + edge attention) | **High** (HGSampling / NeighborLoader) | **High** (attention per node/edge type) | Medium–High | **HIGHEST (Recommended)** |

### Recommendation
- **Primary Target Architecture:** **HGT (Heterogeneous Graph Transformer)** in PyTorch Geometric (`torch_geometric.nn.HGTConv`), benchmarked against an inductive **`to_hetero(GraphSAGE)`** baseline and existing tabular **LightGBM**.
- **Justification:** HGT natively handles SHOPIVO's 8 node types and 8+ relation types without manual metapath enumeration, supports inductive mini-batch sampling (`NeighborLoader`) for unseen orders/users, and exposes per-relation attention weights for fraud-ring explainability.
