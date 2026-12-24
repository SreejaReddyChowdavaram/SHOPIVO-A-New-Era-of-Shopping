import api from './api'

/**
 * fraudService.js — Admin Fraud Detection and Monitoring API calls
 */

export const getFraudOverview = async () => {
  const res = await api.get('/admin/fraud/overview')
  return res.data.data
}

export const getFraudAlerts = async (params = {}) => {
  const res = await api.get('/admin/fraud/alerts', { params })
  return res.data.data
}

export const resolveFraudAlert = async (alertId, { status, resolutionNotes, resolutionNote, adjudicationOutcome }) => {
  const res = await api.put(`/admin/fraud/alerts/${alertId}/resolve`, {
    status,
    resolutionNote: resolutionNote || resolutionNotes,
    adjudicationOutcome
  })
  return res.data.data
}

export const adjudicateFraudAlert = async (alertId, { outcome, status, notes }) => {
  const res = await api.put(`/admin/fraud/alerts/${alertId}/adjudicate`, {
    outcome,
    status,
    notes
  })
  return res.data.data
}

export const getOrderRiskScore = async (orderId) => {
  const res = await api.get(`/admin/fraud/scores/${orderId}`)
  return res.data.data
}

export const getUserInvestigation = async (userId) => {
  const res = await api.get(`/admin/fraud/investigation/${userId}`)
  return res.data.data
}

export const getUserTrustScore = async (userId) => {
  const res = await api.get(`/admin/fraud/users/${userId}/trust-score`)
  return res.data.data
}

export const getTrustScores = async (params = {}) => {
  const res = await api.get('/admin/fraud/trust-scores', { params })
  return res.data.data
}

// ─── FRAUD INTELLIGENCE & ML READINESS (PHASE 3) ───────────────────

export const getFraudIntelligenceOverview = async () => {
  const res = await api.get('/admin/fraud/intelligence/overview')
  return res.data.data
}

export const getFraudTrends = async (days = 14) => {
  const res = await api.get('/admin/fraud/intelligence/trends', { params: { days } })
  return res.data.data
}

export const getRulePerformance = async () => {
  const res = await api.get('/admin/fraud/intelligence/rules')
  return res.data.data
}

export const getFalsePositiveAnalysis = async () => {
  const res = await api.get('/admin/fraud/intelligence/false-positives')
  return res.data.data
}

export const getFeatureQualityReport = async () => {
  const res = await api.get('/admin/fraud/intelligence/features')
  return res.data.data
}

export const getDatasetMetadata = async () => {
  const res = await api.get('/admin/fraud/dataset/metadata')
  return res.data.data
}

export const exportFraudDataset = async (includeUnlabeled = false) => {
  const res = await api.get('/admin/fraud/dataset/export', {
    params: { includeUnlabeled },
    responseType: 'blob'
  })
  return res.data
}

export const getFraudModels = async () => {
  const res = await api.get('/admin/fraud/models')
  return res.data.data
}

export const registerFraudModel = async (modelData) => {
  const res = await api.post('/admin/fraud/models', modelData)
  return res.data.data
}

export const updateFraudModelStatus = async (modelId, status) => {
  const res = await api.put(`/admin/fraud/models/${modelId}/status`, null, {
    params: { status }
  })
  return res.data.data
}

export const getShadowMetrics = async () => {
  const res = await api.get('/admin/fraud/shadow-mode/metrics')
  return res.data.data
}

export const getShadowEvaluations = async (params = {}) => {
  const res = await api.get('/admin/fraud/shadow-mode/evaluations', { params })
  return res.data.data
}

export const getOrderRiskExplanation = async (orderId) => {
  const res = await api.get(`/admin/fraud/explanations/${orderId}`)
  return res.data.data
}

export const getModelEvaluationSummary = async () => {
  const res = await api.get('/admin/fraud/model-evaluation/summary')
  return res.data.data
}

