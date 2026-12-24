# SHOPIVO — Sprint 40: Next Sprint Plan (Sprint 41)

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Target Next Sprint:** **Sprint 41 — HIN Schema, Privacy-Safe Graph Builder & Synthetic Fraud-Ring Dataset**  
**Prerequisite:** Keep live ML scoring, shadow scoring, canary scoring, and hybrid scoring **disabled**; rule-based fraud engine remains authoritative.

---

## Sprint 41 Objectives

1. **Synthetic HIN Fraud-Ring Dataset Generator (`ml/src/data/hin_dataset_generator.py`):**
   - Generate realistic, leakage-free multi-entity marketplace events with coordinated fraud rings (shared `device`, `ip_prefix`, `address_hash`, `payment_method`, collusive `user`–`seller`–`review` rings) and guaranteed positive fraud labels across `train` / `val` / `test` temporal splits (fixing `ds-sprint8-sim`'s `test_fraud=0` flaw).
2. **PyTorch Geometric `HeteroData` Builder (`ml/src/graph/hin_builder.py`):**
   - Construct typed nodes and edges with strict point-in-time cutoff (`event_time <= t_eval`) and hashed surrogate identifiers (zero raw PII).
3. **Graph Feature & Evaluation Extensions:**
   - Add `Precision@K` and `Recall@K` to `ml/src/evaluation/advanced_research_eval.py`.
   - Enforce minimum positive class count in test splits.
4. **Unit & Contract Tests:**
   - Verify temporal leakage-freeness, deterministic graph construction, and PII exclusion via `pytest`.
5. **Deferred to Sprint 42+:**
   - HGT vs `to_hetero(GraphSAGE)` vs LightGBM offline benchmark, subgraph explainability, and v2.0.0 shadow inference contract.
