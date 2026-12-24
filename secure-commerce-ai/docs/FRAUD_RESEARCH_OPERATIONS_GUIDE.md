# SHOPIVO — Fraud Research Operations Guide

> **Operational Status**: Rule-based Fraud Engine is **ACTIVE** and authoritative. All ML inference, shadow evaluation, hybrid scoring, and canary rollouts (`0%`) remain **DISABLED**.

## 1. System Overview
SHOPIVO's fraud platform separates **live rule-based protection** (Spring Boot `FraudDetectionServiceImpl` + `FraudEvaluationOutbox`) from **offline ML research** (`ml/src/experiments/`, `ml/src/research/`).

## 2. Fraud Evaluation Lifecycle
Every order schedules an outbox record (`FraudEvaluationOutbox`) processed asynchronously by `FraudOutboxWorker` (`batchSize=25`, `fraudEvaluationExecutor`), persisting a `FraudRiskScore` and `FraudRiskExplanation` (with `featureSnapshot` JSON).

## 3. Fraud Alert Lifecycle
When `rule_risk_score >= 50` (HIGH/CRITICAL), a `FraudAlert` is created (`OPEN`) for admin review. Alerts are deduplicated per order for active statuses.

## 4. Human Adjudication
Administrators review alerts/orders in **Admin -> Fraud Intelligence -> Dataset Operations & Label Quality** (`POST /api/admin/fraud/adjudication/orders/{orderId}`).
Valid outcomes:
- `CONFIRMED_FRAUD` (label `1`): verified fraudulent transaction (requires review `reason >= 5` chars; finalizing requires `evidenceReference`).
- `LEGITIMATE_TRANSACTION` (label `0`): verified legitimate customer order.
- `FALSE_POSITIVE_ALERT` (label `0`): alert triggered on a verified legitimate order.
- `INSUFFICIENT_EVIDENCE` (excluded): cannot determine ground truth.
- `UNVERIFIED` (excluded): awaiting review.

## 5. Label Maturity
Maturity states: `NOT_REVIEWED` -> `REVIEW_PENDING` -> `REVIEWED` -> `FINALIZED` (or `REOPENED` if a finalized outcome is changed). Prior decisions are never overwritten; every change appends an immutable `FraudAdjudicationHistory` row and a `FraudAuditLog` entry. Exact no-op duplicate adjudications are rejected (`409 Conflict`).

## 6. Dataset Eligibility
`DatasetOperationsServiceImpl.getDatasetEligibilityOverview()` and Python `evaluate_dataset_eligibility()` require `CONFIRMED_FRAUD`, `LEGITIMATE_TRANSACTION`, or `FALSE_POSITIVE_ALERT` outcomes, valid schema `1.0.0`, and non-duplicate `order_id`. `UNVERIFIED` and `INSUFFICIENT_EVIDENCE` records are excluded with human-readable `exclusionExplanations`.

## 7. Dataset Creation
Explicit admin action (`POST /api/admin/fraud/dataset/versions`) creates an immutable `FraudDatasetVersion` with SHA-256 `exportChecksum`, class counts, and exclusion summary. Duplicate version tags are rejected (`409 Conflict`).

## 8. Dataset Export
`POST /api/admin/fraud/dataset/export-safe` exports a privacy-safe CSV (16 `ALLOWED_FEATURES`, pseudonymized `order_ref_hash`, CSV formula-injection sanitization, `MAX_EXPORT_ROWS = 10,000`), logged to `FraudAuditLog`.

## 9. Dataset Integrity
`GET /api/admin/fraud/infrastructure-integrity` checks SHA-256 checksums and schema/manifest versions (`VERIFIED` / `INCOMPLETE` / `NOT_CHECKED`).

## 10. Feature Manifest
`ml/src/data/feature_manifest.py` defines 16 pre-evaluation features (`SCHEMA_VERSION = 1.0.0`, `MANIFEST_VERSION = 1.0.0`) and `EXCLUDED_COLUMNS` (`order_id`, `customer_email`, `customer_hash`, `rule_risk_score`, `rule_risk_level`, `adjudication_outcome`, `is_fraud_label`, `evaluated_at`).

## 11. Feature Quality
`GET /api/admin/fraud/intelligence/features` (`getFeatureQualityReport()`) analyzes up to 5,000 most recent `featureSnapshot` projections in O(1) memory per feature, reporting accurate `nonNullCount`, `missingCount`, `missingPercentage`, `min`, `max`, `avg`, `extractionFailures`, and `telemetryHealth` (`NO_DATA`, `WARNING`, `HEALTHY`).

## 12. Dataset Preprocessing
`SimpleImputer(strategy="median")` + `StandardScaler` + optional class balancing (`class_weight`, `smote`, `random_oversample`, `random_undersample`) are fit **strictly on training splits only** inside `experiment_runner.py`.

## 13. Data Splitting
Supports `stratified`, `chronological`, `group` (`customer_hash`), and `group_chronological` splits (`70%` train / `15%` val / `15%` test).

## 14. Training
Offline-only via `ml/src/experiments/experiment_runner.py` (`logistic_regression`, `decision_tree`, `random_forest`, `gradient_boosting`, `lightgbm`, `xgboost` if installed; bounded `MAX_SEARCH_COMBINATIONS = 12`).

