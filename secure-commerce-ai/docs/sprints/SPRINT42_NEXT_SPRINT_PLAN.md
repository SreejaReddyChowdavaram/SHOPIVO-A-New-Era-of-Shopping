# SHOPIVO — Sprint 42: Next Sprint Plan (Sprint 43)

**Target:** **Sprint 43 — Scaled HIN Dataset, HGT Hyperparameter Tuning & Graph Subgraph Explainability**

1. Scale the synthetic HIN benchmark (`1,000+` orders/split) and tune `HGTFraudClassifier` (learning rate schedule, hidden dims, attention heads) alongside `HeteroGraphSAGE` and `LightGBM`.
2. Add inductive `NeighborLoader` mini-batch support for larger graphs.
3. Implement graph explainability (extracting top contributing entity/edge neighbors for flagged orders) without exposing raw PII.
4. Keep live ML inference, shadow scoring, canary scoring, and hybrid scoring **disabled**.
