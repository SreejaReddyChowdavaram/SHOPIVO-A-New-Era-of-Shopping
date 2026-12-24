# SHOPIVO Sprint 46 — Next Sprint Plan (Recommended)

1. **Stratified Entity-Isolation Cold-Start Splits:**
   - Fix the sorted-ID positive-depletion artifact discovered in Sprint 45 Scenarios S2–S7 by sampling isolated users/devices proportionally from *both* fraud and normal entity pools, then re-benchmarking `LayerNorm GraphSAGE`, `HGT`, and `HGT+LGB` with cold-start fallbacks.
2. **Pre-computed Embedding Cache + Online Incremental Subgraph Updates:**
   - Subgraph sampling (`38–52 ms`) dominates batch-1 latency (`59.06 ms`); caching entity embeddings and updating only 1-hop order neighborhoods could reduce single-record latency substantially.
3. **Governance:**
   - Keep `ml_scoring_enabled=false`, `shadow_scoring_enabled=false`, `canary_scoring_enabled=false`, `hybrid_production_scoring_enabled=false`, and rule-based fraud engine authoritative.
