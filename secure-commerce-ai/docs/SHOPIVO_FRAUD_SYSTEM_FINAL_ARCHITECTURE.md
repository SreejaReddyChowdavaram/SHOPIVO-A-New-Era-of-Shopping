# SHOPIVO — Fraud System Final Architecture (Sprint 13)

## 1. High-Level Architecture & Data Flow

```mermaid
flowchart LR
    A["Order Event (Live Checkout)"] --> B["FraudEvaluationOutbox (PENDING)"]
    B --> C["FraudOutboxWorker (Bounded Pool: 4-8 threads)"]
    C --> D["FraudDetectionServiceImpl + FraudRuleEngine (AUTHORITATIVE)"]
    D --> E["FraudRiskScore + FraudRiskExplanation (featureSnapshot)"]
    D --> F["FraudAlert (score >= 50)"]
    F --> G["Admin Adjudication + FraudAdjudicationHistory (Immutable)"]
    G --> H["DatasetOperationsServiceImpl (Eligibility & FraudDatasetVersion)"]
    H --> I["Privacy-Safe CSV Export (SHA-256, No PII)"]
    I --> J["Offline Python ML Research (ml/run_sprint8_evaluation.py)"]
    J --> K["12 Reproducible Artifacts + checksum_manifest.json"]
    K -. "Advisory Only (No Auto-Promotion)" .-> L["ModelGovernanceService (Dual Approval)"]
```

## 2. Component Operational Status

| Component | Status | Notes |
| --- | --- | --- |
| Rule-based Fraud Engine (`FraudDetectionServiceImpl`, `FraudRuleEngine`) | **ACTIVE** | Authoritative live risk scoring & alerting |
| Fraud Outbox (`FraudEvaluationOutbox`, `FraudOutboxWorker`) | **ACTIVE** | Atomic lease claiming, bounded batch (`25`), retry backoff |
| Human Adjudication & History (`FraudAdjudicationHistory`) | **ACTIVE** | Immutable history, `REOPENED` tracking, evidence validation |
| Dataset Operations, Versioning & Safe Export | **ACTIVE** | SHA-256 checksums, formula-injection guard, `MAX_EXPORT_ROWS=10,000` |
| Collection Health, Trends, Milestones & Integrity APIs | **PASSIVE ANALYTICS** | Read-only SQL aggregations, ADMIN-only JWT |
| `FraudIntelligenceServiceImpl` (Trends, Rules, FP, Feature Quality) | **PASSIVE ANALYTICS** | Bounded projections & SQL `GROUP BY` |
| `CanaryAndHybridServiceImpl` (Monitoring & Hybrid Analysis) | **PASSIVE ANALYTICS** | Read-only telemetry; canary = `0%`, hybrid disabled |
| `DisabledFraudModelScoringService` | **ACTIVE (SAFEGUARD)** | Returns `DISABLED` for live ML scoring |
| Live ML Inference (`fraud.ml.inference.enabled`) | **DISABLED** | `false` in configuration |
| Shadow ML Evaluation (`fraud.ml.inference.shadow-enabled`) | **DISABLED** | `false` in configuration |
| Offline Python ML Training & Sprint 8 Evaluation (`ml/`) | **RESEARCH ONLY** | Explicit CLI execution only; never in checkout |

## 3. Outbox & Reliability Architecture
- `FraudExecutorConfig`: `fraudEvaluationExecutor` (`core=4`, `max=8`, `queue=500`), `fraudShadowExecutor` (`core=2`, `max=4`, `queue=200`).
- `FraudOutboxWorker`: runs startup recovery (`ApplicationReadyEvent`) and `@Scheduled(fixedDelay=3000)` polling with atomic `claimTaskAtomically`, `renewLeaseAtomically`, `completeTaskAtomically`, `recordRetryAtomically`, and `recordFailureAtomically`.

## 4. Feature Manifest & Leakage Safeguards
- `ml/src/data/feature_manifest.py` enforces 16 pre-evaluation features (`SCHEMA_VERSION = 1.0.0`, `MANIFEST_VERSION = 1.0.0`).
- `EXCLUDED_COLUMNS` blocks `order_id`, `order_ref_hash`, `customer_email`, `customer_hash`, `rule_risk_score`, `rule_risk_level`, `adjudication_outcome`, `is_fraud_label`, `is_false_positive_alert`, and `evaluated_at` from ML feature inputs.
- Train/val/test splitting occurs **before** fitting `SimpleImputer`, `StandardScaler`, or `SMOTE`.

## 5. Security & Privacy
- `AdminFraudController` enforces class-level `@PreAuthorize("hasRole('ADMIN')")` with JWT authentication.
- `getAdjudicationQueue` validates `sortBy` against an explicit allowlist (`evaluatedAt`, `priority`, `riskScore`) and clamps `size` (`1..100`).
- Customer PII (`email`, `phone`, `address`, `raw IP`, `passwords`, `tokens`) is stripped from exports, error analysis, and aggregate telemetry.
