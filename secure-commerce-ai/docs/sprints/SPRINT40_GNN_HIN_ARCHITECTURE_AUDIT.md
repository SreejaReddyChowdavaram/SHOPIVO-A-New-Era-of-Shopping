# SHOPIVO — Sprint 40: Comprehensive GNN + HIN Fraud Detection Architecture Audit

**Project:** SHOPIVO (`secure-commerce-ai`)  
**Sprint:** 40  
**Date:** 2026-11-28  
**Scope:** Evidence-based discovery and gap audit of ML, GNN, HIN, datasets, evaluation, and inference. No GNN model was implemented or activated; rule-based fraud engine remains authoritative (`fraud.ml.inference.enabled=false`, `shadow-enabled=false`, Razorpay `TEST` mode).

---

## 1. Repository Discovery & Architectural Map

- **Backend (`backend/`):** Spring Boot `3.5.16` (Java 21), 50 Flyway migrations (`V1`–`V51`, note `V21` absent), JPA entities (`User`, `Product`, `Category`, `Cart`, `Order`, `OrderItem`, `Payment`, `Address`, `Review`, `ReturnRequest`, `Refund`, `UserEvent`, `UserLoginEvent`, `RecommendationInteraction`), and extensive tabular fraud governance (`FraudRuleEngine`, `FraudDetectionServiceImpl`, `FraudEvaluationOutboxServiceImpl`, `DisabledFraudModelScoringService`, `HttpFraudMlInferenceClient`, `ShadowEvaluationServiceImpl`, `CanaryAndHybridServiceImpl`, `TrustedLabelServiceImpl`).
- **Frontend (`frontend/`):** React + Vite (`AdminFraudController` -> `FraudIntelligence.jsx`), Playwright Layer A (`e2e/`) & Layer C (`e2e-fullstack/`).
- **Offline ML Research (`ml/`):** Tabular Python pipeline (`ml/train.py`, `ml/evaluate.py`, `ml/src/data/`, `ml/src/features/`, `ml/src/training/`, `ml/src/evaluation/`, `ml/src/shadow_eval/`, `ml/src/monitoring/`, `ml/src/registry/`).
- **ML Inference Service (`ml/inference/`):** FastAPI (`app/main.py`, `app/routes/predict.py`, `app/schemas/fraud.py`) serving tabular schema `v1.0.0` (16 transaction-time features, `extra="forbid"`, `FRAUD_INFERENCE_MODEL_ENABLED=false` by default).

---

## 2. Existing ML Audit

| Component | Status | Evidence |
|---|---|---|
| Tabular Feature Engineering | **Implemented (Tabular Only)** | `ml/src/features/advanced_research_features.py` (5 point-in-time groups: `core_transaction`, `customer_behavioral`, `velocity`, `temporal`, `merchant_aggregates`) |
| Tabular Training & Algorithms | **Implemented (Tabular Only)** | `logistic_regression`, `decision_tree`, `random_forest`, `extra_trees`, `gradient_boosting`, `hist_gradient_boosting`, `lightgbm`, `isolation_forest` (`xgboost` listed in `ml/requirements.txt` but `NOT_AVAILABLE` in local Python env) |
| Offline Experiment Artifacts | **Implemented (Simulated Tabular)** | `ml/reports/experiments/exp_*` (`model.joblib`, `preprocessor.joblib`, `feature_manifest.json`) |
| Inference FastAPI Service | **Implemented (Tabular v1.0.0, Disabled)** | `ml/inference/app/schemas/fraud.py` (`FraudFeaturePayload`, 16 tabular features), `DisabledFraudModelScoringService` active in Spring Boot |
| Model Registry & Governance | **Implemented (Metadata/Lifecycle)** | `V35`–`V47` tables (`FraudModelMetadata`, `FraudModelGovernanceAudit`, `FraudTrustedLabel`, `FraudMlMonitoringRun`) |
| GNN / HIN / Graph Embeddings | **Unimplemented (0%)** | Zero GNN/HIN code or libraries across `ml/`, `backend/`, and `frontend/` |

---

## 3. GNN Audit

- **Dependencies Checked (`ml/requirements.txt`, `ml/inference/requirements-inference.txt`):** **0** deep-learning or graph libraries (`torch`, `torch_geometric`, `dgl`, `tensorflow`, `networkx` are all absent).
- **Source Code Search (`ml/`, `backend/src/main/`):** **0** references to `GraphSAGE`, `GCN`, `GAT`, `R-GCN`, `HAN`, `HGT`, `HeteroData`, `networkx`, or graph embeddings.
- **Verification of the 6 GNN Criteria:**
  1. Consumes graph data: **No**
  2. Trains GNN parameters: **No**
  3. Produces graph embeddings: **No**
  4. Predicts fraud labels via GNN: **No**
  5. Evaluates GNN predictions on unseen data: **No**
  6. Supports GNN inference: **No**

