# SHOPIVO — Fraud Intelligence & ML Research Architecture (Sprint 11)

## 1. Architecture Overview
- **Authoritative Fraud Engine**: Rule-based `FraudDetectionServiceImpl` + `FraudRuleEngine` (`rule_risk_score >= 50` flags HIGH/CRITICAL alerts).
- **Asynchronous Outbox**: `FraudEvaluationOutbox` + `FraudOutboxWorker` (bounded `batchSize=25`, `fraudEvaluationExecutor` core=4/max=8/queue=500, atomic lease claiming & retry backoff).
- **Adjudication & Immutable History**: `FraudAlert` + `FraudAdjudicationHistory` (preserves prior outcomes, tracks `REVIEWED`/`FINALIZED`/`REOPENED`, enforces evidence references and duplicate no-op rejection).
- **Dataset Operations & Versioning**: `DatasetOperationsServiceImpl` (`FraudDatasetVersion`, SHA-256 export checksums, formula-injection sanitization, schema `1.0.0`, manifest `1.0.0`).
- **ML Research & Inference (Isolated / Disabled)**:
  - `DisabledFraudModelScoringService` is active; `fraud.ml.inference.enabled=false`, `shadow-enabled=false`, canary = `0%`, hybrid scoring disabled.
  - Offline Python pipeline (`ml/src/experiments/`, `ml/src/research/`) runs only via explicit CLI commands, never during checkout.

## 2. End-to-End Data Flow
`Order Event` -> `FraudEvaluationOutbox` -> `FraudDetectionServiceImpl` (Rule Engine) -> `FraudRiskScore` + `FraudAlert` -> `Admin Adjudication` (`FraudAdjudicationHistory`) -> `Dataset Eligibility & Quality` -> `Immutable FraudDatasetVersion` -> `Offline Experiment / Sprint 8 Evaluation` -> `Model Governance (Dual Approval, Offline Only)`.

## 3. Security & Privacy
- All `/admin/fraud/**` endpoints require `ROLE_ADMIN` with JWT authentication.
- Customer PII (`email`, `phone`, `address`, `raw IP`, `passwords`, `tokens`) is stripped from dataset exports, error analysis, and aggregate health dashboards; identifiers are SHA-256 pseudonymized.
- Pagination bounds (`size <= 100`), allowlisted `sortBy` validation, and bounded SQL queries prevent unbounded table loads and arbitrary SQL sorting.

## 4. Research Reproducibility & Integrity
- Every experiment records `dataset_version`, `dataset_checksum`, `manifest_checksum`, `artifact_checksum`, `feature_schema_version`, `split_strategy`, `random_seed`, `python_version`, and `library_versions`.
- Read-only integrity verification (`ml/src/research/integrity_verifier.py` and `GET /api/admin/fraud/infrastructure-integrity`) reports `VERIFIED`, `MISMATCH`, `MISSING`, `INCOMPLETE`, or `NOT_CHECKED` without altering or deleting historical artifacts.
