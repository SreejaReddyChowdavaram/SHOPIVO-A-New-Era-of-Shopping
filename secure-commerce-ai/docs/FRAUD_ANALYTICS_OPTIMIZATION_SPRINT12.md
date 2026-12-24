# SHOPIVO — Fraud Analytics Query Optimization & Real-World Evidence Readiness (Sprint 12)

## 1. Query Optimizations Implemented
| Service / Method | Previous Behavior | Sprint 12 Optimized Behavior |
| --- | --- | --- |
| `FraudIntelligenceServiceImpl.getTrends(days)` | Loaded full `riskScoreRepository.findAll()` and `alertRepository.findAll()` | Bounded `findRecentSince(since, PageRequest(0, 10000))` and `findCreatedSince(since, PageRequest(0, 10000))` |
| `FraudIntelligenceServiceImpl.getRulePerformance()` | Loaded full `riskScoreRepository.findAll()` and `alertRepository.findAll()` | Bounded `findRecentEvaluations(PageRequest(0, 5000))` and `Sort.DESC` latest alerts (`putIfAbsent`) |
| `FraudIntelligenceServiceImpl.getFalsePositiveAnalysis()` | Loaded `alertRepository.findAll()` to group by severity & outcome | SQL `GROUP BY` via `alertRepository.countBySeverityAndOutcomeGrouped()` |
| `CanaryAndHybridServiceImpl.getHybridScoreAnalysis()` | Loaded `hybridExperimentRepository.findAll()` | SQL `count()`, `countComputed()`, `avgRuleScore()`, `avgHybridScore()` |
| `CanaryAndHybridServiceImpl.getCanaryMonitoringOverview()` | Loaded `shadowEvaluationRepository.findAll()` | Bounded sorted projection `findCompletedLatencies(PageRequest(0, 5000))` |

## 2. Analytical Definitions Preserved
- `falsePositiveRate = FALSE_POSITIVE_ALERT / (CONFIRMED_FRAUD + LEGITIMATE_TRANSACTION + FALSE_POSITIVE_ALERT) * 100`.
- `UNVERIFIED` and `INSUFFICIENT_EVIDENCE` remain excluded from the adjudicated denominator; labels are never inferred from risk scores.

## 3. Research Readiness & Evaluation Safeguards
- Explicit `data_origin` separation: `REAL_PERSISTED`, `TEST`, `SIMULATED`, `MIXED`.
- Explicit `readiness_status`: `INSUFFICIENT_DATA`, `STATISTICALLY_LIMITED`, `DATA_QUALITY_WARNING`, `READY_FOR_EXPLORATORY_EVALUATION`, `READY_FOR_HISTORICAL_VALIDATION`.
- When held-out test splits lack both positive and negative classes, `ROC-AUC` and `PR-AUC` are withheld (`None`) and `test_class_representation_sufficient = False` is reported.

## 4. Operational Safeguards
- Rule-based Fraud Engine remains authoritative; `DisabledFraudModelScoringService` remains active; ML inference, shadow mode, hybrid scoring, and canary rollout (`0%`) remain disabled.