## 15. Evaluation
`ml/run_sprint8_evaluation.py --dataset-csv <path>` evaluates the authoritative Rule Engine (`rule_risk_score >= 50`) and all available ML models on the **exact same held-out test split**. When a test split lacks positive fraud samples, `ROC-AUC` and `PR-AUC` are withheld (`None`).

## 16. Error Analysis
`ml/src/research/error_analysis.py` computes aggregate TP/FP/FN/TN counts and Rule-vs-ML disagreement segments with all PII columns stripped. Correlations never imply causality.

## 17. Explainability
Coefficient magnitudes (`logistic_regression`) and `feature_importances_` (tree models) are recorded in `experiment_report.json` as advisory correlations only.

## 18. Artifact Verification
`ml/src/research/integrity_verifier.py` (`verify_artifact_bundle`) verifies `checksum_manifest.json` SHA-256 digests (`VERIFIED`, `MISMATCH`, `MISSING`, `INCOMPLETE`) without modifying or deleting files.

## 19. Experiment Reproducibility
Every experiment records `dataset_version`, `dataset_checksum`, `manifest_checksum`, `artifact_checksum`, `feature_schema_version`, `algorithm`, `random_seed`, and `environment` (`python`, `scikit_learn`).

## 20. Research Limitations
- Small datasets (`< 30` eligible, `< 5` fraud, `< 5` legitimate) are `STATISTICALLY_LIMITED` and never establish model superiority.
- `SIMULATED`, `TEST`, and `MIXED` datasets are never classified as `REAL_PERSISTED` or `EVALUATION_READY`.

## 21. Real-World Data Collection
Track progress in **Tab 8 (Dataset Operations & Label Quality)** via Collection Health, Collection Trends (`7d`/`30d`/`90d`), and 4 Dataset Growth Milestones (`30`, `100`, `300`, `500` records).

## 22. Privacy and Security
All `/admin/fraud/**` endpoints enforce `ROLE_ADMIN` + JWT. Zero raw PII (emails, phones, addresses, IPs, tokens, payment credentials) is included in exports, error analysis, or aggregate telemetry.

## 23. Governance
Model promotion requires explicit dual-approval governance (`ModelGovernanceServiceImpl`), and research readiness never authorizes live deployment.

## 24. Current ML Operational Status
- `DisabledFraudModelScoringService`: **ACTIVE** (`DISABLED`).
- `fraud.ml.inference.enabled`: `false`.
- `fraud.ml.inference.shadow-enabled`: `false`.
- Canary rollout: `0%`. Hybrid scoring: **DISABLED**.

## 25. Administrator Workflow (12-Step Operating Procedure)
1. **Evaluation Collection**: Monitor `totalFraudEvaluations` & outbox health in Collection Health.
2. **Alert Review**: Filter the Fraud Adjudication Queue by `reviewPriority=PRIORITY` (`REOPENED`, stale `>24h`, missing evidence).
3. **Evidence Examination**: Inspect order reference, rule factors, and payment/login context (a high risk score alone does NOT prove fraud).
4. **Adjudication**: Submit outcome (`CONFIRMED_FRAUD`, `LEGITIMATE_TRANSACTION`, `FALSE_POSITIVE_ALERT`, or `INSUFFICIENT_EVIDENCE`) with a clear `reason` and `evidenceReference`.
5. **Label Maturity**: Move reviewed cases to `FINALIZED` once evidence is verified; `REOPENED` cases require re-verification.
6. **Dataset Eligibility**: Verify `eligibleCount >= 30`, `fraudCount >= 5`, `legitimateCount >= 5`, and `labelCoveragePct >= 50%`.
7. **Dataset Creation**: Click **Create Immutable Dataset Version**.
8. **Export**: Click **Export Privacy-Safe CSV** and record its SHA-256 checksum.
9. **Verification**: Confirm `VERIFIED` status in Infrastructure & Integrity Status.
10. **Research Evaluation**: Run `python ml/run_sprint8_evaluation.py --dataset-csv <exported.csv>`.
11. **Interpretation**: Check `test_class_representation_sufficient` and sample size before interpreting metrics.
12. **Governance**: Treat offline evaluation results as advisory research evidence only; never bypass governance gates.

## 26. Common Mistakes
- Treating `UNVERIFIED` or `INSUFFICIENT_EVIDENCE` alerts as legitimate transactions.
- Inferring fraud labels from `risk_score >= 50` or refund status alone.
- Comparing models across different `dataset_version` or `feature_schema_version` runs.

## 27. Troubleshooting
- `409 Conflict` on adjudication: identical outcome, maturity, and evidence reference already recorded.
- `400 Bad Request` on adjudication: missing `reason >= 5` chars or missing `evidenceReference` for finalized `CONFIRMED_FRAUD`.
- `ROC-AUC = None`: held-out test split contains only one class.

## 28. Safe Research Execution
Always run offline scripts inside `ml/` (`pytest tests/ -v`, `python run_sprint8_evaluation.py`) against exported privacy-safe CSVs or isolated test datasets. Never run training or inference in live checkout paths.