export const getModelEvaluationHistory = async (page = 0, size = 10) => {
  const res = await api.get('/admin/fraud/model-evaluation/history', { params: { page, size } })
  return res.data.data
}

export const getModelEvaluationDetail = async (evaluationId) => {
  const res = await api.get(`/admin/fraud/model-evaluation/${evaluationId}`)
  return res.data.data
}

export const getPromotionRequests = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/governance/promotion-requests', { params: { page, size } })
  return res.data.data
}

export const createPromotionRequest = async (payload) => {
  const res = await api.post('/admin/fraud/governance/promotion-requests', payload)
  return res.data.data
}

export const approvePromotionRequest = async (requestId, notes = '') => {
  const res = await api.post(`/admin/fraud/governance/promotion-requests/${requestId}/approve`, { notes })
  return res.data.data
}

export const rejectPromotionRequest = async (requestId, notes = '') => {
  const res = await api.post(`/admin/fraud/governance/promotion-requests/${requestId}/reject`, { notes })
  return res.data.data
}

export const checkPromotionEligibility = async (modelId, evaluationId) => {
  const res = await api.get('/admin/fraud/governance/eligibility', { params: { modelId, evaluationId } })
  return res.data.data
}

export const getGovernanceHistory = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/governance/history', { params: { page, size } })
  return res.data.data
}

export const getCanaryStatus = async () => {
  const res = await api.get('/admin/fraud/canary/status')
  return res.data.data
}

export const deactivateCanary = async (reason = 'Manual admin rollback') => {
  const res = await api.post('/admin/fraud/canary/deactivate', { reason })
  return res.data.data
}

export const getCanaryMonitoringOverview = async () => {
  const res = await api.get('/admin/fraud/canary/monitoring/overview')
  return res.data.data
}

export const getRollbackRecommendations = async () => {
  const res = await api.get('/admin/fraud/canary/rollback-recommendations')
  return res.data.data
}

export const getHybridAnalysis = async () => {
  const res = await api.get('/admin/fraud/hybrid/analysis')
  return res.data.data
}

export const getAdjudicationQueue = async (params = {}) => {
  const res = await api.get('/admin/fraud/adjudication/queue', { params })
  return res.data.data
}

export const adjudicateOrderRecord = async (orderId, payload) => {
  const res = await api.post(`/admin/fraud/adjudication/orders/${orderId}`, payload)
  return res.data.data
}

export const getDatasetQuality = async () => {
  const res = await api.get('/admin/fraud/dataset/quality')
  return res.data.data
}

export const getFeatureManifest = async () => {
  const res = await api.get('/admin/fraud/dataset/manifest')
  return res.data.data
}

export const getDatasetVersions = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/dataset/versions', { params: { page, size } })
  return res.data.data
}

export const createDatasetVersion = async (datasetVersion) => {
  const res = await api.post('/admin/fraud/dataset/versions', { datasetVersion })
  return res.data.data
}

export const exportPrivacySafeDataset = async (eligibleOnly = true) => {
  const res = await api.post('/admin/fraud/dataset/export-safe', null, {
    params: { eligibleOnly },
    responseType: 'blob'
  })
  return res.data
}

export const getExperimentOverview = async () => {
  const res = await api.get('/admin/fraud/experiments/overview')
  return res.data.data
}

export const getExperiments = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/experiments', { params: { page, size } })
  return res.data.data
}

export const getExperimentDetail = async (experimentId) => {
  const res = await api.get(`/admin/fraud/experiments/${experimentId}`)
  return res.data.data
}

export const createExperiment = async (payload) => {
  const res = await api.post('/admin/fraud/experiments', payload)
  return res.data.data
}

export const cancelExperiment = async (experimentId) => {
  const res = await api.post(`/admin/fraud/experiments/${experimentId}/cancel`)
  return res.data.data
}

export const getExperimentRecommendations = async (datasetVersion = '') => {
  const res = await api.get('/admin/fraud/experiments/recommendations', { params: { datasetVersion } })
  return res.data.data
}

