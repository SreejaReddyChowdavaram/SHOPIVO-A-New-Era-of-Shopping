# SHOPIVO Sprint 17 — Research Platform Scalability, Data Integrity & Performance Engineering

## 1. Performance Audit Summary
- **Analytics Queries**: Replaced full-entity bounded scans for unfiltered dataset and model analytics in `ResearchAnalyticsServiceImpl` with SQL `GROUP BY` and `SUM` JPQL projections (`FraudDatasetVersionRepository`, `FraudTrustedLabelRepository`, `FraudModelMetadataRepository`).
- **Insight Engine Deduplication**: Replaced per-candidate `findByDedupKey` loop queries in `ResearchInsightServiceImpl` with batch `findByDedupKeyIn(...)` + `saveAll(...)`, eliminating N+1 lookups.
- **Database Indexes (`V48`)**: Added 6 composite PostgreSQL indexes targeting readiness/leakage filters, experiment run dataset/status lookups, artifact integrity, governance decisions, insight priority/status sorting, and monitoring alerts.

## 2. Read-Only Research Data Integrity Framework
- `ResearchPlatformHealthServiceImpl.runReadOnlyIntegrityValidation` performs strictly **read-only** cross-entity consistency checks across datasets, configs, runs, artifacts, governance assessments, evidence bundles, and insights.
- Never auto-deletes or mutates research data; records immutable `FraudResearchIntegrityRun` and `FraudResearchIntegrityFinding` rows.

## 3. Concurrency & Observability
- Added `@Version` optimistic locking on `FraudResearchInsight` and `FraudExperimentRun` (`V48`).
- Synchronized batch insight generation and integrity validation runs.
- Persists lightweight, PII-free operation timings in `fraud_research_perf_metrics`.

## 4. Safety & ML Status
- Fraud Rule Engine: **ACTIVE** (authoritative)
- ML Scoring: **INACTIVE** (`DisabledFraudModelScoringService`)
- Live / Shadow / Canary / Hybrid ML: **DISABLED**
