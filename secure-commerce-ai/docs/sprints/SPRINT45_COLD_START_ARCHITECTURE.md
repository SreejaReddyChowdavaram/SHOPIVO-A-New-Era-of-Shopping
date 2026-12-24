# SHOPIVO Sprint 45 — Cold-Start Architecture & Strategies

**Module:** `ml/src/training/sprint45_cold_start.py`

## 1. Strategies Implemented & Evaluated (`sprint43_small`, `seed=42`)
1. **Strategy 1 (Node-Feature Dropout):** `feature_dropout` in `{0.0, 0.15, 0.30}` on `HeteroGraphSAGEClassifier`.
   - `fdrop=0.0, edrop=0.0`: `ROC=0.8608, PR=0.6906, F1=0.6884`
   - `fdrop=0.15, edrop=0.0`: `ROC=0.8494, PR=0.6362, F1=0.2600`
   - `fdrop=0.30, edrop=0.0`: `ROC=0.8322, PR=0.5919, F1=0.3711`
2. **Strategy 2 (Inductive Edge Dropout):** `fdrop=0.15, edrop=0.20` (`train_with_inductive_regularization`) recovered F1 to `0.6169` (`ROC=0.8615, PR=0.6593`).
3. **Strategy 3 (Entity-Independent Feature Audit):** `audit_entity_independent_features` returned `PASS` (`0` forbidden columns, `0` revealing ID prefixes).
4. **Strategy 4 (Cold-Start Fallbacks when Graph Embeddings Unavailable):**
   - **`tabular_only_fallback`:** `ROC=0.9764, PR=0.8261, F1=0.7419` (safest fallback).
   - `zero_embedding_fallback`: `ROC=0.9629, PR=0.6276, F1=0.0000` (fails threshold calibration).
   - `mean_train_embedding_fallback`: `ROC=0.9655, PR=0.6734, F1=0.0000` (fails threshold calibration).