export const getResearchEvaluationSummary = async () => {
  const res = await api.get('/admin/fraud/research/evaluation-summary')
  return res.data.data
}

export const getFraudCollectionHealth = async () => {
  const res = await api.get('/admin/fraud/collection-health')
  return res.data.data
}

export const getCollectionTrends = async (period = '30d') => {
  const res = await api.get('/admin/fraud/collection-trends', { params: { period } })
  return res.data.data
}

export const getDatasetMilestones = async () => {
  const res = await api.get('/admin/fraud/dataset-milestones')
  return res.data.data
}

export const getInfrastructureIntegrity = async () => {
  const res = await api.get('/admin/fraud/infrastructure-integrity')
  return res.data.data
}

// ─── ML MODEL GOVERNANCE CENTER ──────────────────────────────────────
export const getGovernanceModels = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/model-governance/models', { params: { page, size } })
  return res.data.data
}

export const getGovernanceStats = async () => {
  const res = await api.get('/admin/fraud/model-governance/stats')
  return res.data.data
}

export const getGovernanceModelEvidence = async (modelId) => {
  const res = await api.get(`/admin/fraud/model-governance/models/${modelId}/evidence`)
  return res.data.data
}

export const getGovernanceModelHistory = async (modelId, page = 0, size = 20) => {
  const res = await api.get(`/admin/fraud/model-governance/models/${modelId}/history`, { params: { page, size } })
  return res.data.data
}

export const submitModelForValidation = async (modelId, payload = {}) => {
  const res = await api.post(`/admin/fraud/model-governance/models/${modelId}/submit-validation`, payload)
  return res.data.data
}

export const approveGovernanceModel = async (modelId, notes = '') => {
  const res = await api.post(`/admin/fraud/model-governance/models/${modelId}/approve`, { notes })
  return res.data.data
}

export const rejectGovernanceModel = async (modelId, reason) => {
  const res = await api.post(`/admin/fraud/model-governance/models/${modelId}/reject`, { reason })
  return res.data.data
}

export const archiveGovernanceModel = async (modelId, reason = '') => {
  const res = await api.post(`/admin/fraud/model-governance/models/${modelId}/archive`, { reason })
  return res.data.data
}

// ─── ML MONITORING, DRIFT & OBSERVABILITY CENTER ─────────────────────
export const getMlMonitoringSummary = async () => {
  const res = await api.get('/admin/fraud/ml-monitoring/summary')
  return res.data.data
}

export const getLatestMonitoringRun = async () => {
  const res = await api.get('/admin/fraud/ml-monitoring/runs/latest')
  return res.data.data
}

export const getMonitoringRuns = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/ml-monitoring/runs', { params: { page, size } })
  return res.data.data
}

export const getMonitoringAlerts = async (status = '', page = 0, size = 20) => {
  const params = { page, size }
  if (status) params.status = status
  const res = await api.get('/admin/fraud/ml-monitoring/alerts', { params })
  return res.data.data
}

export const acknowledgeMonitoringAlert = async (alertId) => {
  const res = await api.post(`/admin/fraud/ml-monitoring/alerts/${alertId}/acknowledge`)
  return res.data.data
}

export const resolveMonitoringAlert = async (alertId, notes = '') => {
  const res = await api.post(`/admin/fraud/ml-monitoring/alerts/${alertId}/resolve`, { notes })
  return res.data.data
}

export const triggerMonitoringRun = async (payload = {}) => {
  const res = await api.post('/admin/fraud/ml-monitoring/runs/trigger', payload)
  return res.data.data
}

// ─── SPRINT 10: TRUSTED LABELING & LEAKAGE-SAFE DATASET BUILDER ──────
export const getTrustedLabels = async (outcome = '', reviewStatus = '', page = 0, size = 20) => {
  const params = { page, size }
  if (outcome) params.outcome = outcome
  if (reviewStatus) params.reviewStatus = reviewStatus
  const res = await api.get('/admin/fraud/label-intelligence/labels', { params })
  return res.data.data
}