---

## 4. HIN Audit

- **Current Status:** **Conceptual / Relational-Only (No HIN constructed, persisted, or queried).**
- **Available Relational Entities in PostgreSQL (`backend/.../entity/`):**
  - `User` (customers, sellers, admins), `Product`, `Category`, `Order`, `OrderItem`, `Payment`, `Address`, `Review`, `ReturnRequest`, `Refund`, `UserEvent`, `UserLoginEvent` (`ip_address`, `country`, `state_region`, `city`, `browser`, `operating_system`, `device_type`).
- **Missing / Unmodeled HIN Entities & Relations:**
  - Dedicated `Device` fingerprint entity (only raw `browser`/`operating_system`/`device_type` strings on `UserLoginEvent`, no persistent device ID).
  - Dedicated `Session` entity (stateless JWT auth; no session node table).
  - Normalized `PaymentIdentifier` node (e.g., hashed Razorpay card/UPI/VPA token node).
  - Explicit normalized `Address` sharing edges (`USER_SHARES_ADDRESS` / normalized address hash).
  - Explicit graph edge store / adjacency builder (`USER_PLACED_ORDER`, `ORDER_CONTAINS_PRODUCT`, `ORDER_PAID_BY`, `USER_REVIEWED_PRODUCT`, `SELLER_OWNS_PRODUCT`, `USER_CONNECTED_TO_DEVICE`, `USER_SHARES_ADDRESS`, `TRANSACTION_ASSOCIATED_WITH_ORDER`, `USER_INTERACTED_WITH_SELLER`).

---

## 5. Dataset Audit

| Dataset / Artifact | Source & Format | Records | Entities | Labels & Imbalance | Leakage / Suitability Assessment |
|---|---|---|---|---|---|
| `ml/data/` | Empty directory | `0` | N/A | N/A | **No raw fraud dataset stored locally**; `dataset_loader.py` expects `/admin/fraud/dataset/export` CSV |
| `ds-sprint8-sim` (`ml/reports/sprint8/s8_a5f70512a61b/` & `exp_*`) | Synthetic simulation (`experiment_report.json`) | `120` total (`84` train, `16` val, `20` test) | Tabular order rows | `20` train fraud, `4` val fraud, **`0` test fraud** | **Unsuitable for GNN/production evaluation:** tiny sample (`120`), synthetic, `0` positive fraud labels in test split |
| `backup/products_backup.csv` | Local DB backup (CSV) | `52` data rows (`53` lines) | `Product` | None | Catalog backup only; not a fraud dataset |
| `backup/users_backup.csv` | Local DB backup (CSV) | `44` data rows (`45` lines) | `User` (incl. `password_hash`, `email`) | None | **Contains PII & password hashes**; unsuitable for ML training without anonymization |

---

## 6. Existing Model Evaluation Audit

- **Implemented Metrics (`ml/src/evaluation/advanced_research_eval.py`):** `roc_auc`, `pr_auc`, `precision`, `recall`, `f1`, `specificity`, `fpr`, `fnr`, `balanced_accuracy`, `brier_score`, `log_loss`, `recall_at_p` (`Recall@Precision`), `precision_at_r` (`Precision@Recall`), `fp_burden_per_1k`, `hypothetical_cost`, SHAP / permutation importance (`explainability.py`).
- **Missing Metrics & Weaknesses:**
  - **No `Precision@K` / `Recall@K`** (top-K ranked alert queue evaluation).
  - **No Fraud Ring / Cluster-level metrics** (subgraph precision/recall, ring detection rate).
  - **Observed `ds-sprint8-sim` weakness (`model_comparison.csv`):** Because `test_fraud = 0` (`tn=20, fp=0, fn=0, tp=0`), `precision=0.0`, `recall=0.0`, `f1=0.0`, `roc_auc=null`, `pr_auc=null`, and `accuracy=1.0` — demonstrating why zero-positive test splits break evaluation.

---

## 7. Existing Tests Executed in Sprint 40 (Fresh Run)

- `python -m pytest ml/tests -q`: **64 passed, 0 failed, 0 skipped** (`1` warning, `68.92s`).
- `python -m pytest ml/inference/tests -q`: **14 passed, 0 failed, 0 skipped** (`5` warnings, `12.06s`).
- Limitation: `xgboost` is not installed locally; tests run against synthetic/mocked data without production `securecommerce`.