export const getTrustedLabelQuality = async () => {
  const res = await api.get('/admin/fraud/label-intelligence/quality')
  return res.data.data
}

export const reviewTrustedLabel = async (labelUuid, reviewStatus, reviewNote = '') => {
  const res = await api.post(`/admin/fraud/label-intelligence/labels/${labelUuid}/review`, { reviewStatus, reviewNote })
  return res.data.data
}

export const correctTrustedLabel = async (labelUuid, adjudicationOutcome, correctionReason) => {
  const res = await api.post(`/admin/fraud/label-intelligence/labels/${labelUuid}/correct`, {
    adjudicationOutcome,
    correctionReason,
  })
  return res.data.data
}

export const disputeTrustedLabel = async (labelUuid, disputeReason) => {
  const res = await api.post(`/admin/fraud/label-intelligence/labels/${labelUuid}/dispute`, { disputeReason })
  return res.data.data
}

export const getDatasetBuilderInventory = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/dataset-builder/datasets', { params: { page, size } })
  return res.data.data
}

export const createDatasetBuilderVersion = async (payload) => {
  const res = await api.post('/admin/fraud/dataset-builder/datasets', payload)
  return res.data.data
}

export const getDatasetBuilderManifest = async (datasetVersion) => {
  const res = await api.get(`/admin/fraud/dataset-builder/datasets/${datasetVersion}/manifest`)
  return res.data.data
}

export const getDatasetBuilderLeakage = async (datasetVersion) => {
  const res = await api.get(`/admin/fraud/dataset-builder/datasets/${datasetVersion}/leakage`)
  return res.data.data
}

export const getDatasetBuilderReadiness = async (datasetVersion) => {
  const res = await api.get(`/admin/fraud/dataset-builder/datasets/${datasetVersion}/readiness`)
  return res.data.data
}

export const getDatasetBuilderAccessHistory = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/dataset-builder/access-history', { params: { page, size } })
  return res.data.data
}

// ─── SPRINT 11: ADVANCED RESEARCH & EXPLAINABILITY ───────────────────
export const getResearchFeatureGroups = async () => {
  const res = await api.get('/admin/fraud/research/feature-groups')
  return res.data.data
}

export const requestResearchAblation = async (payload) => {
  const res = await api.post('/admin/fraud/research/ablation', payload)
  return res.data.data
}

export const getResearchModelComparison = async (costFp = 10, costFn = 200) => {
  const res = await api.get('/admin/fraud/research/model-comparison', { params: { costFp, costFn } })
  return res.data.data
}

export const getResearchExplainability = async () => {
  const res = await api.get('/admin/fraud/research/explainability')
  return res.data.data
}

export const getResearchHistory = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/research/history', { params: { page, size } })
  return res.data.data
}

// ─── SPRINT 12: RESEARCH VALIDATION & DECISION INTELLIGENCE ──────────
export const getValidationSufficiency = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-validation/dataset-sufficiency', { params })
  return res.data.data
}

export const getValidationConfidence = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-validation/confidence', { params })
  return res.data.data
}

export const getValidationRobustness = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-validation/robustness', { params })
  return res.data.data
}

export const getValidationOperatingPoints = async (minPrecision = 0.7, minRecall = 0.6, maxFpr = 0.15) => {
  const res = await api.get('/admin/fraud/research-validation/operating-points', { params: { minPrecision, minRecall, maxFpr } })
  return res.data.data
}

export const estimateValidationWorkload = async (payload) => {
  const res = await api.post('/admin/fraud/research-validation/workload-estimate', payload)
  return res.data.data
}

export const getValidationRuleVsMl = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-validation/rule-vs-ml', { params })
  return res.data.data
}

export const getValidationDecisionReport = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-validation/decision-report', { params })
  return res.data.data
}

// ─── SPRINT 13: EXPERIMENT ORCHESTRATION & EVIDENCE ──────────────────
export const getOrchestrationConfigs = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/orchestration/configs', { params: { page, size } })
  return res.data.data
}

export const createOrchestrationConfig = async (payload) => {
  const res = await api.post('/admin/fraud/orchestration/configs', payload)
  return res.data.data
}

export const getOrchestrationBatches = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/orchestration/batches', { params: { page, size } })
  return res.data.data
}

export const createOrchestrationBatch = async (payload) => {
  const res = await api.post('/admin/fraud/orchestration/batches', payload)
  return res.data.data
}

export const getOrchestrationRuns = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/orchestration/runs', { params: { page, size } })
  return res.data.data
}

export const cancelOrchestrationRun = async (runId) => {
  const res = await api.post(`/admin/fraud/orchestration/runs/${runId}/cancel`)
  return res.data.data
}

export const retryOrchestrationRun = async (runId) => {
  const res = await api.post(`/admin/fraud/orchestration/runs/${runId}/retry`)
  return res.data.data
}

export const getOrchestrationArtifacts = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/orchestration/artifacts', { params: { page, size } })
  return res.data.data
}

export const verifyOrchestrationArtifact = async (artifactId) => {
  const res = await api.post(`/admin/fraud/orchestration/artifacts/${artifactId}/verify`)
  return res.data.data
}

export const getResearchEvidenceBundles = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/orchestration/bundles', { params: { page, size } })
  return res.data.data
}

export const createResearchEvidenceBundle = async (datasetVersion) => {
  const res = await api.post('/admin/fraud/orchestration/bundles', { datasetVersion })
  return res.data.data
}

export const exportResearchEvidenceBundleZip = async (bundleId) => {
  const res = await api.get(`/admin/fraud/orchestration/bundles/${bundleId}/export`, { responseType: 'blob' })
  return res.data
}

// ─── SPRINT 14: RESEARCH GOVERNANCE & QUALITY GATES ──────────────────
export const getResearchPolicies = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/research-governance/policies', { params: { page, size } })
  return res.data.data
}

export const createResearchPolicy = async (payload) => {
  const res = await api.post('/admin/fraud/research-governance/policies', payload)
  return res.data.data
}

export const runResearchGovernanceAssessment = async (datasetVersion) => {
  const res = await api.post('/admin/fraud/research-governance/assess', { datasetVersion })
  return res.data.data
}

export const getResearchGovernanceAssessments = async (datasetVersion = '', page = 0, size = 15) => {
  const params = { page, size }
  if (datasetVersion) params.datasetVersion = datasetVersion
  const res = await api.get('/admin/fraud/research-governance/assessments', { params })
  return res.data.data
}

export const getResearchGovernanceLineage = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-governance/lineage', { params })
  return res.data.data
}

export const getResearchGovernanceReproducibility = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-governance/reproducibility', { params })
  return res.data.data
}

export const getResearchGovernanceRemediation = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-governance/remediation', { params })
  return res.data.data
}

// ─── SPRINT 15: RESEARCH ANALYTICS & DECISION INTELLIGENCE ───────────
export const getResearchAnalyticsOverview = async () => {
  const res = await api.get('/admin/fraud/research-analytics/overview')
  return res.data.data
}

export const getResearchAnalyticsDatasets = async (datasetVersion = '') => {
  const params = datasetVersion ? { datasetVersion } : {}
  const res = await api.get('/admin/fraud/research-analytics/datasets', { params })
  return res.data.data
}

export const getResearchAnalyticsExperiments = async (datasetVersion = '', algorithm = '') => {
  const params = {}
  if (datasetVersion) params.datasetVersion = datasetVersion
  if (algorithm) params.algorithm = algorithm
  const res = await api.get('/admin/fraud/research-analytics/experiments', { params })
  return res.data.data
}

export const getResearchAnalyticsModels = async () => {
  const res = await api.get('/admin/fraud/research-analytics/models')
  return res.data.data
}

export const getResearchAnalyticsGovernance = async () => {
  const res = await api.get('/admin/fraud/research-analytics/governance')
  return res.data.data
}

export const getResearchAnalyticsReproducibility = async () => {
  const res = await api.get('/admin/fraud/research-analytics/reproducibility')
  return res.data.data
}

export const getResearchAnalyticsMonitoring = async () => {
  const res = await api.get('/admin/fraud/research-analytics/monitoring')
  return res.data.data
}

export const getResearchAnalyticsActivity = async (category = '', page = 0, size = 15) => {
  const params = { page, size }
  if (category) params.category = category
  const res = await api.get('/admin/fraud/research-analytics/activity', { params })
  return res.data.data
}

export const getResearchAnalyticsTrends = async () => {
  const res = await api.get('/admin/fraud/research-analytics/trends')
  return res.data.data
}

// ─── SPRINT 16: RESEARCH INSIGHTS ENGINE ─────────────────────────────
export const generateResearchInsights = async () => {
  const res = await api.post('/admin/fraud/research-insights/generate')
  return res.data.data
}

export const getResearchInsightsOverview = async () => {
  const res = await api.get('/admin/fraud/research-insights/overview')
  return res.data.data
}

export const getResearchInsights = async (category = '', severity = '', status = '', search = '', page = 0, size = 20) => {
  const params = { page, size }
  if (category) params.category = category
  if (severity) params.severity = severity
  if (status) params.status = status
  if (search) params.search = search
  const res = await api.get('/admin/fraud/research-insights', { params })
  return res.data.data
}

export const getResearchInsightRules = async () => {
  const res = await api.get('/admin/fraud/research-insights/rules')
  return res.data.data
}

export const acknowledgeResearchInsight = async (insightId, reason = '') => {
  const res = await api.post(`/admin/fraud/research-insights/${insightId}/acknowledge`, { reason })
  return res.data.data
}

export const resolveResearchInsight = async (insightId, reason = '') => {
  const res = await api.post(`/admin/fraud/research-insights/${insightId}/resolve`, { reason })
  return res.data.data
}

export const dismissResearchInsight = async (insightId, reason) => {
  const res = await api.post(`/admin/fraud/research-insights/${insightId}/dismiss`, { reason })
  return res.data.data
}

// ─── SPRINT 17: RESEARCH PLATFORM HEALTH, INTEGRITY & PERFORMANCE ────
export const getResearchPlatformHealthOverview = async () => {
  const res = await api.get('/admin/fraud/platform-health/overview')
  return res.data.data
}

export const runResearchIntegrityValidation = async () => {
  const res = await api.post('/admin/fraud/platform-health/integrity/run')
  return res.data.data
}

export const getResearchIntegrityRuns = async (page = 0, size = 15) => {
  const res = await api.get('/admin/fraud/platform-health/integrity/runs', { params: { page, size } })
  return res.data.data
}

export const getResearchIntegrityFindings = async (severity = '', resolutionStatus = '', page = 0, size = 20) => {
  const params = { page, size }
  if (severity) params.severity = severity
  if (resolutionStatus) params.resolutionStatus = resolutionStatus
  const res = await api.get('/admin/fraud/platform-health/integrity/findings', { params })
  return res.data.data
}

export const exportResearchIntegrityFindings = async () => {
  const res = await api.get('/admin/fraud/platform-health/integrity/export', { responseType: 'blob' })
  return res.data
}

// ─── SPRINT 18: RESEARCH SECURITY CENTER ─────────────────────────────
export const getResearchSecurityOverview = async () => {
  const res = await api.get('/admin/fraud/security-center/overview')
  return res.data.data
}

export const getResearchSecurityEvents = async (category = '', outcome = '', page = 0, size = 20) => {
  const params = { page, size }
  if (category) params.category = category
  if (outcome) params.outcome = outcome
  const res = await api.get('/admin/fraud/security-center/events', { params })
  return res.data.data
}

export const getResearchSecurityAuditFindings = async () => {
  const res = await api.get('/admin/fraud/security-center/audit-findings')
  return res.data.data
}

// ── SPRINT 19: OPERATIONS & RECOVERY CENTER ───────────────────────────────

export const getOperationsOverview = async () => {
  const res = await api.get('/admin/fraud/operations/overview')
  return res.data.data
}

export const getOperationalReadiness = async () => {
  const res = await api.get('/admin/fraud/operations/readiness')
  return res.data.data
}

export const detectStaleExperiments = async () => {
  const res = await api.post('/admin/fraud/operations/detect-stale-experiments')
  return res.data.data
}

export const getRecoveryRecords = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/operations/recovery-records', { params: { page, size } })
  return res.data.data
}

export const getRetryStatistics = async () => {
  const res = await api.get('/admin/fraud/operations/retry-statistics')
  return res.data.data
}

export const validateArtifactIntegrity = async () => {
  const res = await api.post('/admin/fraud/operations/validate-artifact-integrity')
  return res.data.data
}

export const getArtifactIntegrityHistory = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/operations/artifact-integrity-history', { params: { page, size } })
  return res.data.data
}

export const getDatabaseRecoveryReadiness = async () => {
  const res = await api.get('/admin/fraud/operations/database-recovery-readiness')
  return res.data.data
}

export const getBackupValidationStatus = async () => {
  const res = await api.get('/admin/fraud/operations/backup-validation')
  return res.data.data
}

export const getRestoreTestReadiness = async () => {
  const res = await api.get('/admin/fraud/operations/restore-test-readiness')
  return res.data.data
}

export const getOperationalTimeline = async (page = 0, size = 30) => {
  const res = await api.get('/admin/fraud/operations/timeline', { params: { page, size } })
  return res.data.data
}

export const getRecoveryRecommendations = async (page = 0, size = 20) => {
  const res = await api.get('/admin/fraud/operations/recovery-recommendations', { params: { page, size } })
  return res.data.data
}

export const getMlSafetyStatus = async () => {
  const res = await api.get('/admin/fraud/operations/ml-safety-status')
  return res.data.data
}

// ── SPRINT 20: DEPLOYMENT READINESS & CONFIGURATION GOVERNANCE ──────────────

export const getDeploymentReadinessOverview = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/overview')
  return res.data.data
}

export const runDeploymentReadinessAssessment = async () => {
  const res = await api.post('/admin/fraud/deployment-readiness/assess')
  return res.data.data
}

export const getDeploymentReadinessHistory = async (page = 0, size = 10) => {
  const res = await api.get('/admin/fraud/deployment-readiness/history', { params: { page, size } })
  return res.data.data
}

export const getConfigInventory = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/config-inventory')
  return res.data.data
}

export const getConfigDrift = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/config-drift')
  return res.data.data
}

export const getSecurityReadinessCheck = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/security-readiness')
  return res.data.data
}

export const getDependencyCompatibilityCheck = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/dependencies')
  return res.data.data
}

export const getMigrationReadinessCheck = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/migrations')
  return res.data.data
}

export const getApiCompatibilityCheck = async () => {
  const res = await api.get('/admin/fraud/deployment-readiness/api-compatibility')
  return res.data.data
}

export const getReleaseRiskFindings = async (assessmentId = '', page = 0, size = 20) => {
  const params = { page, size }
  if (assessmentId) params.assessmentId = assessmentId
  const res = await api.get('/admin/fraud/deployment-readiness/risk-findings', { params })
  return res.data.data
}

export const exportReleaseReadinessEvidence = async (assessmentId) => {
  const res = await api.get(`/admin/fraud/deployment-readiness/evidence/${assessmentId}/export`)
  return res.data.data
}
