import React, { useState, useEffect } from 'react'
import {
  BrainCircuit, ShieldAlert, ShieldCheck, AlertTriangle, CheckCircle2,
  TrendingUp, BarChart3, Database, Cpu, Activity, Download, Search,
  RefreshCw, Loader2, ArrowUpRight, HelpCircle, Eye, Sliders, Play,
  Check, X, FileText, ChevronRight, Layers, PieChart, Info
} from 'lucide-react'
import {
  getFraudIntelligenceOverview, getFraudTrends, getRulePerformance,
  getFalsePositiveAnalysis, getFeatureQualityReport, getDatasetMetadata,
  exportFraudDataset, getFraudModels, registerFraudModel, updateFraudModelStatus,
  getShadowMetrics, getShadowEvaluations, getOrderRiskExplanation,
  getModelEvaluationSummary, getModelEvaluationHistory, getModelEvaluationDetail,
  getPromotionRequests, approvePromotionRequest, rejectPromotionRequest,
  getGovernanceHistory, getCanaryStatus, deactivateCanary,
  getCanaryMonitoringOverview, getRollbackRecommendations,
  getAdjudicationQueue, adjudicateOrderRecord, getDatasetQuality,
  getFeatureManifest, getDatasetVersions, createDatasetVersion, exportPrivacySafeDataset,
  getExperimentOverview, getExperiments, createExperiment, cancelExperiment, getExperimentRecommendations,
  getResearchEvaluationSummary, getFraudCollectionHealth, getCollectionTrends, getDatasetMilestones,
  getInfrastructureIntegrity,
  getGovernanceModels, getGovernanceStats, getGovernanceModelEvidence, getGovernanceModelHistory,
  submitModelForValidation, approveGovernanceModel, rejectGovernanceModel, archiveGovernanceModel,
  getMlMonitoringSummary, getLatestMonitoringRun, getMonitoringRuns, getMonitoringAlerts,
  acknowledgeMonitoringAlert, resolveMonitoringAlert, triggerMonitoringRun,
  getTrustedLabels, getTrustedLabelQuality, reviewTrustedLabel, correctTrustedLabel,
  disputeTrustedLabel, getDatasetBuilderInventory, createDatasetBuilderVersion,
  getDatasetBuilderManifest, getDatasetBuilderLeakage, getDatasetBuilderReadiness,
  getDatasetBuilderAccessHistory,
  getResearchFeatureGroups, requestResearchAblation, getResearchModelComparison,
  getResearchExplainability, getResearchHistory,
  getValidationSufficiency, getValidationConfidence, getValidationRobustness,
  getValidationOperatingPoints, estimateValidationWorkload, getValidationRuleVsMl,
  getValidationDecisionReport,
  getOrchestrationConfigs, createOrchestrationConfig, getOrchestrationBatches,
  createOrchestrationBatch, getOrchestrationRuns, cancelOrchestrationRun,
  retryOrchestrationRun, getOrchestrationArtifacts, verifyOrchestrationArtifact,
  getResearchEvidenceBundles, createResearchEvidenceBundle, exportResearchEvidenceBundleZip,
  getResearchPolicies, createResearchPolicy, runResearchGovernanceAssessment,
  getResearchGovernanceAssessments, getResearchGovernanceLineage,
  getResearchGovernanceReproducibility, getResearchGovernanceRemediation,
  getResearchAnalyticsOverview, getResearchAnalyticsDatasets, getResearchAnalyticsExperiments,
  getResearchAnalyticsModels, getResearchAnalyticsGovernance, getResearchAnalyticsReproducibility,
  getResearchAnalyticsMonitoring, getResearchAnalyticsActivity, getResearchAnalyticsTrends,
  generateResearchInsights, getResearchInsightsOverview, getResearchInsights,
  getResearchInsightRules, acknowledgeResearchInsight, resolveResearchInsight, dismissResearchInsight,
  getResearchPlatformHealthOverview, runResearchIntegrityValidation, getResearchIntegrityRuns,
  getResearchIntegrityFindings, exportResearchIntegrityFindings,
  getResearchSecurityOverview, getResearchSecurityEvents, getResearchSecurityAuditFindings,
  getOperationsOverview, getOperationalReadiness, detectStaleExperiments, getRecoveryRecords,
  getRetryStatistics, validateArtifactIntegrity, getArtifactIntegrityHistory,
  getDatabaseRecoveryReadiness, getBackupValidationStatus, getRestoreTestReadiness,
  getOperationalTimeline, getRecoveryRecommendations, getMlSafetyStatus,
  getDeploymentReadinessOverview, runDeploymentReadinessAssessment, getDeploymentReadinessHistory,
  getConfigInventory, getConfigDrift, getSecurityReadinessCheck, getDependencyCompatibilityCheck,
  getMigrationReadinessCheck, getApiCompatibilityCheck, getReleaseRiskFindings, exportReleaseReadinessEvidence
} from '@/services/fraudService'

const TABS = [
  { id: 'overview', label: 'Intelligence Overview', icon: BarChart3 },
  { id: 'explainability', label: 'Risk Explainability', icon: HelpCircle },
  { id: 'false-positives', label: 'False Positive Analysis', icon: PieChart },
  { id: 'dataset-features', label: 'Dataset & Features', icon: Database },
  { id: 'ml-shadow', label: 'ML Readiness & Shadow Mode', icon: Cpu },
  { id: 'ml-evaluation', label: 'ML Evaluation & Calibration', icon: Sliders },
  { id: 'governance', label: 'Model Governance & Canary', icon: ShieldCheck },
  { id: 'dataset-ops', label: 'Dataset Operations & Label Quality', icon: Layers },
  { id: 'experiments', label: 'ML Experiment Laboratory', icon: Play },
  { id: 'ml-monitoring', label: 'ML Monitoring & Drift', icon: Activity },
  { id: 'label-dataset-center', label: 'Label & Dataset Intelligence', icon: FileText },
  { id: 'advanced-research', label: 'Advanced Research & Explainability', icon: BrainCircuit },
  { id: 'research-validation', label: 'Research Validation & Decision', icon: ShieldAlert },
  { id: 'experiment-orchestration', label: 'Experiment Orchestration & Evidence', icon: TrendingUp },
  { id: 'research-governance', label: 'Research Governance & Quality Gates', icon: CheckCircle2 },
  { id: 'research-analytics', label: 'Research Analytics & Insights', icon: PieChart },
  { id: 'research-insights', label: 'Automated Insights Engine', icon: AlertTriangle },
  { id: 'platform-health', label: 'Research Platform Health', icon: Cpu },
  { id: 'security-center', label: 'Research Security Center', icon: ShieldCheck },
  { id: 'operations-recovery', label: 'Operations & Recovery Center', icon: Activity },
  { id: 'deployment-readiness', label: 'Deployment Readiness & Config', icon: ShieldCheck },
]

const SEVERITY_COLORS = {
  LOW: 'text-sky-600 bg-sky-50 dark:bg-sky-950/40 dark:text-sky-400 border-sky-200 dark:border-sky-800',
  MEDIUM: 'text-amber-600 bg-amber-50 dark:bg-amber-950/40 dark:text-amber-400 border-amber-200 dark:border-amber-800',
  HIGH: 'text-orange-600 bg-orange-50 dark:bg-orange-950/40 dark:text-orange-400 border-orange-200 dark:border-orange-800',
  CRITICAL: 'text-rose-600 bg-rose-50 dark:bg-rose-950/40 dark:text-rose-400 border-rose-200 dark:border-rose-800',
}

const OUTCOME_BADGES = {
  CONFIRMED_FRAUD: 'text-rose-700 bg-rose-50 dark:bg-rose-950/50 dark:text-rose-300 border-rose-200 dark:border-rose-800',
  LEGITIMATE_TRANSACTION: 'text-emerald-700 bg-emerald-50 dark:bg-emerald-950/50 dark:text-emerald-300 border-emerald-200 dark:border-emerald-800',
  FALSE_POSITIVE_ALERT: 'text-purple-700 bg-purple-50 dark:bg-purple-950/50 dark:text-purple-300 border-purple-200 dark:border-purple-800',
  INSUFFICIENT_EVIDENCE: 'text-amber-700 bg-amber-50 dark:bg-amber-950/50 dark:text-amber-300 border-amber-200 dark:border-amber-800',
  UNVERIFIED: 'text-slate-600 bg-slate-100 dark:bg-slate-800 dark:text-slate-300 border-slate-200 dark:border-slate-700',
}

export default function FraudIntelligence() {
  const [activeTab, setActiveTab] = useState('overview')
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState(null)
  const [actionMsg, setActionMsg] = useState(null)

  // Data states
  const [overview, setOverview] = useState(null)
  const [trends, setTrends] = useState([])
  const [trendDays, setTrendDays] = useState(14)
  const [rulePerformance, setRulePerformance] = useState([])
  const [fpAnalysis, setFpAnalysis] = useState(null)
  const [featureReport, setFeatureReport] = useState(null)
  const [datasetMeta, setDatasetMeta] = useState(null)
  const [models, setModels] = useState([])
  const [shadowMetrics, setShadowMetrics] = useState(null)
  const [shadowPage, setShadowPage] = useState(null)
  const [shadowLoading, setShadowLoading] = useState(false)
  const [shadowError, setShadowError] = useState(null)
  const [shadowFilters, setShadowFilters] = useState({
    page: 0,
    size: 10,
    modelVersion: '',
    agreement: '',
    mlPrediction: '',
    ruleRiskLevel: '',
  })

  // Sprint 3D ML Evaluation & Calibration state
  const [evalSummary, setEvalSummary] = useState(null)
  const [evalHistory, setEvalHistory] = useState([])
  const [evalLoading, setEvalLoading] = useState(false)
  const [evalError, setEvalError] = useState(null)

  // Sprint 4 Governance & Canary state
  const [promoRequests, setPromoRequests] = useState([])
  const [canaryStatus, setCanaryStatus] = useState(null)
  const [canaryMonitoring, setCanaryMonitoring] = useState(null)
  const [rollbackRecs, setRollbackRecs] = useState(null)
  const [govHistory, setGovHistory] = useState([])
  const [govModels, setGovModels] = useState([])
  const [govStats, setGovStats] = useState(null)
  const [selectedGovModelId, setSelectedGovModelId] = useState(null)
  const [selectedModelEvidence, setSelectedModelEvidence] = useState(null)
  const [selectedModelHistory, setSelectedModelHistory] = useState([])
  const [govLoading, setGovLoading] = useState(false)

  // Sprint 9 ML Monitoring & Drift Center state
  const [monSummary, setMonSummary] = useState(null)
  const [monLatest, setMonLatest] = useState(null)
  const [monRuns, setMonRuns] = useState([])
  const [monAlerts, setMonAlerts] = useState([])
  const [monLoading, setMonLoading] = useState(false)

  // Sprint 5 Dataset Operations & Label Quality state
  const [dsQuality, setDsQuality] = useState(null)
  const [dsManifest, setDsManifest] = useState(null)
  const [dsVersions, setDsVersions] = useState([])
  const [adjQueue, setAdjQueue] = useState(null)
  const [adjOutcomeFilter, setAdjOutcomeFilter] = useState('')
  const [adjMaturityFilter, setAdjMaturityFilter] = useState('')
  const [adjPriorityFilter, setAdjPriorityFilter] = useState('')
  const [adjSearch, setAdjSearch] = useState('')
  const [collectionHealth, setCollectionHealth] = useState(null)
  const [collectionTrends, setCollectionTrends] = useState(null)
  const [collectionTrendPeriod, setCollectionTrendPeriod] = useState('30d')
  const [datasetMilestones, setDatasetMilestones] = useState(null)
  const [infraIntegrity, setInfraIntegrity] = useState(null)
  const [dsOpsLoading, setDsOpsLoading] = useState(false)

  // Sprint 6-8 ML Experiment & Research Evaluation state
  const [expOverview, setExpOverview] = useState(null)
  const [expList, setExpList] = useState([])
  const [expRec, setExpRec] = useState(null)
  const [researchSummary, setResearchSummary] = useState(null)
  const [expLoading, setExpLoading] = useState(false)
  const [newExp, setNewExp] = useState({
    experimentName: '',
    datasetVersion: '',
    algorithm: 'logistic_regression',
    splitStrategy: 'stratified',
    imbalanceStrategy: 'class_weight',
    randomSeed: 42,
    maxCombinations: 4,
  })

  // Explainability lookup state
  const [explainOrderId, setExplainOrderId] = useState('')
  const [selectedExplanation, setSelectedExplanation] = useState(null)
  const [explainLoading, setExplainLoading] = useState(false)

  // Export state
  const [exporting, setExporting] = useState(false)
  const [includeUnlabeled, setIncludeUnlabeled] = useState(false)

  // Model registration modal state
  const [showModelModal, setShowModelModal] = useState(false)
  const [selectedModelId, setSelectedModelId] = useState(null)
  const [newModel, setNewModel] = useState({
    modelId: '',
    modelName: '',
    modelVersion: '1.0.0',
    modelType: 'LIGHTGBM',
    featureSchemaVersion: '1.0.0',
    trainingDatasetVersion: 'dataset-v1',
    description: '',
    status: 'INACTIVE',
    accuracy: '0.94',
    aucRoc: '0.96',
    f1: '0.89'
  })

  const loadAllData = async () => {
    setLoading(true)
    setError(null)
    try {
      const [
        overviewData,
        trendsData,
        rulesData,
        fpData,
        featuresData,
        metaData,
        modelsData,
        shadowData
      ] = await Promise.all([
        getFraudIntelligenceOverview(),
        getFraudTrends(trendDays),
        getRulePerformance(),
        getFalsePositiveAnalysis(),
        getFeatureQualityReport(),
        getDatasetMetadata(),
        getFraudModels(),
        getShadowMetrics()
      ])

      setOverview(overviewData)
      setTrends(trendsData || [])
      setRulePerformance(rulesData || [])
      setFpAnalysis(fpData)
      setFeatureReport(featuresData)
      setDatasetMeta(metaData)
      setModels(modelsData || [])
      setShadowMetrics(shadowData)
    } catch (err) {
      setError(err?.response?.data?.message || err?.message || 'Failed to load fraud intelligence data.')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    loadAllData()
  }, [trendDays])

  const loadShadowEvaluations = async (overrides = {}) => {
    const next = { ...shadowFilters, ...overrides }
    setShadowLoading(true)
    setShadowError(null)
    try {
      const params = { page: next.page, size: next.size }
      if (next.modelVersion) params.modelVersion = next.modelVersion.trim()
      if (next.agreement !== '') params.agreement = next.agreement === 'true'
      if (next.mlPrediction) params.mlPrediction = next.mlPrediction
      if (next.ruleRiskLevel) params.ruleRiskLevel = next.ruleRiskLevel
      const pageData = await getShadowEvaluations(params)
      setShadowPage(pageData)
    } catch (err) {
      setShadowError(err?.response?.data?.message || err?.message || 'Failed to load shadow evaluations.')
    } finally {
      setShadowLoading(false)
    }
  }

  useEffect(() => {
    if (activeTab === 'ml-shadow') {
      loadShadowEvaluations()
    }
    if (activeTab === 'ml-evaluation') {
      loadModelEvaluationData()
    }
    if (activeTab === 'governance') {
      loadGovernanceData()
    }
    if (activeTab === 'dataset-ops') {
      loadDatasetOpsData()
    }
    if (activeTab === 'experiments') {
      loadExperimentsData()
    }
    if (activeTab === 'ml-monitoring') {
      loadMlMonitoringData()
    }
    if (activeTab === 'label-dataset-center') {
      loadLabelDatasetCenterData()
    }
    if (activeTab === 'advanced-research') {
      loadAdvancedResearchData()
    }
    if (activeTab === 'research-validation') {
      loadResearchValidationData()
    }
    if (activeTab === 'experiment-orchestration') {
      loadOrchestrationData()
    }
    if (activeTab === 'research-governance') {
      loadResearchGovernanceData()
    }
    if (activeTab === 'research-analytics') {
      loadResearchAnalyticsData()
    }
    if (activeTab === 'research-insights') {
      loadResearchInsightsData()
    }
    if (activeTab === 'platform-health') {
      loadPlatformHealthData()
    }
    if (activeTab === 'security-center') {
      loadSecurityCenterData()
    }
    if (activeTab === 'operations-recovery') {
      loadOperationsRecoveryData()
    }
    if (activeTab === 'deployment-readiness') {
      loadDeploymentReadinessData()
    }
  }, [activeTab, shadowFilters.page, shadowFilters.agreement, shadowFilters.mlPrediction, shadowFilters.ruleRiskLevel, shadowFilters.modelVersion, adjOutcomeFilter, adjMaturityFilter, adjPriorityFilter, collectionTrendPeriod])

  // Sprint 18: Research Security Center state
  const [s18Loading, setS18Loading] = useState(false)
  const [s18Overview, setS18Overview] = useState(null)
  const [s18Events, setS18Events] = useState([])
  const [s18AuditFindings, setS18AuditFindings] = useState([])
  const [s18CategoryFilter, setS18CategoryFilter] = useState('')

  const loadSecurityCenterData = async (cat = s18CategoryFilter) => {
    setS18Loading(true)
    try {
      const [ov, ev, aud] = await Promise.all([
        getResearchSecurityOverview(),
        getResearchSecurityEvents(cat, '', 0, 20),
        getResearchSecurityAuditFindings(),
      ])
      setS18Overview(ov)
      setS18Events(ev?.content || [])
      setS18AuditFindings(aud || [])
    } catch (err) {
      console.error('Failed to load Sprint 18 security center:', err)
    } finally {
      setS18Loading(false)
    }
  }

  // Sprint 19: Operations & Recovery Center state
  const [s19Loading, setS19Loading] = useState(false)
  const [s19ActionLoading, setS19ActionLoading] = useState(false)
  const [s19Overview, setS19Overview] = useState(null)
  const [s19Readiness, setS19Readiness] = useState(null)
  const [s19RecoveryRecords, setS19RecoveryRecords] = useState([])
  const [s19RetryStats, setS19RetryStats] = useState(null)
  const [s19IntegrityHistory, setS19IntegrityHistory] = useState([])
  const [s19DbReadiness, setS19DbReadiness] = useState(null)
  const [s19BackupStatus, setS19BackupStatus] = useState(null)
  const [s19RestoreReadiness, setS19RestoreReadiness] = useState(null)
  const [s19Timeline, setS19Timeline] = useState([])
  const [s19Recommendations, setS19Recommendations] = useState([])
  const [s19MlSafety, setS19MlSafety] = useState(null)
  const [s19ActionMsg, setS19ActionMsg] = useState(null)

  const loadOperationsRecoveryData = async () => {
    setS19Loading(true)
    try {
      const [ov, rd, rr, rs, ih, dbr, bv, rtr, tl, rec, ml] = await Promise.all([
        getOperationsOverview(),
        getOperationalReadiness(),
        getRecoveryRecords(0, 10),
        getRetryStatistics(),
        getArtifactIntegrityHistory(0, 10),
        getDatabaseRecoveryReadiness(),
        getBackupValidationStatus(),
        getRestoreTestReadiness(),
        getOperationalTimeline(0, 20),
        getRecoveryRecommendations(0, 10),
        getMlSafetyStatus(),
      ])
      setS19Overview(ov)
      setS19Readiness(rd)
      setS19RecoveryRecords(rr?.content || [])
      setS19RetryStats(rs)
      setS19IntegrityHistory(ih?.content || [])
      setS19DbReadiness(dbr)
      setS19BackupStatus(bv)
      setS19RestoreReadiness(rtr)
      setS19Timeline(tl?.content || [])
      setS19Recommendations(rec?.content || [])
      setS19MlSafety(ml)
    } catch (err) {
      console.error('Failed to load Sprint 19 operations/recovery:', err)
    } finally {
      setS19Loading(false)
    }
  }

  const handleDetectStaleExperiments = async () => {
    setS19ActionLoading(true)
    setS19ActionMsg(null)
    try {
      const result = await detectStaleExperiments()
      setS19ActionMsg(`Stale detection complete: ${result.markedInterrupted} marked INTERRUPTED, ${result.skipped} skipped.`)
      await loadOperationsRecoveryData()
    } catch (err) {
      setS19ActionMsg('Stale detection failed: ' + (err?.response?.data?.message || err.message))
    } finally {
      setS19ActionLoading(false)
    }
  }

  const handleValidateArtifactIntegrity = async () => {
    setS19ActionLoading(true)
    setS19ActionMsg(null)
    try {
      const result = await validateArtifactIntegrity()
      setS19ActionMsg(`Artifact integrity check: ${result.totalArtifactsChecked} checked, ${result.valid} valid, ${result.missing} missing, ${result.checksumMismatch} checksum mismatches.`)
      await loadOperationsRecoveryData()
    } catch (err) {
      setS19ActionMsg('Artifact integrity check failed: ' + (err?.response?.data?.message || err.message))
    } finally {
      setS19ActionLoading(false)
    }
  }

  // Sprint 20: Deployment Readiness & Configuration Governance state
  const [s20Loading, setS20Loading] = useState(false)
  const [s20ActionLoading, setS20ActionLoading] = useState(false)
  const [s20Overview, setS20Overview] = useState(null)
  const [s20Inventory, setS20Inventory] = useState(null)
  const [s20Drift, setS20Drift] = useState(null)
  const [s20Security, setS20Security] = useState(null)
  const [s20Deps, setS20Deps] = useState(null)
  const [s20Migrations, setS20Migrations] = useState(null)
  const [s20ApiCompat, setS20ApiCompat] = useState(null)
  const [s20History, setS20History] = useState([])
  const [s20Findings, setS20Findings] = useState([])
  const [s20ActionMsg, setS20ActionMsg] = useState(null)

  const loadDeploymentReadinessData = async () => {
    setS20Loading(true)
    try {
      const [ov, inv, dr, sec, dep, mig, api, hist, fnd] = await Promise.all([
        getDeploymentReadinessOverview(),
        getConfigInventory(),
        getConfigDrift(),
        getSecurityReadinessCheck(),
        getDependencyCompatibilityCheck(),
        getMigrationReadinessCheck(),
        getApiCompatibilityCheck(),
        getDeploymentReadinessHistory(0, 10),
        getReleaseRiskFindings('', 0, 20),
      ])
      setS20Overview(ov)
      setS20Inventory(inv)
      setS20Drift(dr)
      setS20Security(sec)
      setS20Deps(dep)
      setS20Migrations(mig)
      setS20ApiCompat(api)
      setS20History(hist?.content || [])
      setS20Findings(fnd?.content || [])
    } catch (err) {
      console.error('Failed to load Sprint 20 deployment readiness:', err)
    } finally {
      setS20Loading(false)
    }
  }

  const handleRunDeploymentAssessment = async () => {
    setS20ActionLoading(true)
    setS20ActionMsg(null)
    try {
      const res = await runDeploymentReadinessAssessment()
      setS20ActionMsg(`Assessment ${res.assessmentId} completed: ${res.readinessStatus} (${res.passCount} PASS, ${res.warningCount} WARN, ${res.failCount} FAIL)`)
      await loadDeploymentReadinessData()
    } catch (err) {
      setS20ActionMsg('Assessment failed: ' + (err?.response?.data?.message || err.message))
    } finally {
      setS20ActionLoading(false)
    }
  }

  const handleExportEvidence = async (assessmentId) => {
    try {
      const ev = await exportReleaseReadinessEvidence(assessmentId)
      const blob = new Blob([JSON.stringify(ev, null, 2)], { type: 'application/json' })
      const url = URL.createObjectURL(blob)
      const a = document.createElement('a')
      a.href = url
      a.download = `shopivo-release-evidence-${assessmentId}.json`
      a.click()
      URL.revokeObjectURL(url)
      setS20ActionMsg(`Exported secret-free release evidence for ${assessmentId}.`)
    } catch (err) {
      setS20ActionMsg('Evidence export failed: ' + (err?.response?.data?.message || err.message))
    }
  }

  // Sprint 17: Research Platform Health, Integrity & Performance state
  const [s17Loading, setS17Loading] = useState(false)
  const [s17Overview, setS17Overview] = useState(null)
  const [s17Runs, setS17Runs] = useState([])
  const [s17Findings, setS17Findings] = useState([])
  const [s17SeverityFilter, setS17SeverityFilter] = useState('')

  const loadPlatformHealthData = async (sev = s17SeverityFilter) => {
    setS17Loading(true)
    try {
      const [ov, runs, findings] = await Promise.all([
        getResearchPlatformHealthOverview(),
        getResearchIntegrityRuns(0, 10),
        getResearchIntegrityFindings(sev, '', 0, 20),
      ])
      setS17Overview(ov)
      setS17Runs(runs?.content || [])
      setS17Findings(findings?.content || [])
    } catch (err) {
      console.error('Failed to load Sprint 17 platform health:', err)
    } finally {
      setS17Loading(false)
    }
  }

  const handleS17RunIntegrity = async () => {
    setS17Loading(true)
    try {
      await runResearchIntegrityValidation()
      await loadPlatformHealthData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to run integrity validation')
    } finally {
      setS17Loading(false)
    }
  }

  const handleS17ExportFindings = async () => {
    try {
      const blob = await exportResearchIntegrityFindings()
      const url = window.URL.createObjectURL(new Blob([blob], { type: 'application/json' }))
      const a = document.createElement('a')
      a.href = url
      a.download = 'research-integrity-findings.json'
      a.click()
      window.URL.revokeObjectURL(url)
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to export integrity findings')
    }
  }

  // Sprint 16: Automated Research Insights Engine state
  const [s16Loading, setS16Loading] = useState(false)
  const [s16Overview, setS16Overview] = useState(null)
  const [s16Insights, setS16Insights] = useState([])
  const [s16Rules, setS16Rules] = useState([])
  const [s16Filters, setS16Filters] = useState({ category: '', severity: '', status: '', search: '' })

  const loadResearchInsightsData = async (filters = s16Filters) => {
    setS16Loading(true)
    try {
      const [ov, list, rules] = await Promise.all([
        getResearchInsightsOverview(),
        getResearchInsights(filters.category, filters.severity, filters.status, filters.search, 0, 20),
        getResearchInsightRules(),
      ])
      setS16Overview(ov)
      setS16Insights(list?.content || [])
      setS16Rules(rules || [])
    } catch (err) {
      console.error('Failed to load Sprint 16 insights:', err)
    } finally {
      setS16Loading(false)
    }
  }

  const handleS16Generate = async () => {
    setS16Loading(true)
    try {
      await generateResearchInsights()
      await loadResearchInsightsData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to generate insights')
    } finally {
      setS16Loading(false)
    }
  }

  const handleS16Lifecycle = async (insightId, action) => {
    try {
      if (action === 'acknowledge') {
        await acknowledgeResearchInsight(insightId, 'Acknowledged by admin')
      } else if (action === 'resolve') {
        await resolveResearchInsight(insightId, 'Resolved after evidence verification')
      } else if (action === 'dismiss') {
        const reason = window.prompt('Enter mandatory dismissal reason:')
        if (!reason || !reason.trim()) return
        await dismissResearchInsight(insightId, reason.trim())
      }
      await loadResearchInsightsData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to update insight status')
    }
  }

  // Sprint 15: Research Analytics & Decision Intelligence state
  const [s15Loading, setS15Loading] = useState(false)
  const [s15Error, setS15Error] = useState(null)
  const [s15Overview, setS15Overview] = useState(null)
  const [s15Datasets, setS15Datasets] = useState(null)
  const [s15Experiments, setS15Experiments] = useState(null)
  const [s15Models, setS15Models] = useState(null)
  const [s15Governance, setS15Governance] = useState(null)
  const [s15Repro, setS15Repro] = useState(null)
  const [s15Monitoring, setS15Monitoring] = useState(null)
  const [s15Activity, setS15Activity] = useState([])
  const [s15Trends, setS15Trends] = useState(null)
  const [s15CategoryFilter, setS15CategoryFilter] = useState('')

  const loadResearchAnalyticsData = async (category = s15CategoryFilter) => {
    setS15Loading(true)
    setS15Error(null)
    try {
      const [ov, ds, ex, md, gv, rp, mn, act, tr] = await Promise.all([
        getResearchAnalyticsOverview(),
        getResearchAnalyticsDatasets(),
        getResearchAnalyticsExperiments(),
        getResearchAnalyticsModels(),
        getResearchAnalyticsGovernance(),
        getResearchAnalyticsReproducibility(),
        getResearchAnalyticsMonitoring(),
        getResearchAnalyticsActivity(category, 0, 15),
        getResearchAnalyticsTrends(),
      ])
      setS15Overview(ov)
      setS15Datasets(ds)
      setS15Experiments(ex)
      setS15Models(md)
      setS15Governance(gv)
      setS15Repro(rp)
      setS15Monitoring(mn)
      setS15Activity(act?.content || [])
      setS15Trends(tr)
    } catch (err) {
      setS15Error(err?.response?.data?.message || 'Failed to load research analytics.')
    } finally {
      setS15Loading(false)
    }
  }

  // Sprint 14: Research Governance, Quality Gates & Lineage state
  const [s14Loading, setS14Loading] = useState(false)
  const [s14Policies, setS14Policies] = useState([])
  const [s14Assessments, setS14Assessments] = useState([])
  const [s14LatestAsm, setS14LatestAsm] = useState(null)
  const [s14Lineage, setS14Lineage] = useState(null)
  const [s14Repro, setS14Repro] = useState(null)
  const [s14Remediation, setS14Remediation] = useState(null)
  const [s14DatasetInput, setS14DatasetInput] = useState('')
  const [s14PolicyForm, setS14PolicyForm] = useState({
    policyName: 'SHOPIVO Research Policy',
    policyVersion: '1.0.0',
    minSamples: 50,
    minPositiveSamples: 10,
    minNegativeSamples: 20,
    minLabelCoveragePct: 70,
  })

  const loadResearchGovernanceData = async (ds = '') => {
    setS14Loading(true)
    try {
      const [pols, asms, rem] = await Promise.all([
        getResearchPolicies(0, 15),
        getResearchGovernanceAssessments(ds, 0, 15),
        getResearchGovernanceRemediation(ds),
      ])
      setS14Policies(pols?.content || [])
      const list = asms?.content || []
      setS14Assessments(list)
      if (list.length > 0) setS14LatestAsm(list[0])
      setS14Remediation(rem)
      if (ds) {
        const [lin, rep] = await Promise.all([
          getResearchGovernanceLineage(ds),
          getResearchGovernanceReproducibility(ds),
        ])
        setS14Lineage(lin)
        setS14Repro(rep)
      }
    } catch (err) {
      console.error('Failed to load Sprint 14 research governance:', err)
    } finally {
      setS14Loading(false)
    }
  }

  const handleS14CreatePolicy = async (e) => {
    e.preventDefault()
    try {
      await createResearchPolicy(s14PolicyForm)
      await loadResearchGovernanceData(s14DatasetInput.trim())
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to save research policy')
    }
  }

  const handleS14Assess = async (e) => {
    e.preventDefault()
    if (!s14DatasetInput.trim()) return
    try {
      const res = await runResearchGovernanceAssessment(s14DatasetInput.trim())
      setS14LatestAsm(res)
      await loadResearchGovernanceData(s14DatasetInput.trim())
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to run governance assessment')
    }
  }

  // Sprint 13: Experiment Orchestration, Reproducibility & Evidence state
  const [s13Loading, setS13Loading] = useState(false)
  const [s13Configs, setS13Configs] = useState([])
  const [s13Batches, setS13Batches] = useState([])
  const [s13Runs, setS13Runs] = useState([])
  const [s13Artifacts, setS13Artifacts] = useState([])
  const [s13Bundles, setS13Bundles] = useState([])
  const [s13BundleDataset, setS13BundleDataset] = useState('')
  const [s13CfgForm, setS13CfgForm] = useState({
    experimentName: '',
    researchObjective: 'Offline fraud model benchmarking',
    datasetVersion: '',
    algorithm: 'random_forest',
    evaluationStrategy: 'GROUP_CHRONOLOGICAL',
    randomSeed: 42,
  })

  const loadOrchestrationData = async () => {
    setS13Loading(true)
    try {
      const [cfgs, batches, runs, arts, bnds] = await Promise.all([
        getOrchestrationConfigs(0, 15),
        getOrchestrationBatches(0, 15),
        getOrchestrationRuns(0, 20),
        getOrchestrationArtifacts(0, 20),
        getResearchEvidenceBundles(0, 15),
      ])
      setS13Configs(cfgs?.content || [])
      setS13Batches(batches?.content || [])
      setS13Runs(runs?.content || [])
      setS13Artifacts(arts?.content || [])
      setS13Bundles(bnds?.content || [])
    } catch (err) {
      console.error('Failed to load Sprint 13 orchestration data:', err)
    } finally {
      setS13Loading(false)
    }
  }

  const handleS13SaveConfig = async (e) => {
    e.preventDefault()
    try {
      await createOrchestrationConfig(s13CfgForm)
      await loadOrchestrationData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to save experiment config')
    }
  }

  const handleS13LaunchBatch = async (configId) => {
    try {
      await createOrchestrationBatch({
        batchName: `Batch for ${configId}`,
        configIds: [configId],
        maxConcurrency: 2,
        maxRetries: 2,
      })
      await loadOrchestrationData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to launch batch')
    }
  }

  const handleS13CreateBundle = async (e) => {
    e.preventDefault()
    if (!s13BundleDataset.trim()) return
    try {
      await createResearchEvidenceBundle(s13BundleDataset.trim())
      await loadOrchestrationData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to generate evidence bundle')
    }
  }

  const handleS13ExportZip = async (bundleId) => {
    try {
      const blob = await exportResearchEvidenceBundleZip(bundleId)
      const url = window.URL.createObjectURL(new Blob([blob], { type: 'application/zip' }))
      const a = document.createElement('a')
      a.href = url
      a.download = `${bundleId}-evidence.zip`
      a.click()
      window.URL.revokeObjectURL(url)
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to export ZIP bundle')
    }
  }

  // Sprint 12: Research Validation & Operational Decision Intelligence state
  const [s12Loading, setS12Loading] = useState(false)
  const [s12Error, setS12Error] = useState(null)
  const [s12Sufficiency, setS12Sufficiency] = useState(null)
  const [s12Confidence, setS12Confidence] = useState(null)
  const [s12Robustness, setS12Robustness] = useState(null)
  const [s12OperatingPoints, setS12OperatingPoints] = useState(null)
  const [s12RuleVsMl, setS12RuleVsMl] = useState(null)
  const [s12DecisionReport, setS12DecisionReport] = useState(null)
  const [s12Workload, setS12Workload] = useState(null)
  const [s12WorkloadForm, setS12WorkloadForm] = useState({
    dailyTxVolume: 10000,
    flaggedRate: 0.05,
    precision: 0.6,
    avgReviewMinutes: 8,
    workHoursPerDay: 7.5,
    reviewersAvailable: 5,
  })

  const loadResearchValidationData = async () => {
    setS12Loading(true)
    setS12Error(null)
    try {
      const [suff, conf, rob, op, rvm, rep] = await Promise.all([
        getValidationSufficiency(),
        getValidationConfidence(),
        getValidationRobustness(),
        getValidationOperatingPoints(),
        getValidationRuleVsMl(),
        getValidationDecisionReport(),
      ])
      setS12Sufficiency(suff)
      setS12Confidence(conf)
      setS12Robustness(rob)
      setS12OperatingPoints(op)
      setS12RuleVsMl(rvm)
      setS12DecisionReport(rep)
    } catch (err) {
      setS12Error(err?.response?.data?.message || 'Failed to load research validation data.')
    } finally {
      setS12Loading(false)
    }
  }

  const handleS12WorkloadEstimate = async (e) => {
    e.preventDefault()
    try {
      const res = await estimateValidationWorkload(s12WorkloadForm)
      setS12Workload(res)
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to compute workload estimate')
    }
  }

  // Sprint 11: Advanced Research & Explainability state
  const [s11Loading, setS11Loading] = useState(false)
  const [s11FeatureGroups, setS11FeatureGroups] = useState(null)
  const [s11Comparison, setS11Comparison] = useState(null)
  const [s11Explainability, setS11Explainability] = useState(null)
  const [s11History, setS11History] = useState([])
  const [s11CostFp, setS11CostFp] = useState(10)
  const [s11CostFn, setS11CostFn] = useState(200)
  const [s11AblationForm, setS11AblationForm] = useState({
    datasetVersion: '',
    algorithm: 'random_forest',
    selectedGroups: ['core_transaction', 'customer_behavioral', 'velocity'],
  })

  const loadAdvancedResearchData = async () => {
    setS11Loading(true)
    try {
      const [fg, cmp, exp, hist] = await Promise.all([
        getResearchFeatureGroups(),
        getResearchModelComparison(s11CostFp, s11CostFn),
        getResearchExplainability(),
        getResearchHistory(0, 20),
      ])
      setS11FeatureGroups(fg)
      setS11Comparison(cmp)
      setS11Explainability(exp)
      setS11History(hist?.content || [])
    } catch (err) {
      console.error('Failed to load Sprint 11 research data:', err)
    } finally {
      setS11Loading(false)
    }
  }

  const toggleS11Group = (name) => {
    setS11AblationForm((prev) => ({
      ...prev,
      selectedGroups: prev.selectedGroups.includes(name)
        ? prev.selectedGroups.filter((g) => g !== name)
        : [...prev.selectedGroups, name],
    }))
  }

  const handleS11QueueAblation = async (e) => {
    e.preventDefault()
    if (!s11AblationForm.datasetVersion.trim()) {
      alert('Dataset version is required.')
      return
    }
    try {
      await requestResearchAblation({
        datasetVersion: s11AblationForm.datasetVersion.trim(),
        algorithm: s11AblationForm.algorithm,
        featureGroups: s11AblationForm.selectedGroups,
      })
      await loadAdvancedResearchData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to queue ablation experiment')
    }
  }

  // Sprint 10: Label & Dataset Intelligence Center state
  const [s10Loading, setS10Loading] = useState(false)
  const [s10Quality, setS10Quality] = useState(null)
  const [s10Labels, setS10Labels] = useState([])
  const [s10Datasets, setS10Datasets] = useState([])
  const [s10AccessLogs, setS10AccessLogs] = useState([])
  const [s10SelectedManifest, setS10SelectedManifest] = useState(null)
  const [s10SelectedLeakage, setS10SelectedLeakage] = useState(null)
  const [s10SelectedReadiness, setS10SelectedReadiness] = useState(null)
  const [s10BuilderForm, setS10BuilderForm] = useState({
    datasetVersion: '',
    constructionMode: 'STRICT_ADJUDICATED',
    splitStrategy: 'GROUP_CHRONOLOGICAL',
    exportFormat: 'CSV',
  })

  const loadLabelDatasetCenterData = async () => {
    setS10Loading(true)
    try {
      const [qual, lbls, dsets, logs] = await Promise.all([
        getTrustedLabelQuality(),
        getTrustedLabels('', '', 0, 20),
        getDatasetBuilderInventory(0, 15),
        getDatasetBuilderAccessHistory(0, 15),
      ])
      setS10Quality(qual)
      setS10Labels(lbls?.content || [])
      setS10Datasets(dsets?.content || [])
      setS10AccessLogs(logs?.content || [])
    } catch (err) {
      console.error('Failed to load Sprint 10 Label & Dataset Center:', err)
    } finally {
      setS10Loading(false)
    }
  }

  const handleS10Review = async (labelUuid, reviewStatus) => {
    try {
      await reviewTrustedLabel(labelUuid, reviewStatus, `Admin marked ${reviewStatus}`)
      await loadLabelDatasetCenterData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to review label')
    }
  }

  const handleS10Correct = async (labelUuid) => {
    const newOutcome = window.prompt('Enter corrected outcome (CONFIRMED_FRAUD, CONFIRMED_LEGITIMATE, INCONCLUSIVE, PENDING_INVESTIGATION, LABEL_REQUIRES_REVIEW):')
    if (!newOutcome) return
    const reason = window.prompt('Enter mandatory correction reason:')
    if (!reason || !reason.trim()) return
    try {
      await correctTrustedLabel(labelUuid, newOutcome.trim(), reason.trim())
      await loadLabelDatasetCenterData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to correct label')
    }
  }

  const handleS10Dispute = async (labelUuid) => {
    const reason = window.prompt('Enter dispute reason:')
    if (!reason || !reason.trim()) return
    try {
      await disputeTrustedLabel(labelUuid, reason.trim())
      await loadLabelDatasetCenterData()
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to dispute label')
    }
  }

  const handleS10BuildDataset = async (e) => {
    e.preventDefault()
    try {
      const created = await createDatasetBuilderVersion({
        datasetVersion: s10BuilderForm.datasetVersion || undefined,
        constructionMode: s10BuilderForm.constructionMode,
        splitStrategy: s10BuilderForm.splitStrategy,
        exportFormat: s10BuilderForm.exportFormat,
      })
      await loadLabelDatasetCenterData()
      await handleInspectDatasetVersion(created.datasetVersion)
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to build dataset version')
    }
  }

  const handleInspectDatasetVersion = async (datasetVersion) => {
    try {
      const [manifest, leakage, readiness] = await Promise.all([
        getDatasetBuilderManifest(datasetVersion),
        getDatasetBuilderLeakage(datasetVersion),
        getDatasetBuilderReadiness(datasetVersion),
      ])
      setS10SelectedManifest(manifest)
      setS10SelectedLeakage(leakage)
      setS10SelectedReadiness(readiness)
    } catch (err) {
      alert(err?.response?.data?.message || 'Failed to load dataset validation details')
    }
  }

  const loadMlMonitoringData = async () => {
    setMonLoading(true)
    try {
      const [sum, lat, runs, alerts] = await Promise.all([
        getMlMonitoringSummary(),
        getLatestMonitoringRun(),
        getMonitoringRuns(0, 15),
        getMonitoringAlerts('', 0, 20),
      ])
      setMonSummary(sum)
      setMonLatest(lat)
      setMonRuns(runs?.content || [])
      setMonAlerts(alerts?.content || [])
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to load ML monitoring data.' })
    } finally {
      setMonLoading(false)
    }
  }

  const handleTriggerMonitoringRun = async () => {
    try {
      await triggerMonitoringRun({})
      setActionMsg({ type: 'success', text: 'Advisory ML monitoring run completed.' })
      await loadMlMonitoringData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to trigger monitoring run.' })
    }
  }

  const handleMonitoringAlertAction = async (alertId, action) => {
    try {
      if (action === 'acknowledge') {
        await acknowledgeMonitoringAlert(alertId)
        setActionMsg({ type: 'success', text: `Monitoring alert ${alertId} acknowledged.` })
      } else {
        const notes = window.prompt(`Resolution notes for alert ${alertId}:`, 'Reviewed by admin')
        if (notes === null) return
        await resolveMonitoringAlert(alertId, notes)
        setActionMsg({ type: 'success', text: `Monitoring alert ${alertId} resolved.` })
      }
      await loadMlMonitoringData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Monitoring alert action failed.' })
    }
  }

  const loadExperimentsData = async () => {
    setExpLoading(true)
    try {
      const [ov, list, rec, vers, resSum] = await Promise.all([
        getExperimentOverview(),
        getExperiments(0, 15),
        getExperimentRecommendations(),
        getDatasetVersions(0, 15),
        getResearchEvaluationSummary().catch(() => null),
      ])
      setExpOverview(ov)
      setExpList(list?.content || [])
      setExpRec(rec)
      setDsVersions(vers?.content || [])
      setResearchSummary(resSum)
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to load ML experiments.' })
    } finally {
      setExpLoading(false)
    }
  }

  const handleCreateExperiment = async (e) => {
    e.preventDefault()
    try {
      await createExperiment({
        ...newExp,
        randomSeed: Number(newExp.randomSeed),
        maxCombinations: Number(newExp.maxCombinations),
      })
      setActionMsg({ type: 'success', text: `Experiment '${newExp.experimentName}' queued.` })
      setNewExp({ ...newExp, experimentName: '' })
      loadExperimentsData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const handleCancelExperiment = async (experimentId) => {
    try {
      await cancelExperiment(experimentId)
      setActionMsg({ type: 'success', text: `Experiment ${experimentId} cancelled.` })
      loadExperimentsData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const loadDatasetOpsData = async () => {
    setDsOpsLoading(true)
    try {
      const qParams = { page: 0, size: 10, sortBy: 'priority' }
      if (adjOutcomeFilter) qParams.outcome = adjOutcomeFilter
      if (adjMaturityFilter) qParams.labelMaturity = adjMaturityFilter
      if (adjPriorityFilter) qParams.reviewPriority = adjPriorityFilter
      if (adjSearch.trim()) qParams.search = adjSearch.trim()
      const [qual, man, vers, queue, colHealth, colTrends, dsMilestones, infra] = await Promise.all([
        getDatasetQuality(),
        getFeatureManifest(),
        getDatasetVersions(0, 10),
        getAdjudicationQueue(qParams),
        getFraudCollectionHealth().catch(() => null),
        getCollectionTrends(collectionTrendPeriod).catch(() => null),
        getDatasetMilestones().catch(() => null),
        getInfrastructureIntegrity().catch(() => null),
      ])
      setDsQuality(qual)
      setDsManifest(man)
      setDsVersions(vers?.content || [])
      setAdjQueue(queue)
      setCollectionHealth(colHealth)
      setCollectionTrends(colTrends)
      setDatasetMilestones(dsMilestones)
      setInfraIntegrity(infra)
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to load dataset operations data.' })
    } finally {
      setDsOpsLoading(false)
    }
  }

  const handleQuickAdjudicate = async (orderId, outcome) => {
    try {
      await adjudicateOrderRecord(orderId, {
        outcome,
        labelMaturity: 'REVIEWED',
        reason: 'Reviewed via Dataset Operations Queue',
      })
      setActionMsg({ type: 'success', text: `Order #${orderId} adjudicated as ${outcome}.` })
      loadDatasetOpsData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const handleCreateDatasetVersion = async () => {
    try {
      const tag = `ds-v${new Date().toISOString().slice(0, 19).replace(/[-:T]/g, '')}`
      await createDatasetVersion(tag)
      setActionMsg({ type: 'success', text: `Created immutable dataset version ${tag}.` })
      loadDatasetOpsData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const handleSafeExportCsv = async () => {
    try {
      const blob = await exportPrivacySafeDataset(true)
      const url = window.URL.createObjectURL(new Blob([blob]))
      const link = document.createElement('a')
      link.href = url
      link.setAttribute('download', 'shopivo_fraud_dataset_safe.csv')
      document.body.appendChild(link)
      link.click()
      link.remove()
      setActionMsg({ type: 'success', text: 'Exported privacy-safe eligible dataset CSV.' })
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const loadGovernanceData = async () => {
    setGovLoading(true)
    try {
      const [reqs, cStatus, mon, recs, hist, gModels, gStats] = await Promise.all([
        getPromotionRequests(0, 15),
        getCanaryStatus(),
        getCanaryMonitoringOverview(),
        getRollbackRecommendations(),
        getGovernanceHistory(0, 15),
        getGovernanceModels(0, 20).catch(() => ({ content: [] })),
        getGovernanceStats().catch(() => null),
      ])
      setPromoRequests(reqs?.content || [])
      setCanaryStatus(cStatus)
      setCanaryMonitoring(mon)
      setRollbackRecs(recs)
      setGovHistory(hist?.content || [])
      setGovModels(gModels?.content || [])
      setGovStats(gStats)
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to load governance & canary data.' })
    } finally {
      setGovLoading(false)
    }
  }

  const handleInspectModelGovernance = async (modelId) => {
    setSelectedGovModelId(modelId)
    try {
      const [ev, hist] = await Promise.all([
        getGovernanceModelEvidence(modelId),
        getGovernanceModelHistory(modelId, 0, 20),
      ])
      setSelectedModelEvidence(ev)
      setSelectedModelHistory(hist?.content || [])
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Failed to load model governance evidence.' })
    }
  }

  const handleModelLifecycleAction = async (modelId, action) => {
    try {
      if (action === 'submit') {
        await submitModelForValidation(modelId, {})
        setActionMsg({ type: 'success', text: `Model ${modelId} submitted for validation.` })
      } else if (action === 'approve') {
        if (!window.confirm(`Approve model ${modelId}? Approved models remain INACTIVE.`)) return
        await approveGovernanceModel(modelId, 'Approved via ML Model Governance Center (remains INACTIVE)')
        setActionMsg({ type: 'success', text: `Model ${modelId} APPROVED (remains INACTIVE).` })
      } else if (action === 'reject') {
        const reason = window.prompt(`Enter required rejection reason for model ${modelId}:`)
        if (!reason || reason.trim().length < 3) {
          setActionMsg({ type: 'error', text: 'Rejection cancelled: reason (min 3 chars) is required.' })
          return
        }
        await rejectGovernanceModel(modelId, reason.trim())
        setActionMsg({ type: 'success', text: `Model ${modelId} REJECTED.` })
      } else if (action === 'archive') {
        if (!window.confirm(`Archive model ${modelId}? Archived models cannot be approved.`)) return
        await archiveGovernanceModel(modelId, 'Archived via ML Model Governance Center')
        setActionMsg({ type: 'success', text: `Model ${modelId} ARCHIVED.` })
      }
      await loadGovernanceData()
      if (selectedGovModelId === modelId) {
        await handleInspectModelGovernance(modelId)
      }
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || 'Governance action failed.' })
    }
  }

  const handlePromotionDecision = async (requestId, approve) => {
    try {
      if (approve) {
        await approvePromotionRequest(requestId, 'Approved via Fraud Intelligence Console')
        setActionMsg({ type: 'success', text: `Promotion request ${requestId} approved.` })
      } else {
        await rejectPromotionRequest(requestId, 'Rejected via Fraud Intelligence Console')
        setActionMsg({ type: 'success', text: `Promotion request ${requestId} rejected.` })
      }
      loadGovernanceData()
      loadAllData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const handleManualRollback = async () => {
    try {
      await deactivateCanary('Manual admin rollback triggered from Governance Console')
      setActionMsg({ type: 'success', text: 'Canary deactivated (manual rollback complete).' })
      loadGovernanceData()
    } catch (err) {
      setActionMsg({ type: 'error', text: err?.response?.data?.message || err.message })
    }
  }

  const loadModelEvaluationData = async (evaluationId = null) => {
    setEvalLoading(true)
    setEvalError(null)
    try {
      const [summaryData, historyData] = await Promise.all([
        evaluationId ? getModelEvaluationDetail(evaluationId) : getModelEvaluationSummary(),
        getModelEvaluationHistory(0, 10),
      ])
      setEvalSummary(summaryData)
      setEvalHistory(historyData?.content || [])
    } catch (err) {
      setEvalError(err?.response?.data?.message || err?.message || 'Failed to load model evaluation data.')
    } finally {
      setEvalLoading(false)
    }
  }

  const handleLookupExplanation = async (idToLookup) => {
    const targetId = idToLookup || explainOrderId
    if (!targetId) return
    setExplainLoading(true)
    try {
      const data = await getOrderRiskExplanation(targetId)
      setSelectedExplanation(data)
      setActiveTab('explainability')
    } catch (err) {
      setActionMsg({ type: 'error', text: `Could not retrieve explanation for order #${targetId}: ${err?.response?.data?.message || err.message}` })
    } finally {
      setExplainLoading(false)
    }
  }

  const handleExportDataset = async () => {
    setExporting(true)
    try {
      const blob = await exportFraudDataset(includeUnlabeled)
      const url = window.URL.createObjectURL(new Blob([blob]))
      const link = document.createElement('a')
      link.href = url
      link.setAttribute('download', `shopivo_fraud_dataset_${new Date().toISOString().slice(0, 10)}.csv`)
      document.body.appendChild(link)
      link.click()
      link.parentNode.removeChild(link)
      setActionMsg({ type: 'success', text: 'Historical fraud training dataset exported successfully. Logged in audit registry.' })
    } catch (err) {
      setActionMsg({ type: 'error', text: 'Dataset export failed: ' + (err?.message || 'Unknown error') })
    } finally {
      setExporting(false)
    }
  }

  const handleModelStatusChange = async (modelId, newStatus) => {
    try {
      await updateFraudModelStatus(modelId, newStatus)
      setActionMsg({ type: 'success', text: `Model '${modelId}' status updated to ${newStatus}.` })
      const updatedModels = await getFraudModels()
      setModels(updatedModels || [])
      const updatedShadow = await getShadowMetrics()
      setShadowMetrics(updatedShadow)
    } catch (err) {
      setActionMsg({ type: 'error', text: 'Failed to update model status: ' + (err?.message || 'Error') })
    }
  }

  const handleRegisterModel = async (e) => {
    e.preventDefault()
    try {
      const metrics = {
        accuracy: parseFloat(newModel.accuracy) || 0.9,
        auc_roc: parseFloat(newModel.aucRoc) || 0.9,
        f1: parseFloat(newModel.f1) || 0.85
      }
      await registerFraudModel({
        modelId: newModel.modelId,
        modelName: newModel.modelName,
        modelVersion: newModel.modelVersion,
        modelType: newModel.modelType,
        featureSchemaVersion: newModel.featureSchemaVersion,
        trainingDatasetVersion: newModel.trainingDatasetVersion,
        description: newModel.description,
        status: newModel.status,
        evaluationMetrics: metrics
      })
      setShowModelModal(false)
      setActionMsg({ type: 'success', text: `Model '${newModel.modelId}' successfully registered in ML registry.` })
      const updatedModels = await getFraudModels()
      setModels(updatedModels || [])
    } catch (err) {
      setActionMsg({ type: 'error', text: 'Failed to register model: ' + (err?.message || 'Error') })
    }
  }

  return (
    <div className="space-y-6 pb-12">
      {/* Page Header */}
      <div className="flex flex-col sm:flex-row sm:items-center sm:justify-between gap-4 border-b border-slate-200 dark:border-slate-800 pb-5">
        <div>
          <div className="flex items-center gap-2">
            <span className="p-2 rounded-lg bg-emerald-100 dark:bg-emerald-950/60 text-emerald-600 dark:text-emerald-400">
              <BrainCircuit className="w-6 h-6" />
            </span>
            <h1 className="text-2xl font-bold text-slate-900 dark:text-white">Fraud Intelligence & ML Readiness</h1>
          </div>
          <p className="text-sm text-slate-500 dark:text-slate-400 mt-1">
            Explainable decision intelligence, false positive analytics, historical ML training datasets, and shadow-mode telemetry.
          </p>
        </div>

        <div className="flex items-center gap-3">
          <button
            onClick={loadAllData}
            disabled={loading}
            className="inline-flex items-center gap-2 px-3.5 py-2 text-sm font-medium text-slate-700 dark:text-slate-200 bg-white dark:bg-slate-800 border border-slate-300 dark:border-slate-700 rounded-lg hover:bg-slate-50 dark:hover:bg-slate-700 transition"
          >
            <RefreshCw className={`w-4 h-4 ${loading ? 'animate-spin' : ''}`} />
            Refresh Intelligence
          </button>
        </div>
      </div>

      {/* Notifications / Feedback */}
      {actionMsg && (
        <div className={`p-4 rounded-lg flex items-center justify-between text-sm ${actionMsg.type === 'success' ? 'bg-emerald-50 text-emerald-800 border border-emerald-200 dark:bg-emerald-950/40 dark:text-emerald-300 dark:border-emerald-800' : 'bg-rose-50 text-rose-800 border border-rose-200 dark:bg-rose-950/40 dark:text-rose-300 dark:border-rose-800'}`}>
          <span>{actionMsg.text}</span>
          <button onClick={() => setActionMsg(null)} className="p-1 hover:opacity-75">
            <X className="w-4 h-4" />
          </button>
        </div>
      )}

      {error && (
        <div className="p-4 rounded-lg bg-rose-50 text-rose-800 border border-rose-200 dark:bg-rose-950/40 dark:text-rose-300 dark:border-rose-800 text-sm flex items-center gap-3">
          <AlertTriangle className="w-5 h-5 flex-shrink-0" />
          <span>{error}</span>
        </div>
      )}

      {/* Navigation Tabs */}
      <div className="flex overflow-x-auto gap-2 border-b border-slate-200 dark:border-slate-800">
        {TABS.map((tab) => {
          const Icon = tab.icon
          const isActive = activeTab === tab.id
          return (
            <button
              key={tab.id}
              onClick={() => setActiveTab(tab.id)}
              className={`flex items-center gap-2 px-4 py-3 text-sm font-medium whitespace-nowrap border-b-2 transition -mb-px ${
                isActive
                  ? 'border-emerald-600 text-emerald-600 dark:border-emerald-400 dark:text-emerald-400'
                  : 'border-transparent text-slate-500 hover:text-slate-700 dark:text-slate-400 dark:hover:text-slate-200'
              }`}
            >
              <Icon className="w-4 h-4" />
              {tab.label}
            </button>
          )
        })}
      </div>

      {loading && !overview ? (
        <div className="flex flex-col items-center justify-center py-20 text-slate-500">
          <Loader2 className="w-8 h-8 animate-spin text-emerald-600 mb-3" />
          <p className="text-sm">Synthesizing fraud intelligence metrics from database...</p>
        </div>
      ) : (
        <>
          {/* ══════════════════════════════════════════════════════════════
              TAB 1: INTELLIGENCE OVERVIEW & TRENDS
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'overview' && overview && (
            <div className="space-y-6">
              {/* Primary KPIs */}
              <div className="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-7 gap-3">
                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-slate-500 dark:text-slate-400 uppercase tracking-wider">Evaluations</div>
                  <div className="text-2xl font-bold text-slate-900 dark:text-white mt-1">{overview.totalEvaluations}</div>
                  <div className="text-xs text-slate-400 mt-1">Avg Score: {overview.averageRiskScore}/100</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-rose-600 dark:text-rose-400 uppercase tracking-wider">Critical Risk</div>
                  <div className="text-2xl font-bold text-rose-600 dark:text-rose-400 mt-1">{overview.criticalRiskOrders}</div>
                  <div className="text-xs text-slate-400 mt-1">Score &ge; 75</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-amber-600 dark:text-amber-400 uppercase tracking-wider">Open Alerts</div>
                  <div className="text-2xl font-bold text-amber-600 dark:text-amber-400 mt-1">{overview.openAlerts}</div>
                  <div className="text-xs text-slate-400 mt-1">Awaiting review</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-rose-700 dark:text-rose-400 uppercase tracking-wider">Confirmed Fraud</div>
                  <div className="text-2xl font-bold text-rose-700 dark:text-rose-400 mt-1">{overview.confirmedFraudCases}</div>
                  <div className="text-xs text-slate-400 mt-1">{overview.confirmedFraudRate}% of adjudicated</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-purple-600 dark:text-purple-400 uppercase tracking-wider">False Positives</div>
                  <div className="text-2xl font-bold text-purple-600 dark:text-purple-400 mt-1">{overview.falsePositiveCases}</div>
                  <div className="text-xs text-slate-400 mt-1">FP Rate: {overview.falsePositiveRate}%</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-emerald-600 dark:text-emerald-400 uppercase tracking-wider">Legitimate</div>
                  <div className="text-2xl font-bold text-emerald-600 dark:text-emerald-400 mt-1">{overview.legitimateTransactions}</div>
                  <div className="text-xs text-slate-400 mt-1">Cleared transactions</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800/80 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs font-medium text-slate-500 dark:text-slate-400 uppercase tracking-wider">Unverified</div>
                  <div className="text-2xl font-bold text-slate-700 dark:text-slate-300 mt-1">{overview.unverifiedCases}</div>
                  <div className="text-xs text-slate-400 mt-1">{overview.adjudicationCoverage}% coverage</div>
                </div>
              </div>

              {/* Trends & Distribution Row */}
              <div className="grid grid-cols-1 lg:grid-cols-3 gap-6">
                {/* 14-Day Evaluation & Alert Trends */}
                <div className="lg:col-span-2 p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                  <div className="flex items-center justify-between">
                    <div>
                      <h2 className="text-base font-semibold text-slate-900 dark:text-white">Fraud Evaluation & Alert Trends</h2>
                      <p className="text-xs text-slate-500">Daily transaction evaluations vs alerts detected</p>
                    </div>
                    <select
                      value={trendDays}
                      onChange={(e) => setTrendDays(Number(e.target.value))}
                      className="text-xs border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 rounded-lg px-2.5 py-1.5 text-slate-700 dark:text-slate-200"
                    >
                      <option value={7}>Last 7 Days</option>
                      <option value={14}>Last 14 Days</option>
                      <option value={30}>Last 30 Days</option>
                    </select>
                  </div>

                  {trends.length === 0 ? (
                    <div className="h-44 flex items-center justify-center text-xs text-slate-400">No trend points available</div>
                  ) : (
                    <div className="space-y-2 pt-2">
                      <div className="grid grid-cols-7 sm:grid-cols-14 gap-1.5 items-end h-40 border-b border-slate-100 dark:border-slate-700 pb-2">
                        {trends.map((t, idx) => {
                          const maxEval = Math.max(...trends.map(x => x.evaluationsCount), 1)
                          const evalHeight = Math.min(100, Math.max(12, (t.evaluationsCount / maxEval) * 100))
                          return (
                            <div key={idx} className="flex flex-col items-center gap-1 h-full justify-end group relative">
                              {/* Tooltip */}
                              <div className="absolute bottom-full mb-1 hidden group-hover:block z-10 bg-slate-900 text-white text-[10px] rounded p-1.5 whitespace-nowrap shadow-lg">
                                <div>{t.date}</div>
                                <div>Evaluations: {t.evaluationsCount}</div>
                                <div>Alerts: {t.alertsCount}</div>
                                <div>Avg Score: {t.averageScore}</div>
                              </div>
                              <div
                                style={{ height: `${evalHeight}%` }}
                                className={`w-full rounded-t transition ${t.alertsCount > 0 ? 'bg-rose-500 dark:bg-rose-600' : 'bg-emerald-500/70 dark:bg-emerald-600/70'}`}
                              />
                              <span className="text-[9px] text-slate-400 truncate w-full text-center">
                                {t.date.slice(8)}
                              </span>
                            </div>
                          )
                        })}
                      </div>
                      <div className="flex items-center justify-between text-xs text-slate-500 pt-1">
                        <div className="flex items-center gap-4">
                          <span className="inline-flex items-center gap-1.5">
                            <span className="w-2.5 h-2.5 rounded bg-emerald-500" /> Normal Evaluations
                          </span>
                          <span className="inline-flex items-center gap-1.5">
                            <span className="w-2.5 h-2.5 rounded bg-rose-500" /> Evaluations with Alerts
                          </span>
                        </div>
                        <span>Date Range: {trends[0]?.date} &rarr; {trends[trends.length - 1]?.date}</span>
                      </div>
                    </div>
                  )}
                </div>

                {/* Risk & Outcome Distributions */}
                <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                  <h2 className="text-base font-semibold text-slate-900 dark:text-white">Risk Level Distribution</h2>
                  <div className="space-y-3">
                    {Object.entries(overview.riskLevelDistribution || {}).map(([level, count]) => {
                      const total = overview.totalEvaluations || 1
                      const pct = Math.round((count / total) * 100)
                      return (
                        <div key={level} className="space-y-1">
                          <div className="flex justify-between text-xs font-medium">
                            <span className={level === 'CRITICAL' ? 'text-rose-600' : level === 'HIGH' ? 'text-orange-500' : level === 'MEDIUM' ? 'text-amber-500' : 'text-sky-500'}>{level}</span>
                            <span className="text-slate-500">{count} ({pct}%)</span>
                          </div>
                          <div className="h-2 w-full bg-slate-100 dark:bg-slate-700 rounded-full overflow-hidden">
                            <div
                              style={{ width: `${pct}%` }}
                              className={`h-full rounded-full ${level === 'CRITICAL' ? 'bg-rose-600' : level === 'HIGH' ? 'bg-orange-500' : level === 'MEDIUM' ? 'bg-amber-500' : 'bg-sky-500'}`}
                            />
                          </div>
                        </div>
                      )
                    })}
                  </div>

                  <div className="pt-4 border-t border-slate-100 dark:border-slate-700">
                    <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500 mb-2">Ground-Truth Outcomes</h3>
                    <div className="grid grid-cols-2 gap-2 text-xs">
                      <div className="p-2 rounded bg-slate-50 dark:bg-slate-900/50">
                        <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                        <span className="font-bold text-rose-600">{overview.confirmedFraudCases}</span>
                      </div>
                      <div className="p-2 rounded bg-slate-50 dark:bg-slate-900/50">
                        <span className="text-slate-400 block text-[10px]">False Positives</span>
                        <span className="font-bold text-purple-600">{overview.falsePositiveCases}</span>
                      </div>
                      <div className="p-2 rounded bg-slate-50 dark:bg-slate-900/50">
                        <span className="text-slate-400 block text-[10px]">Legitimate</span>
                        <span className="font-bold text-emerald-600">{overview.legitimateTransactions}</span>
                      </div>
                      <div className="p-2 rounded bg-slate-50 dark:bg-slate-900/50">
                        <span className="text-slate-400 block text-[10px]">Unverified Alerts</span>
                        <span className="font-bold text-slate-600 dark:text-slate-300">{overview.unverifiedCases}</span>
                      </div>
                    </div>
                  </div>
                </div>
              </div>

              {/* Tables: Highest Risk Orders & Recent Adjudications */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                {/* Highest Risk Orders */}
                <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-3">
                  <div className="flex items-center justify-between">
                    <h2 className="text-base font-semibold text-slate-900 dark:text-white">Highest-Risk Orders</h2>
                    <span className="text-xs text-slate-400">Top 10 highest risk scores</span>
                  </div>

                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                      <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                        <tr>
                          <th className="py-2.5 px-3">Order</th>
                          <th className="py-2.5 px-3">Customer</th>
                          <th className="py-2.5 px-3">Score</th>
                          <th className="py-2.5 px-3">Level</th>
                          <th className="py-2.5 px-3 text-right">Explain</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                        {(overview.highestRiskOrders || []).map((row) => (
                          <tr key={row.orderId} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                            <td className="py-2.5 px-3 font-medium text-slate-900 dark:text-white">
                              {row.orderReference || `#${row.orderId}`}
                            </td>
                            <td className="py-2.5 px-3 truncate max-w-[120px]">{row.customerEmail}</td>
                            <td className="py-2.5 px-3 font-bold text-rose-600">{row.riskScore}/100</td>
                            <td className="py-2.5 px-3">
                              <span className={`px-2 py-0.5 rounded text-[10px] font-semibold border ${SEVERITY_COLORS[row.riskLevel] || ''}`}>
                                {row.riskLevel}
                              </span>
                            </td>
                            <td className="py-2.5 px-3 text-right">
                              <button
                                onClick={() => handleLookupExplanation(row.orderId)}
                                className="inline-flex items-center gap-1 text-emerald-600 hover:text-emerald-700 font-medium text-[11px]"
                              >
                                View <ArrowUpRight className="w-3 h-3" />
                              </button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>

                {/* Recently Adjudicated Alerts */}
                <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-3">
                  <div className="flex items-center justify-between">
                    <h2 className="text-base font-semibold text-slate-900 dark:text-white">Recently Adjudicated Alerts</h2>
                    <span className="text-xs text-slate-400">Ground-truth label decisions</span>
                  </div>

                  <div className="overflow-x-auto">
                    <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                      <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                        <tr>
                          <th className="py-2.5 px-3">Alert</th>
                          <th className="py-2.5 px-3">Order</th>
                          <th className="py-2.5 px-3">Outcome</th>
                          <th className="py-2.5 px-3">Adjudicator</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                        {(overview.recentlyAdjudicatedAlerts || []).map((alert) => (
                          <tr key={alert.id} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                            <td className="py-2.5 px-3 font-medium text-slate-900 dark:text-white">#{alert.id}</td>
                            <td className="py-2.5 px-3">{alert.orderReference || `#${alert.orderId}`}</td>
                            <td className="py-2.5 px-3">
                              <span className={`px-2 py-0.5 rounded text-[10px] font-semibold border ${OUTCOME_BADGES[alert.adjudicationOutcome] || ''}`}>
                                {alert.adjudicationOutcome}
                              </span>
                            </td>
                            <td className="py-2.5 px-3 text-slate-400 truncate max-w-[120px]">
                              {alert.adjudicatedByName || 'Admin'}
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>
              </div>
            </div>
          )}



          {/* ══════════════════════════════════════════════════════════════
              TAB 6: ML EVALUATION & CALIBRATION (SPRINT 3D)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-evaluation' && (
            <div className="space-y-6">
              {evalLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading evaluation reports...
                </div>
              )}

              {evalError && (
                <div className="p-4 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                  {evalError}
                </div>
              )}

              {!evalLoading && !evalError && (!evalSummary || evalSummary.available === false) && (
                <div className="p-10 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2">
                  <Sliders className="w-8 h-8 text-slate-400 mx-auto" />
                  <h3 className="text-base font-bold text-slate-900 dark:text-white">NO EVALUATION DATA AVAILABLE</h3>
                  <p className="text-xs text-slate-500 max-w-md mx-auto">
                    No genuine shadow evaluation &amp; calibration reports have been recorded yet. Run the offline Python evaluation pipeline (`ml/evaluate_shadow.py`) on adjudicated shadow data to publish a versioned report.
                  </p>
                </div>
              )}

              {!evalLoading && evalSummary?.available && (() => {
                const comp = evalSummary.comparison || {}
                const mlM = comp.ml_metrics || {}
                const ruleM = comp.rule_metrics || {}
                const deltas = comp.metric_deltas || {}
                const agree = comp.agreement || {}
                const dq = evalSummary.dataset_quality || {}
                const thr = evalSummary.thresholds || {}
                const cal = evalSummary.calibration || {}
                const limitations = Array.isArray(evalSummary.limitations) ? evalSummary.limitations : []

                return (
                  <div className="space-y-6">
                    {/* History selector & Overview */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div>
                          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                            Shadow Evaluation Report: {evalSummary.model_name} (v{evalSummary.model_version})
                          </h2>
                          <p className="text-xs text-slate-500 font-mono">
                            ID: {evalSummary.evaluation_id} &bull; Dataset: {evalSummary.dataset_version} &bull; Evaluated: {new Date(evalSummary.evaluated_at).toLocaleString()}
                          </p>
                        </div>
                        {evalHistory.length > 1 && (
                          <select
                            value={evalSummary.evaluation_id}
                            onChange={(e) => loadModelEvaluationData(e.target.value)}
                            className="px-3 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                          >
                            {evalHistory.map((h) => (
                              <option key={h.evaluation_id} value={h.evaluation_id}>
                                {h.evaluation_id} (v{h.model_version}, n={h.sample_size})
                              </option>
                            ))}
                          </select>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Eligible Sample Size</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{evalSummary.sample_size}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                          <span className="text-lg font-bold text-rose-600">{evalSummary.fraud_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Legitimate</span>
                          <span className="text-lg font-bold text-emerald-600">{evalSummary.legitimate_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Label Coverage</span>
                          <span className="text-lg font-bold text-sky-600">{evalSummary.label_coverage_pct}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                          <span className="text-lg font-bold text-purple-600">{agree.agreement_rate ?? 0}%</span>
                        </div>
                      </div>
                    </div>

                    {/* Rule vs ML Comparative Table */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Rule-vs-ML Comparative Metrics</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Metric</th>
                              <th className="py-2 px-3">Rule Engine (Authoritative)</th>
                              <th className="py-2 px-3">ML Model (Shadow)</th>
                              <th className="py-2 px-3">Delta (ML - Rule)</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono">
                            {[
                              ['Precision', ruleM.precision, mlM.precision, deltas.precision_delta],
                              ['Recall', ruleM.recall, mlM.recall, deltas.recall_delta],
                              ['F1 Score', ruleM.f1, mlM.f1, deltas.f1_delta],
                              ['False Positive Rate', ruleM.false_positive_rate, mlM.false_positive_rate, null],
                              ['False Negative Rate', ruleM.false_negative_rate, mlM.false_negative_rate, null],
                              ['ROC-AUC', null, mlM.roc_auc, null],
                              ['PR-AUC', null, mlM.pr_auc, null],
                              ['Brier Score', null, mlM.brier_score, null],
                            ].map(([label, rVal, mVal, dVal]) => (
                              <tr key={label}>
                                <td className="py-2 px-3 font-sans font-medium text-slate-900 dark:text-white">{label}</td>
                                <td className="py-2 px-3">{rVal !== null && rVal !== undefined ? Number(rVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{mVal !== null && mVal !== undefined ? Number(mVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3">{dVal !== null && dVal !== undefined ? `${dVal > 0 ? '+' : ''}${Number(dVal).toFixed(4)}` : '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>

                    {/* Threshold Sensitivity & Calibration */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Threshold Sensitivity (Advisory Only)</h3>
                          <span className="text-[10px] font-mono text-slate-400">Registered: {thr.registered_threshold ?? 0.5}</span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Thr</th>
                                <th className="py-1.5 px-2">Prec</th>
                                <th className="py-1.5 px-2">Rec</th>
                                <th className="py-1.5 px-2">F1</th>
                                <th className="py-1.5 px-2">FPR</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(thr.sweep || []).map((row) => (
                                <tr key={row.threshold}>
                                  <td className="py-1.5 px-2 font-bold">{row.threshold}</td>
                                  <td className="py-1.5 px-2">{Number(row.precision).toFixed(3)}</td>
                                  <td className="py-1.5 px-2">{Number(row.recall).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-emerald-600">{Number(row.f1).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-rose-600">{Number(row.false_positive_rate).toFixed(3)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Probability Calibration</h3>
                          <span className="text-[10px] font-mono text-slate-400">
                            ECE: {cal.expected_calibration_error ?? '—'} &bull; Brier: {cal.brier_score ?? '—'}
                          </span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Bin</th>
                                <th className="py-1.5 px-2">Count</th>
                                <th className="py-1.5 px-2">Pred</th>
                                <th className="py-1.5 px-2">Obs</th>
                                <th className="py-1.5 px-2">Gap</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(cal.bins || []).map((b) => (
                                <tr key={b.bin_range}>
                                  <td className="py-1.5 px-2">{b.bin_range}</td>
                                  <td className="py-1.5 px-2">{b.count}{b.is_small_bin && !b.is_empty ? ' *' : ''}</td>
                                  <td className="py-1.5 px-2">{b.mean_predicted_prob !== null ? Number(b.mean_predicted_prob).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.observed_fraud_rate !== null ? Number(b.observed_fraud_rate).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.calibration_gap !== null ? Number(b.calibration_gap).toFixed(3) : '—'}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>
                    </div>

                    {/* Dataset Quality & Limitations */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility</h3>
                        <div className="grid grid-cols-2 gap-2">
                          <div>Total Shadow Records: <strong>{dq.total_shadow_evaluations ?? 0}</strong></div>
                          <div>Eligible Records: <strong>{dq.eligible_records ?? 0}</strong></div>
                          <div>Excluded Records: <strong>{dq.excluded_records ?? 0}</strong></div>
                          <div>Missing Predictions: <strong>{dq.missing_ml_prediction_count ?? 0}</strong></div>
                          <div>Duplicates Detected: <strong>{dq.duplicate_records_count ?? 0}</strong></div>
                          <div>Label Coverage: <strong>{dq.label_coverage_percentage ?? 0}%</strong></div>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-amber-50/70 dark:bg-amber-950/20 border border-amber-200 dark:border-amber-800 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-amber-900 dark:text-amber-200 flex items-center gap-1.5">
                          <AlertTriangle className="w-4 h-4" /> Statistical Limitations &amp; Governance
                        </h3>
                        <ul className="list-disc pl-4 space-y-1 text-amber-800 dark:text-amber-300">
                          {limitations.map((item, idx) => (
                            <li key={idx}>{item}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                )
              })()}
            </div>
          )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 2: FRAUD RISK EXPLAINABILITY
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'explainability' && (
            <div className="space-y-6">
              {/* Order Search Bar */}
              <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 flex flex-col sm:flex-row gap-3">
                <div className="relative flex-1">
                  <Search className="w-4 h-4 text-slate-400 absolute left-3 top-3" />
                  <input
                    type="text"
                    value={explainOrderId}
                    onChange={(e) => setExplainOrderId(e.target.value)}
                    placeholder="Enter Order ID to inspect explainable risk decision (e.g. 1024 or 55)..."
                    className="w-full pl-9 pr-4 py-2 text-sm rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white placeholder-slate-400 focus:outline-none focus:ring-2 focus:ring-emerald-500"
                  />
                </div>
                <button
                  onClick={() => handleLookupExplanation(explainOrderId)}
                  disabled={explainLoading || !explainOrderId}
                  className="inline-flex items-center justify-center gap-2 px-5 py-2 text-sm font-medium text-white bg-emerald-600 hover:bg-emerald-700 rounded-lg transition disabled:opacity-50"
                >
                  {explainLoading ? <Loader2 className="w-4 h-4 animate-spin" /> : <Eye className="w-4 h-4" />}
                  Inspect Explanation
                </button>
              </div>

              {selectedExplanation ? (
                <div className="space-y-6">
                  {/* Summary Card */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4 border-b border-slate-100 dark:border-slate-700 pb-4">
                      <div>
                        <div className="flex items-center gap-3">
                          <h2 className="text-xl font-bold text-slate-900 dark:text-white">
                            Order {selectedExplanation.orderReference || `#${selectedExplanation.orderId}`}
                          </h2>
                          <span className={`px-2.5 py-0.5 rounded-full text-xs font-bold border ${SEVERITY_COLORS[selectedExplanation.riskLevel] || ''}`}>
                            {selectedExplanation.riskLevel} RISK
                          </span>
                        </div>
                        <p className="text-xs text-slate-500 mt-1">
                          Evaluated by Fraud Engine v{selectedExplanation.engineVersion} &bull; {new Date(selectedExplanation.evaluatedAt).toLocaleString()}
                        </p>
                      </div>

                      <div className="flex items-center gap-2">
                        <div className="text-right">
                          <span className="text-xs text-slate-400 block">Total Risk Score</span>
                          <span className="text-3xl font-black text-rose-600 dark:text-rose-400">{selectedExplanation.riskScore}</span>
                          <span className="text-xs text-slate-400">/100</span>
                        </div>
                      </div>
                    </div>

                    <div className="p-3.5 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800 text-sm text-slate-700 dark:text-slate-300">
                      <span className="font-semibold text-slate-900 dark:text-white block mb-1">Administrator Summary:</span>
                      {selectedExplanation.explanationSummary}
                    </div>
                  </div>

                  {/* Triggered Factors Breakdown */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                      Triggered Rules &amp; Contributing Factors ({selectedExplanation.ruleContributions?.length || 0})
                    </h3>

                    {(!selectedExplanation.ruleContributions || selectedExplanation.ruleContributions.length === 0) ? (
                      <p className="text-sm text-slate-500 italic">No suspicious rules or behavioral anomalies triggered for this order.</p>
                    ) : (
                      <div className="space-y-3">
                        {selectedExplanation.ruleContributions.map((factor, idx) => (
                          <div key={idx} className="p-4 rounded-lg bg-slate-50 dark:bg-slate-900/40 border border-slate-200 dark:border-slate-700/80 flex flex-col sm:flex-row justify-between sm:items-center gap-3">
                            <div className="space-y-1">
                              <div className="flex items-center gap-2">
                                <span className="font-semibold text-slate-900 dark:text-white text-sm">{factor.title}</span>
                                <span className="px-1.5 py-0.5 rounded text-[10px] font-mono bg-slate-200 dark:bg-slate-800 text-slate-600 dark:text-slate-300">
                                  {factor.code}
                                </span>
                              </div>
                              <p className="text-xs text-slate-600 dark:text-slate-400">{factor.evidence}</p>
                            </div>

                            <div className="flex items-center gap-3 self-end sm:self-center text-xs">
                              <div className="text-right">
                                <span className="text-[10px] text-slate-400 block">Calculation</span>
                                <span className="text-slate-600 dark:text-slate-300 font-mono">
                                  {factor.points} pts &times; {factor.weight}w
                                </span>
                              </div>
                              <div className="px-2.5 py-1.5 rounded-lg bg-rose-50 dark:bg-rose-950/60 text-rose-600 dark:text-rose-400 font-bold border border-rose-200 dark:border-rose-800 text-sm">
                                +{factor.weightedPoints}
                              </div>
                            </div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Feature Snapshot Used at Evaluation Time */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                      Evaluation Feature Snapshot (Point-in-Time Evidence)
                    </h3>
                    <p className="text-xs text-slate-500">
                      Exact feature values recorded at transaction evaluation. Free of sensitive credentials or raw PII.
                    </p>

                    <div className="grid grid-cols-2 sm:grid-cols-3 md:grid-cols-4 gap-3 text-xs">
                      {Object.entries(selectedExplanation.featureSnapshot || {}).map(([key, val]) => (
                        <div key={key} className="p-2.5 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200/80 dark:border-slate-700/50">
                          <span className="text-slate-400 text-[10px] font-mono block truncate" title={key}>{key}</span>
                          <span className="font-semibold text-slate-800 dark:text-slate-200 font-mono">
                            {val === null || val === undefined ? 'null' : String(val)}
                          </span>
                        </div>
                      ))}
                    </div>
                  </div>
                </div>
              ) : (
                <div className="p-12 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 text-slate-400 space-y-2">
                  <HelpCircle className="w-10 h-10 mx-auto text-slate-300 dark:text-slate-600" />
                  <p className="text-sm">Search for an Order ID above or select an order from the Overview table to view its explainable risk factors.</p>
                </div>
              )}
            </div>
          )}



          {/* ══════════════════════════════════════════════════════════════
              TAB 6: ML EVALUATION & CALIBRATION (SPRINT 3D)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-evaluation' && (
            <div className="space-y-6">
              {evalLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading evaluation reports...
                </div>
              )}

              {evalError && (
                <div className="p-4 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                  {evalError}
                </div>
              )}

              {!evalLoading && !evalError && (!evalSummary || evalSummary.available === false) && (
                <div className="p-10 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2">
                  <Sliders className="w-8 h-8 text-slate-400 mx-auto" />
                  <h3 className="text-base font-bold text-slate-900 dark:text-white">NO EVALUATION DATA AVAILABLE</h3>
                  <p className="text-xs text-slate-500 max-w-md mx-auto">
                    No genuine shadow evaluation &amp; calibration reports have been recorded yet. Run the offline Python evaluation pipeline (`ml/evaluate_shadow.py`) on adjudicated shadow data to publish a versioned report.
                  </p>
                </div>
              )}

              {!evalLoading && evalSummary?.available && (() => {
                const comp = evalSummary.comparison || {}
                const mlM = comp.ml_metrics || {}
                const ruleM = comp.rule_metrics || {}
                const deltas = comp.metric_deltas || {}
                const agree = comp.agreement || {}
                const dq = evalSummary.dataset_quality || {}
                const thr = evalSummary.thresholds || {}
                const cal = evalSummary.calibration || {}
                const limitations = Array.isArray(evalSummary.limitations) ? evalSummary.limitations : []

                return (
                  <div className="space-y-6">
                    {/* History selector & Overview */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div>
                          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                            Shadow Evaluation Report: {evalSummary.model_name} (v{evalSummary.model_version})
                          </h2>
                          <p className="text-xs text-slate-500 font-mono">
                            ID: {evalSummary.evaluation_id} &bull; Dataset: {evalSummary.dataset_version} &bull; Evaluated: {new Date(evalSummary.evaluated_at).toLocaleString()}
                          </p>
                        </div>
                        {evalHistory.length > 1 && (
                          <select
                            value={evalSummary.evaluation_id}
                            onChange={(e) => loadModelEvaluationData(e.target.value)}
                            className="px-3 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                          >
                            {evalHistory.map((h) => (
                              <option key={h.evaluation_id} value={h.evaluation_id}>
                                {h.evaluation_id} (v{h.model_version}, n={h.sample_size})
                              </option>
                            ))}
                          </select>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Eligible Sample Size</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{evalSummary.sample_size}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                          <span className="text-lg font-bold text-rose-600">{evalSummary.fraud_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Legitimate</span>
                          <span className="text-lg font-bold text-emerald-600">{evalSummary.legitimate_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Label Coverage</span>
                          <span className="text-lg font-bold text-sky-600">{evalSummary.label_coverage_pct}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                          <span className="text-lg font-bold text-purple-600">{agree.agreement_rate ?? 0}%</span>
                        </div>
                      </div>
                    </div>

                    {/* Rule vs ML Comparative Table */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Rule-vs-ML Comparative Metrics</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Metric</th>
                              <th className="py-2 px-3">Rule Engine (Authoritative)</th>
                              <th className="py-2 px-3">ML Model (Shadow)</th>
                              <th className="py-2 px-3">Delta (ML - Rule)</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono">
                            {[
                              ['Precision', ruleM.precision, mlM.precision, deltas.precision_delta],
                              ['Recall', ruleM.recall, mlM.recall, deltas.recall_delta],
                              ['F1 Score', ruleM.f1, mlM.f1, deltas.f1_delta],
                              ['False Positive Rate', ruleM.false_positive_rate, mlM.false_positive_rate, null],
                              ['False Negative Rate', ruleM.false_negative_rate, mlM.false_negative_rate, null],
                              ['ROC-AUC', null, mlM.roc_auc, null],
                              ['PR-AUC', null, mlM.pr_auc, null],
                              ['Brier Score', null, mlM.brier_score, null],
                            ].map(([label, rVal, mVal, dVal]) => (
                              <tr key={label}>
                                <td className="py-2 px-3 font-sans font-medium text-slate-900 dark:text-white">{label}</td>
                                <td className="py-2 px-3">{rVal !== null && rVal !== undefined ? Number(rVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{mVal !== null && mVal !== undefined ? Number(mVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3">{dVal !== null && dVal !== undefined ? `${dVal > 0 ? '+' : ''}${Number(dVal).toFixed(4)}` : '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>

                    {/* Threshold Sensitivity & Calibration */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Threshold Sensitivity (Advisory Only)</h3>
                          <span className="text-[10px] font-mono text-slate-400">Registered: {thr.registered_threshold ?? 0.5}</span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Thr</th>
                                <th className="py-1.5 px-2">Prec</th>
                                <th className="py-1.5 px-2">Rec</th>
                                <th className="py-1.5 px-2">F1</th>
                                <th className="py-1.5 px-2">FPR</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(thr.sweep || []).map((row) => (
                                <tr key={row.threshold}>
                                  <td className="py-1.5 px-2 font-bold">{row.threshold}</td>
                                  <td className="py-1.5 px-2">{Number(row.precision).toFixed(3)}</td>
                                  <td className="py-1.5 px-2">{Number(row.recall).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-emerald-600">{Number(row.f1).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-rose-600">{Number(row.false_positive_rate).toFixed(3)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Probability Calibration</h3>
                          <span className="text-[10px] font-mono text-slate-400">
                            ECE: {cal.expected_calibration_error ?? '—'} &bull; Brier: {cal.brier_score ?? '—'}
                          </span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Bin</th>
                                <th className="py-1.5 px-2">Count</th>
                                <th className="py-1.5 px-2">Pred</th>
                                <th className="py-1.5 px-2">Obs</th>
                                <th className="py-1.5 px-2">Gap</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(cal.bins || []).map((b) => (
                                <tr key={b.bin_range}>
                                  <td className="py-1.5 px-2">{b.bin_range}</td>
                                  <td className="py-1.5 px-2">{b.count}{b.is_small_bin && !b.is_empty ? ' *' : ''}</td>
                                  <td className="py-1.5 px-2">{b.mean_predicted_prob !== null ? Number(b.mean_predicted_prob).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.observed_fraud_rate !== null ? Number(b.observed_fraud_rate).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.calibration_gap !== null ? Number(b.calibration_gap).toFixed(3) : '—'}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>
                    </div>

                    {/* Dataset Quality & Limitations */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility</h3>
                        <div className="grid grid-cols-2 gap-2">
                          <div>Total Shadow Records: <strong>{dq.total_shadow_evaluations ?? 0}</strong></div>
                          <div>Eligible Records: <strong>{dq.eligible_records ?? 0}</strong></div>
                          <div>Excluded Records: <strong>{dq.excluded_records ?? 0}</strong></div>
                          <div>Missing Predictions: <strong>{dq.missing_ml_prediction_count ?? 0}</strong></div>
                          <div>Duplicates Detected: <strong>{dq.duplicate_records_count ?? 0}</strong></div>
                          <div>Label Coverage: <strong>{dq.label_coverage_percentage ?? 0}%</strong></div>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-amber-50/70 dark:bg-amber-950/20 border border-amber-200 dark:border-amber-800 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-amber-900 dark:text-amber-200 flex items-center gap-1.5">
                          <AlertTriangle className="w-4 h-4" /> Statistical Limitations &amp; Governance
                        </h3>
                        <ul className="list-disc pl-4 space-y-1 text-amber-800 dark:text-amber-300">
                          {limitations.map((item, idx) => (
                            <li key={idx}>{item}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                )
              })()}
            </div>
          )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 3: FALSE POSITIVE ANALYSIS
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'false-positives' && fpAnalysis && (
            <div className="space-y-6">
              {/* Formula & Key Metrics */}
              <div className="p-5 rounded-xl bg-purple-50 dark:bg-purple-950/30 border border-purple-200 dark:border-purple-800/60 space-y-2">
                <div className="flex items-center gap-2 text-purple-900 dark:text-purple-300 font-bold text-sm">
                  <Info className="w-4 h-4" />
                  <span>Authoritative False Positive Rate Formula</span>
                </div>
                <p className="text-xs text-purple-800 dark:text-purple-300">
                  {fpAnalysis.formulaDocumentation}
                </p>
                <div className="text-[11px] text-purple-700 dark:text-purple-400 font-mono pt-1">
                  Formula: FP Rate = FALSE_POSITIVE_ALERT / (CONFIRMED_FRAUD + LEGITIMATE_TRANSACTION + FALSE_POSITIVE_ALERT) &times; 100
                </div>
              </div>

              {/* Rate Metrics Cards */}
              <div className="grid grid-cols-2 md:grid-cols-4 gap-4">
                <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs text-slate-500 uppercase font-medium">False Positive Rate</div>
                  <div className="text-3xl font-bold text-purple-600 mt-1">{fpAnalysis.falsePositiveRate}%</div>
                  <div className="text-xs text-slate-400 mt-1">{fpAnalysis.falsePositiveAlerts} of {fpAnalysis.adjudicatedAlerts} adjudicated</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs text-slate-500 uppercase font-medium">Confirmed Fraud Rate</div>
                  <div className="text-3xl font-bold text-rose-600 mt-1">{fpAnalysis.confirmedFraudRate}%</div>
                  <div className="text-xs text-slate-400 mt-1">{fpAnalysis.confirmedFraud} of {fpAnalysis.adjudicatedAlerts} adjudicated</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs text-slate-500 uppercase font-medium">Adjudication Coverage</div>
                  <div className="text-3xl font-bold text-emerald-600 mt-1">{fpAnalysis.adjudicationCoverage}%</div>
                  <div className="text-xs text-slate-400 mt-1">{fpAnalysis.adjudicatedAlerts} of {fpAnalysis.totalAlerts} total alerts</div>
                </div>

                <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm">
                  <div className="text-xs text-slate-500 uppercase font-medium">Unverified Alerts</div>
                  <div className="text-3xl font-bold text-slate-700 dark:text-slate-300 mt-1">{fpAnalysis.unverifiedAlerts}</div>
                  <div className="text-xs text-slate-400 mt-1">{fpAnalysis.unverifiedPercentage}% of all alerts</div>
                </div>
              </div>

              {/* Risk Level vs Adjudication Outcome Breakdown */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <h3 className="text-base font-semibold text-slate-900 dark:text-white">Outcome Distribution by Alert Severity</h3>
                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                    <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                      <tr>
                        <th className="py-2.5 px-3">Severity Level</th>
                        <th className="py-2.5 px-3">Total Alerts</th>
                        <th className="py-2.5 px-3 text-rose-600">Confirmed Fraud</th>
                        <th className="py-2.5 px-3 text-emerald-600">Legitimate</th>
                        <th className="py-2.5 px-3 text-purple-600">False Positives</th>
                        <th className="py-2.5 px-3">Unverified</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                      {(fpAnalysis.riskLevelOutcomes || []).map((row) => (
                        <tr key={row.riskLevel} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                          <td className="py-2.5 px-3 font-semibold text-slate-900 dark:text-white">{row.riskLevel}</td>
                          <td className="py-2.5 px-3 font-bold">{row.totalAlerts}</td>
                          <td className="py-2.5 px-3 text-rose-600 font-medium">{row.confirmedFraud}</td>
                          <td className="py-2.5 px-3 text-emerald-600 font-medium">{row.legitimateTransactions}</td>
                          <td className="py-2.5 px-3 text-purple-600 font-medium">{row.falsePositiveAlerts}</td>
                          <td className="py-2.5 px-3 text-slate-400">{row.unverifiedAlerts}</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>

              {/* Rule-Wise False Positive Rates */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <div className="flex items-center justify-between">
                  <div>
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Rule Performance &amp; False Positive Drivers</h3>
                    <p className="text-xs text-slate-500">Identifies rules frequently triggering on legitimate transactions</p>
                  </div>
                </div>

                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                    <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                      <tr>
                        <th className="py-2.5 px-3">Rule Code &amp; Title</th>
                        <th className="py-2.5 px-3">Triggered</th>
                        <th className="py-2.5 px-3">Confirmed Fraud</th>
                        <th className="py-2.5 px-3">False Positives</th>
                        <th className="py-2.5 px-3">Rule FP Rate</th>
                        <th className="py-2.5 px-3 text-right">Avg Weight</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                      {(rulePerformance || []).map((rule) => (
                        <tr key={rule.ruleCode} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                          <td className="py-2.5 px-3">
                            <span className="font-semibold text-slate-900 dark:text-white block">{rule.ruleTitle}</span>
                            <span className="text-[10px] text-slate-400 font-mono">{rule.ruleCode}</span>
                          </td>
                          <td className="py-2.5 px-3 font-medium">{rule.timesTriggered}</td>
                          <td className="py-2.5 px-3 text-rose-600 font-medium">{rule.confirmedFraudCount}</td>
                          <td className="py-2.5 px-3 text-purple-600 font-medium">{rule.falsePositiveCount}</td>
                          <td className="py-2.5 px-3">
                            <span className={`px-2 py-0.5 rounded text-[10px] font-bold ${rule.falsePositiveRate > 30 ? 'bg-rose-50 text-rose-700 dark:bg-rose-950/60' : 'bg-slate-100 text-slate-700 dark:bg-slate-800'}`}>
                              {rule.falsePositiveRate}%
                            </span>
                          </td>
                          <td className="py-2.5 px-3 text-right font-mono">{rule.averageWeight}x</td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>
          )}



          {/* ══════════════════════════════════════════════════════════════
              TAB 6: ML EVALUATION & CALIBRATION (SPRINT 3D)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-evaluation' && (
            <div className="space-y-6">
              {evalLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading evaluation reports...
                </div>
              )}

              {evalError && (
                <div className="p-4 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                  {evalError}
                </div>
              )}

              {!evalLoading && !evalError && (!evalSummary || evalSummary.available === false) && (
                <div className="p-10 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2">
                  <Sliders className="w-8 h-8 text-slate-400 mx-auto" />
                  <h3 className="text-base font-bold text-slate-900 dark:text-white">NO EVALUATION DATA AVAILABLE</h3>
                  <p className="text-xs text-slate-500 max-w-md mx-auto">
                    No genuine shadow evaluation &amp; calibration reports have been recorded yet. Run the offline Python evaluation pipeline (`ml/evaluate_shadow.py`) on adjudicated shadow data to publish a versioned report.
                  </p>
                </div>
              )}

              {!evalLoading && evalSummary?.available && (() => {
                const comp = evalSummary.comparison || {}
                const mlM = comp.ml_metrics || {}
                const ruleM = comp.rule_metrics || {}
                const deltas = comp.metric_deltas || {}
                const agree = comp.agreement || {}
                const dq = evalSummary.dataset_quality || {}
                const thr = evalSummary.thresholds || {}
                const cal = evalSummary.calibration || {}
                const limitations = Array.isArray(evalSummary.limitations) ? evalSummary.limitations : []

                return (
                  <div className="space-y-6">
                    {/* History selector & Overview */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div>
                          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                            Shadow Evaluation Report: {evalSummary.model_name} (v{evalSummary.model_version})
                          </h2>
                          <p className="text-xs text-slate-500 font-mono">
                            ID: {evalSummary.evaluation_id} &bull; Dataset: {evalSummary.dataset_version} &bull; Evaluated: {new Date(evalSummary.evaluated_at).toLocaleString()}
                          </p>
                        </div>
                        {evalHistory.length > 1 && (
                          <select
                            value={evalSummary.evaluation_id}
                            onChange={(e) => loadModelEvaluationData(e.target.value)}
                            className="px-3 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                          >
                            {evalHistory.map((h) => (
                              <option key={h.evaluation_id} value={h.evaluation_id}>
                                {h.evaluation_id} (v{h.model_version}, n={h.sample_size})
                              </option>
                            ))}
                          </select>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Eligible Sample Size</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{evalSummary.sample_size}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                          <span className="text-lg font-bold text-rose-600">{evalSummary.fraud_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Legitimate</span>
                          <span className="text-lg font-bold text-emerald-600">{evalSummary.legitimate_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Label Coverage</span>
                          <span className="text-lg font-bold text-sky-600">{evalSummary.label_coverage_pct}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                          <span className="text-lg font-bold text-purple-600">{agree.agreement_rate ?? 0}%</span>
                        </div>
                      </div>
                    </div>

                    {/* Rule vs ML Comparative Table */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Rule-vs-ML Comparative Metrics</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Metric</th>
                              <th className="py-2 px-3">Rule Engine (Authoritative)</th>
                              <th className="py-2 px-3">ML Model (Shadow)</th>
                              <th className="py-2 px-3">Delta (ML - Rule)</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono">
                            {[
                              ['Precision', ruleM.precision, mlM.precision, deltas.precision_delta],
                              ['Recall', ruleM.recall, mlM.recall, deltas.recall_delta],
                              ['F1 Score', ruleM.f1, mlM.f1, deltas.f1_delta],
                              ['False Positive Rate', ruleM.false_positive_rate, mlM.false_positive_rate, null],
                              ['False Negative Rate', ruleM.false_negative_rate, mlM.false_negative_rate, null],
                              ['ROC-AUC', null, mlM.roc_auc, null],
                              ['PR-AUC', null, mlM.pr_auc, null],
                              ['Brier Score', null, mlM.brier_score, null],
                            ].map(([label, rVal, mVal, dVal]) => (
                              <tr key={label}>
                                <td className="py-2 px-3 font-sans font-medium text-slate-900 dark:text-white">{label}</td>
                                <td className="py-2 px-3">{rVal !== null && rVal !== undefined ? Number(rVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{mVal !== null && mVal !== undefined ? Number(mVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3">{dVal !== null && dVal !== undefined ? `${dVal > 0 ? '+' : ''}${Number(dVal).toFixed(4)}` : '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>

                    {/* Threshold Sensitivity & Calibration */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Threshold Sensitivity (Advisory Only)</h3>
                          <span className="text-[10px] font-mono text-slate-400">Registered: {thr.registered_threshold ?? 0.5}</span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Thr</th>
                                <th className="py-1.5 px-2">Prec</th>
                                <th className="py-1.5 px-2">Rec</th>
                                <th className="py-1.5 px-2">F1</th>
                                <th className="py-1.5 px-2">FPR</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(thr.sweep || []).map((row) => (
                                <tr key={row.threshold}>
                                  <td className="py-1.5 px-2 font-bold">{row.threshold}</td>
                                  <td className="py-1.5 px-2">{Number(row.precision).toFixed(3)}</td>
                                  <td className="py-1.5 px-2">{Number(row.recall).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-emerald-600">{Number(row.f1).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-rose-600">{Number(row.false_positive_rate).toFixed(3)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Probability Calibration</h3>
                          <span className="text-[10px] font-mono text-slate-400">
                            ECE: {cal.expected_calibration_error ?? '—'} &bull; Brier: {cal.brier_score ?? '—'}
                          </span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Bin</th>
                                <th className="py-1.5 px-2">Count</th>
                                <th className="py-1.5 px-2">Pred</th>
                                <th className="py-1.5 px-2">Obs</th>
                                <th className="py-1.5 px-2">Gap</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(cal.bins || []).map((b) => (
                                <tr key={b.bin_range}>
                                  <td className="py-1.5 px-2">{b.bin_range}</td>
                                  <td className="py-1.5 px-2">{b.count}{b.is_small_bin && !b.is_empty ? ' *' : ''}</td>
                                  <td className="py-1.5 px-2">{b.mean_predicted_prob !== null ? Number(b.mean_predicted_prob).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.observed_fraud_rate !== null ? Number(b.observed_fraud_rate).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.calibration_gap !== null ? Number(b.calibration_gap).toFixed(3) : '—'}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>
                    </div>

                    {/* Dataset Quality & Limitations */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility</h3>
                        <div className="grid grid-cols-2 gap-2">
                          <div>Total Shadow Records: <strong>{dq.total_shadow_evaluations ?? 0}</strong></div>
                          <div>Eligible Records: <strong>{dq.eligible_records ?? 0}</strong></div>
                          <div>Excluded Records: <strong>{dq.excluded_records ?? 0}</strong></div>
                          <div>Missing Predictions: <strong>{dq.missing_ml_prediction_count ?? 0}</strong></div>
                          <div>Duplicates Detected: <strong>{dq.duplicate_records_count ?? 0}</strong></div>
                          <div>Label Coverage: <strong>{dq.label_coverage_percentage ?? 0}%</strong></div>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-amber-50/70 dark:bg-amber-950/20 border border-amber-200 dark:border-amber-800 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-amber-900 dark:text-amber-200 flex items-center gap-1.5">
                          <AlertTriangle className="w-4 h-4" /> Statistical Limitations &amp; Governance
                        </h3>
                        <ul className="list-disc pl-4 space-y-1 text-amber-800 dark:text-amber-300">
                          {limitations.map((item, idx) => (
                            <li key={idx}>{item}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                )
              })()}
            </div>
          )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 4: HISTORICAL DATASET & FEATURE QUALITY
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'dataset-features' && (
            <div className="space-y-6">
              {/* Dataset Export Section */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                  <div>
                    <h2 className="text-base font-semibold text-slate-900 dark:text-white">Historical Fraud Training Dataset</h2>
                    <p className="text-xs text-slate-500">
                      Standardized feature dataset schema v{datasetMeta?.featureSchemaVersion || '1.0.0'} for supervised Machine Learning models.
                    </p>
                  </div>

                  <div className="flex items-center gap-3">
                    <label className="flex items-center gap-2 text-xs text-slate-600 dark:text-slate-300 cursor-pointer">
                      <input
                        type="checkbox"
                        checked={includeUnlabeled}
                        onChange={(e) => setIncludeUnlabeled(e.target.checked)}
                        className="rounded border-slate-300 text-emerald-600 focus:ring-emerald-500"
                      />
                      <span>Include Unlabeled Records (-1)</span>
                    </label>

                    <button
                      onClick={handleExportDataset}
                      disabled={exporting}
                      className="inline-flex items-center gap-2 px-4 py-2 text-sm font-medium text-white bg-emerald-600 hover:bg-emerald-700 rounded-lg transition disabled:opacity-50"
                    >
                      {exporting ? <Loader2 className="w-4 h-4 animate-spin" /> : <Download className="w-4 h-4" />}
                      Export Dataset CSV
                    </button>
                  </div>
                </div>

                <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs pt-2">
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Total Order Evaluations</span>
                    <span className="text-lg font-bold text-slate-900 dark:text-white">{datasetMeta?.totalRecords || 0}</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Verified Labeled Cases</span>
                    <span className="text-lg font-bold text-emerald-600">{datasetMeta?.labeledRecordsCount || 0}</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Confirmed Fraud Labels (1)</span>
                    <span className="text-lg font-bold text-rose-600">{datasetMeta?.fraudCasesCount || 0}</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Legitimate Labels (0)</span>
                    <span className="text-lg font-bold text-sky-600">{datasetMeta?.legitimateCasesCount || 0}</span>
                  </div>
                </div>
              </div>

              {/* Feature Registry & Quality Monitoring */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <div className="flex items-center justify-between">
                  <div>
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Feature Catalog &amp; Quality Telemetry</h3>
                    <p className="text-xs text-slate-500">
                      Standardized feature definitions with missing-value monitoring and telemetry distribution
                    </p>
                  </div>
                  <span className="px-2.5 py-1 rounded text-xs font-semibold bg-emerald-50 text-emerald-700 border border-emerald-200 dark:bg-emerald-950/60 dark:text-emerald-400 dark:border-emerald-800">
                    Status: {featureReport?.telemetryHealth || 'HEALTHY'}
                  </span>
                </div>

                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                    <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                      <tr>
                        <th className="py-2.5 px-3">Feature Name</th>
                        <th className="py-2.5 px-3">Type</th>
                        <th className="py-2.5 px-3">Source &amp; Description</th>
                        <th className="py-2.5 px-3">Missing %</th>
                        <th className="py-2.5 px-3">Min / Max / Avg</th>
                        <th className="py-2.5 px-3">Missing Handling</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                      {(featureReport?.features || []).map((feat) => {
                        const metric = (featureReport?.qualityMetrics || []).find(m => m.featureName === feat.name)
                        return (
                          <tr key={feat.name} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                            <td className="py-2.5 px-3 font-mono font-medium text-slate-900 dark:text-white">
                              {feat.name}
                            </td>
                            <td className="py-2.5 px-3 text-[11px] font-mono text-slate-400">{feat.dataType}</td>
                            <td className="py-2.5 px-3 max-w-[240px]">
                              <span className="block font-medium text-slate-800 dark:text-slate-200">{feat.description}</span>
                              <span className="text-[10px] text-slate-400">Source: {feat.source}</span>
                            </td>
                            <td className="py-2.5 px-3">
                              <span className={`px-2 py-0.5 rounded text-[10px] font-bold ${metric?.missingPercentage > 20 ? 'bg-amber-50 text-amber-700' : 'bg-emerald-50 text-emerald-700'}`}>
                                {metric?.missingPercentage || 0}%
                              </span>
                            </td>
                            <td className="py-2.5 px-3 font-mono text-[11px] text-slate-500">
                              {metric?.min !== null && metric?.min !== undefined ? `${metric.min} / ${metric.max} / ${metric.avg}` : 'N/A'}
                            </td>
                            <td className="py-2.5 px-3 text-[11px] text-slate-400 truncate max-w-[150px]">
                              {feat.missingValueHandling}
                            </td>
                          </tr>
                        )
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
            </div>
          )}



          {/* ══════════════════════════════════════════════════════════════
              TAB 6: ML EVALUATION & CALIBRATION (SPRINT 3D)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-evaluation' && (
            <div className="space-y-6">
              {evalLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading evaluation reports...
                </div>
              )}

              {evalError && (
                <div className="p-4 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                  {evalError}
                </div>
              )}

              {!evalLoading && !evalError && (!evalSummary || evalSummary.available === false) && (
                <div className="p-10 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2">
                  <Sliders className="w-8 h-8 text-slate-400 mx-auto" />
                  <h3 className="text-base font-bold text-slate-900 dark:text-white">NO EVALUATION DATA AVAILABLE</h3>
                  <p className="text-xs text-slate-500 max-w-md mx-auto">
                    No genuine shadow evaluation &amp; calibration reports have been recorded yet. Run the offline Python evaluation pipeline (`ml/evaluate_shadow.py`) on adjudicated shadow data to publish a versioned report.
                  </p>
                </div>
              )}

              {!evalLoading && evalSummary?.available && (() => {
                const comp = evalSummary.comparison || {}
                const mlM = comp.ml_metrics || {}
                const ruleM = comp.rule_metrics || {}
                const deltas = comp.metric_deltas || {}
                const agree = comp.agreement || {}
                const dq = evalSummary.dataset_quality || {}
                const thr = evalSummary.thresholds || {}
                const cal = evalSummary.calibration || {}
                const limitations = Array.isArray(evalSummary.limitations) ? evalSummary.limitations : []

                return (
                  <div className="space-y-6">
                    {/* History selector & Overview */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div>
                          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                            Shadow Evaluation Report: {evalSummary.model_name} (v{evalSummary.model_version})
                          </h2>
                          <p className="text-xs text-slate-500 font-mono">
                            ID: {evalSummary.evaluation_id} &bull; Dataset: {evalSummary.dataset_version} &bull; Evaluated: {new Date(evalSummary.evaluated_at).toLocaleString()}
                          </p>
                        </div>
                        {evalHistory.length > 1 && (
                          <select
                            value={evalSummary.evaluation_id}
                            onChange={(e) => loadModelEvaluationData(e.target.value)}
                            className="px-3 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                          >
                            {evalHistory.map((h) => (
                              <option key={h.evaluation_id} value={h.evaluation_id}>
                                {h.evaluation_id} (v{h.model_version}, n={h.sample_size})
                              </option>
                            ))}
                          </select>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Eligible Sample Size</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{evalSummary.sample_size}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                          <span className="text-lg font-bold text-rose-600">{evalSummary.fraud_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Legitimate</span>
                          <span className="text-lg font-bold text-emerald-600">{evalSummary.legitimate_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Label Coverage</span>
                          <span className="text-lg font-bold text-sky-600">{evalSummary.label_coverage_pct}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                          <span className="text-lg font-bold text-purple-600">{agree.agreement_rate ?? 0}%</span>
                        </div>
                      </div>
                    </div>

                    {/* Rule vs ML Comparative Table */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Rule-vs-ML Comparative Metrics</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Metric</th>
                              <th className="py-2 px-3">Rule Engine (Authoritative)</th>
                              <th className="py-2 px-3">ML Model (Shadow)</th>
                              <th className="py-2 px-3">Delta (ML - Rule)</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono">
                            {[
                              ['Precision', ruleM.precision, mlM.precision, deltas.precision_delta],
                              ['Recall', ruleM.recall, mlM.recall, deltas.recall_delta],
                              ['F1 Score', ruleM.f1, mlM.f1, deltas.f1_delta],
                              ['False Positive Rate', ruleM.false_positive_rate, mlM.false_positive_rate, null],
                              ['False Negative Rate', ruleM.false_negative_rate, mlM.false_negative_rate, null],
                              ['ROC-AUC', null, mlM.roc_auc, null],
                              ['PR-AUC', null, mlM.pr_auc, null],
                              ['Brier Score', null, mlM.brier_score, null],
                            ].map(([label, rVal, mVal, dVal]) => (
                              <tr key={label}>
                                <td className="py-2 px-3 font-sans font-medium text-slate-900 dark:text-white">{label}</td>
                                <td className="py-2 px-3">{rVal !== null && rVal !== undefined ? Number(rVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{mVal !== null && mVal !== undefined ? Number(mVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3">{dVal !== null && dVal !== undefined ? `${dVal > 0 ? '+' : ''}${Number(dVal).toFixed(4)}` : '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>

                    {/* Threshold Sensitivity & Calibration */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Threshold Sensitivity (Advisory Only)</h3>
                          <span className="text-[10px] font-mono text-slate-400">Registered: {thr.registered_threshold ?? 0.5}</span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Thr</th>
                                <th className="py-1.5 px-2">Prec</th>
                                <th className="py-1.5 px-2">Rec</th>
                                <th className="py-1.5 px-2">F1</th>
                                <th className="py-1.5 px-2">FPR</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(thr.sweep || []).map((row) => (
                                <tr key={row.threshold}>
                                  <td className="py-1.5 px-2 font-bold">{row.threshold}</td>
                                  <td className="py-1.5 px-2">{Number(row.precision).toFixed(3)}</td>
                                  <td className="py-1.5 px-2">{Number(row.recall).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-emerald-600">{Number(row.f1).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-rose-600">{Number(row.false_positive_rate).toFixed(3)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Probability Calibration</h3>
                          <span className="text-[10px] font-mono text-slate-400">
                            ECE: {cal.expected_calibration_error ?? '—'} &bull; Brier: {cal.brier_score ?? '—'}
                          </span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Bin</th>
                                <th className="py-1.5 px-2">Count</th>
                                <th className="py-1.5 px-2">Pred</th>
                                <th className="py-1.5 px-2">Obs</th>
                                <th className="py-1.5 px-2">Gap</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(cal.bins || []).map((b) => (
                                <tr key={b.bin_range}>
                                  <td className="py-1.5 px-2">{b.bin_range}</td>
                                  <td className="py-1.5 px-2">{b.count}{b.is_small_bin && !b.is_empty ? ' *' : ''}</td>
                                  <td className="py-1.5 px-2">{b.mean_predicted_prob !== null ? Number(b.mean_predicted_prob).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.observed_fraud_rate !== null ? Number(b.observed_fraud_rate).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.calibration_gap !== null ? Number(b.calibration_gap).toFixed(3) : '—'}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>
                    </div>

                    {/* Dataset Quality & Limitations */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility</h3>
                        <div className="grid grid-cols-2 gap-2">
                          <div>Total Shadow Records: <strong>{dq.total_shadow_evaluations ?? 0}</strong></div>
                          <div>Eligible Records: <strong>{dq.eligible_records ?? 0}</strong></div>
                          <div>Excluded Records: <strong>{dq.excluded_records ?? 0}</strong></div>
                          <div>Missing Predictions: <strong>{dq.missing_ml_prediction_count ?? 0}</strong></div>
                          <div>Duplicates Detected: <strong>{dq.duplicate_records_count ?? 0}</strong></div>
                          <div>Label Coverage: <strong>{dq.label_coverage_percentage ?? 0}%</strong></div>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-amber-50/70 dark:bg-amber-950/20 border border-amber-200 dark:border-amber-800 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-amber-900 dark:text-amber-200 flex items-center gap-1.5">
                          <AlertTriangle className="w-4 h-4" /> Statistical Limitations &amp; Governance
                        </h3>
                        <ul className="list-disc pl-4 space-y-1 text-amber-800 dark:text-amber-300">
                          {limitations.map((item, idx) => (
                            <li key={idx}>{item}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                )
              })()}
            </div>
          )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 5: ML READINESS & SHADOW MODE
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-shadow' && (
            <div className="space-y-6">
              {/* ML Model Registry Section */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-4">
                  <div>
                    <h2 className="text-base font-semibold text-slate-900 dark:text-white">Machine Learning Model Registry</h2>
                    <p className="text-xs text-slate-500">
                      Catalog of candidate Machine Learning models, versions, and activation states.
                    </p>
                  </div>

                  <button
                    onClick={() => setShowModelModal(true)}
                    className="inline-flex items-center gap-2 px-3.5 py-2 text-sm font-medium text-white bg-emerald-600 hover:bg-emerald-700 rounded-lg transition"
                  >
                    <Cpu className="w-4 h-4" />
                    Register ML Model
                  </button>
                </div>

                <div className="overflow-x-auto">
                  <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                    <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                      <tr>
                        <th className="py-2.5 px-3">Model ID &amp; Name</th>
                        <th className="py-2.5 px-3">Type</th>
                        <th className="py-2.5 px-3">Version</th>
                        <th className="py-2.5 px-3">Metrics (AUC / F1)</th>
                        <th className="py-2.5 px-3">Status</th>
                        <th className="py-2.5 px-3 text-right">Actions</th>
                      </tr>
                    </thead>
                    <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                      {models.map((m) => {
                        const rocAuc = m.evaluationMetrics?.roc_auc ?? m.evaluationMetrics?.auc_roc
                        const f1Val = m.evaluationMetrics?.f1
                        const isSelected = selectedModelId === m.modelId
                        return (
                          <tr
                            key={m.modelId}
                            onClick={() => setSelectedModelId(isSelected ? null : m.modelId)}
                            className={`cursor-pointer hover:bg-slate-50 dark:hover:bg-slate-700/30 ${isSelected ? 'bg-emerald-50/50 dark:bg-emerald-950/20' : ''}`}
                          >
                            <td className="py-2.5 px-3">
                              <span className="font-semibold text-slate-900 dark:text-white block">{m.modelName}</span>
                              <span className="text-[10px] text-slate-400 font-mono">{m.modelId}</span>
                            </td>
                            <td className="py-2.5 px-3 font-mono text-[11px]">{m.modelType}</td>
                            <td className="py-2.5 px-3 font-mono text-[11px]">v{m.modelVersion}</td>
                            <td className="py-2.5 px-3 font-mono text-[11px]">
                              {m.evaluationMetrics ? `AUC: ${rocAuc ?? 'N/A'} | F1: ${f1Val ?? 'N/A'}` : 'N/A'}
                            </td>
                            <td className="py-2.5 px-3">
                              <span className={`px-2 py-0.5 rounded text-[10px] font-bold ${m.status === 'ACTIVE' ? 'bg-emerald-50 text-emerald-700 border border-emerald-200' : m.status === 'SHADOW' ? 'bg-purple-50 text-purple-700 border border-purple-200' : 'bg-slate-100 text-slate-600 border border-slate-200'}`}>
                                {m.status}
                              </span>
                            </td>
                            <td className="py-2.5 px-3 text-right" onClick={(e) => e.stopPropagation()}>
                              <div className="inline-flex gap-1">
                                {m.status !== 'SHADOW' && (
                                  <button
                                    onClick={() => handleModelStatusChange(m.modelId, 'SHADOW')}
                                    className="px-2 py-1 text-[10px] font-medium rounded bg-purple-50 text-purple-700 hover:bg-purple-100 dark:bg-purple-950/60 dark:text-purple-300"
                                  >
                                    Set Shadow
                                  </button>
                                )}
                                {m.status !== 'INACTIVE' && (
                                  <button
                                    onClick={() => handleModelStatusChange(m.modelId, 'INACTIVE')}
                                    className="px-2 py-1 text-[10px] font-medium rounded bg-slate-100 text-slate-700 hover:bg-slate-200 dark:bg-slate-800 dark:text-slate-300"
                                  >
                                    Deactivate
                                  </button>
                                )}
                              </div>
                            </td>
                          </tr>
                        )
                      })}
                    </tbody>
                  </table>
                </div>

                {/* Model Lifecycle & Offline Comparison Matrix */}
                <div className="pt-4 border-t border-slate-100 dark:border-slate-700 space-y-4">
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800 flex flex-col sm:flex-row sm:items-center justify-between gap-2 text-xs">
                    <div className="flex items-center gap-2 text-slate-700 dark:text-slate-300">
                      <ShieldCheck className="w-4 h-4 text-emerald-600 shrink-0" />
                      <span>
                        <strong>Lifecycle:</strong> Trained (Offline) &rarr; Evaluated &rarr; Candidate (INACTIVE) &rarr; Shadow &rarr; Active.
                        Live checkout remains protected by deterministic rules (<code>DisabledFraudModelScoringService</code> active).
                      </span>
                    </div>
                    <span className="text-[10px] font-mono text-slate-400 shrink-0">Click any row above to inspect CM &amp; Features</span>
                  </div>

                  {/* Comparison Table */}
                  {models.length > 0 && (
                    <div className="space-y-2">
                      <h3 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Offline Evaluation Comparison Matrix
                      </h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Model</th>
                              <th className="py-2 px-3">Accuracy</th>
                              <th className="py-2 px-3">Precision</th>
                              <th className="py-2 px-3">Recall</th>
                              <th className="py-2 px-3">F1</th>
                              <th className="py-2 px-3">ROC-AUC</th>
                              <th className="py-2 px-3">PR-AUC</th>
                              <th className="py-2 px-3">Threshold</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono text-[11px]">
                            {models.map((m) => {
                              const em = m.evaluationMetrics || {}
                              const roc = em.roc_auc ?? em.auc_roc
                              return (
                                <tr key={`cmp-${m.modelId}`} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                                  <td className="py-2 px-3 font-sans font-semibold text-slate-900 dark:text-white">{m.modelName}</td>
                                  <td className="py-2 px-3">{em.accuracy !== undefined ? Number(em.accuracy).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3">{em.precision !== undefined ? Number(em.precision).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3">{em.recall !== undefined ? Number(em.recall).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3 font-bold text-emerald-600 dark:text-emerald-400">{em.f1 !== undefined ? Number(em.f1).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{roc !== undefined ? Number(roc).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3">{em.pr_auc !== undefined ? Number(em.pr_auc).toFixed(4) : '—'}</td>
                                  <td className="py-2 px-3">{em.threshold !== undefined ? Number(em.threshold).toFixed(3) : '0.500'}</td>
                                </tr>
                              )
                            })}
                          </tbody>
                        </table>
                      </div>
                    </div>
                  )}

                  {/* Selected Model Detail Panel (Confusion Matrix + Feature Importances) */}
                  {selectedModelId && (() => {
                    const sel = models.find((m) => m.modelId === selectedModelId)
                    if (!sel) return null
                    const em = sel.evaluationMetrics || {}
                    const cm = Array.isArray(em.confusion_matrix) && em.confusion_matrix.length === 2 ? em.confusion_matrix : null
                    const fi = em.feature_importances && typeof em.feature_importances === 'object' ? Object.entries(em.feature_importances) : []
                    const maxImp = fi.length > 0 ? Math.max(...fi.map(([, v]) => Number(v) || 0), 0.0001) : 1

                    return (
                      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 p-4 rounded-xl bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-700">
                        {/* Confusion Matrix */}
                        <div className="space-y-2">
                          <h4 className="text-xs font-semibold text-slate-900 dark:text-white">
                            Confusion Matrix — {sel.modelName}
                          </h4>
                          {cm ? (
                            <div className="grid grid-cols-3 gap-1.5 text-center text-xs max-w-xs">
                              <div />
                              <div className="text-[10px] font-semibold text-slate-500 py-1">Pred Legit</div>
                              <div className="text-[10px] font-semibold text-slate-500 py-1">Pred Fraud</div>
                              <div className="text-[10px] font-semibold text-slate-500 flex items-center justify-end pr-2">Actual Legit</div>
                              <div className="p-3 rounded bg-emerald-100 dark:bg-emerald-950/60 text-emerald-800 dark:text-emerald-300 font-bold">{cm[0][0]} (TN)</div>
                              <div className="p-3 rounded bg-amber-100 dark:bg-amber-950/60 text-amber-800 dark:text-amber-300 font-bold">{cm[0][1]} (FP)</div>
                              <div className="text-[10px] font-semibold text-slate-500 flex items-center justify-end pr-2">Actual Fraud</div>
                              <div className="p-3 rounded bg-rose-100 dark:bg-rose-950/60 text-rose-800 dark:text-rose-300 font-bold">{cm[1][0]} (FN)</div>
                              <div className="p-3 rounded bg-sky-100 dark:bg-sky-950/60 text-sky-800 dark:text-sky-300 font-bold">{cm[1][1]} (TP)</div>
                            </div>
                          ) : (
                            <p className="text-xs text-slate-400 italic">No confusion matrix recorded for this model.</p>
                          )}
                        </div>

                        {/* Feature Importances */}
                        <div className="space-y-2">
                          <h4 className="text-xs font-semibold text-slate-900 dark:text-white">
                            Top Feature Importances — {sel.modelName}
                          </h4>
                          {fi.length > 0 ? (
                            <div className="space-y-1.5">
                              {fi.slice(0, 8).map(([feat, val]) => {
                                const pct = Math.min(100, Math.round((Number(val) / maxImp) * 100))
                                return (
                                  <div key={feat} className="space-y-0.5">
                                    <div className="flex justify-between text-[11px] font-mono">
                                      <span className="text-slate-700 dark:text-slate-300 truncate">{feat}</span>
                                      <span className="text-slate-500">{Number(val).toFixed(4)}</span>
                                    </div>
                                    <div className="h-1.5 w-full bg-slate-200 dark:bg-slate-800 rounded-full overflow-hidden">
                                      <div style={{ width: `${pct}%` }} className="h-full bg-emerald-500 rounded-full" />
                                    </div>
                                  </div>
                                )
                              })}
                            </div>
                          ) : (
                            <p className="text-xs text-slate-400 italic">No feature importance metadata recorded for this model.</p>
                          )}
                        </div>
                      </div>
                    )
                  })()}
                </div>
              </div>

              {/* Shadow Mode Architecture & Telemetry */}
              <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 shadow-sm space-y-4">
                <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                  <div>
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Shadow Mode Dual-Evaluation Telemetry</h3>
                    <p className="text-xs text-slate-500">
                      Passive asynchronous ML inference: rule-based engine remains authoritative; ML predictions never block or reject orders.
                    </p>
                  </div>
                  <div className="flex flex-wrap items-center gap-2">
                    <span className={`px-2.5 py-1 rounded text-xs font-semibold border ${shadowMetrics?.shadowIntegrationEnabled ? 'bg-purple-50 text-purple-700 border-purple-200 dark:bg-purple-950/50 dark:text-purple-300 dark:border-purple-800' : 'bg-slate-100 text-slate-600 border-slate-200 dark:bg-slate-900 dark:text-slate-400 dark:border-slate-700'}`}>
                      Shadow Integration: {shadowMetrics?.shadowIntegrationEnabled ? 'ENABLED' : 'DISABLED'}
                    </span>
                    <span className={`px-2.5 py-1 rounded text-xs font-semibold border ${shadowMetrics?.inferenceClientEnabled ? 'bg-emerald-50 text-emerald-700 border-emerald-200 dark:bg-emerald-950/50 dark:text-emerald-300 dark:border-emerald-800' : 'bg-slate-100 text-slate-600 border-slate-200 dark:bg-slate-900 dark:text-slate-400 dark:border-slate-700'}`}>
                      ML Client: {shadowMetrics?.inferenceClientEnabled ? 'ENABLED' : 'DISABLED'}
                    </span>
                    <span className="px-2.5 py-1 rounded text-xs font-mono bg-slate-100 text-slate-700 dark:bg-slate-900 dark:text-slate-300 border border-slate-200 dark:border-slate-700">
                      Model: {shadowMetrics?.activeModelId || 'NONE'} v{shadowMetrics?.activeModelVersion || '0.0.0'}
                    </span>
                  </div>
                </div>

                {/* Shadow KPIs */}
                <div className="grid grid-cols-2 md:grid-cols-3 lg:grid-cols-6 gap-3 text-xs pt-1">
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Total Shadow Evaluations</span>
                    <span className="text-lg font-bold text-slate-900 dark:text-white">{shadowMetrics?.totalShadowEvaluations || 0}</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                    <span className="text-lg font-bold text-emerald-600">{shadowMetrics?.agreementRate ?? 0}%</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Disagreement Rate</span>
                    <span className="text-lg font-bold text-amber-600">{shadowMetrics?.disagreementRate ?? 0}%</span>
                    <span className="text-[10px] text-slate-400 block">
                      R&#x2191;ML&#x2193;: {shadowMetrics?.ruleHighMlLowCount ?? 0} &bull; R&#x2193;ML&#x2191;: {shadowMetrics?.ruleLowMlHighCount ?? 0}
                    </span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">ML Inference Failures</span>
                    <span className="text-lg font-bold text-rose-600">{(shadowMetrics?.failedEvaluations || 0) + (shadowMetrics?.unavailableCount || 0)}</span>
                    <span className="text-[10px] text-slate-400 block">
                      Failed: {shadowMetrics?.failedEvaluations || 0} &bull; Unavail: {shadowMetrics?.unavailableCount || 0}
                    </span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">Avg Latency</span>
                    <span className="text-lg font-bold text-slate-700 dark:text-slate-300">{shadowMetrics?.averageInferenceTimeMs || 0} ms</span>
                  </div>
                  <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                    <span className="text-slate-400 block text-[10px]">P95 Latency</span>
                    <span className="text-lg font-bold text-slate-700 dark:text-slate-300">{shadowMetrics?.p95InferenceTimeMs || 0} ms</span>
                  </div>
                </div>

                {/* Filters */}
                <div className="pt-2 flex flex-wrap items-center gap-2 text-xs">
                  <input
                    type="text"
                    value={shadowFilters.modelVersion}
                    onChange={(e) => setShadowFilters({ ...shadowFilters, page: 0, modelVersion: e.target.value })}
                    placeholder="Filter model version (e.g. 1.0.0)"
                    className="px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                  />
                  <select
                    value={shadowFilters.agreement}
                    onChange={(e) => setShadowFilters({ ...shadowFilters, page: 0, agreement: e.target.value })}
                    className="px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                  >
                    <option value="">All Agreement States</option>
                    <option value="true">Agreed Only</option>
                    <option value="false">Disagreed Only</option>
                  </select>
                  <select
                    value={shadowFilters.mlPrediction}
                    onChange={(e) => setShadowFilters({ ...shadowFilters, page: 0, mlPrediction: e.target.value })}
                    className="px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                  >
                    <option value="">All ML Predictions</option>
                    <option value="HIGHER_RISK">HIGHER_RISK</option>
                    <option value="LOWER_RISK">LOWER_RISK</option>
                    <option value="UNAVAILABLE">UNAVAILABLE</option>
                  </select>
                  <select
                    value={shadowFilters.ruleRiskLevel}
                    onChange={(e) => setShadowFilters({ ...shadowFilters, page: 0, ruleRiskLevel: e.target.value })}
                    className="px-2.5 py-1.5 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                  >
                    <option value="">All Rule Risk Levels</option>
                    <option value="LOW">LOW</option>
                    <option value="MEDIUM">MEDIUM</option>
                    <option value="HIGH">HIGH</option>
                    <option value="CRITICAL">CRITICAL</option>
                  </select>
                </div>

                {/* Rule-vs-ML Comparison Table */}
                <div className="pt-2 space-y-3">
                  <div className="flex items-center justify-between">
                    <h4 className="text-xs font-semibold uppercase tracking-wider text-slate-500">
                      Rule-vs-ML Comparison Ledger
                    </h4>
                    {shadowLoading && <Loader2 className="w-4 h-4 animate-spin text-emerald-600" />}
                  </div>

                  {shadowError && (
                    <div className="p-3 rounded-lg bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                      {shadowError}
                    </div>
                  )}

                  {(!shadowLoading && (!shadowPage?.content || shadowPage.content.length === 0)) ? (
                    <div className="p-8 text-center text-xs text-slate-400 bg-slate-50 dark:bg-slate-900/40 rounded-lg">
                      No shadow evaluations recorded matching the selected filters.
                    </div>
                  ) : (
                    <div className="overflow-x-auto">
                      <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                        <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                          <tr>
                            <th className="py-2 px-3">Order Reference</th>
                            <th className="py-2 px-3">Rule Risk Level</th>
                            <th className="py-2 px-3">Rule Score</th>
                            <th className="py-2 px-3">ML Probability</th>
                            <th className="py-2 px-3">ML Prediction</th>
                            <th className="py-2 px-3">Agreement</th>
                            <th className="py-2 px-3">Model Version</th>
                            <th className="py-2 px-3">Evaluation Timestamp</th>
                          </tr>
                        </thead>
                        <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                          {(shadowPage?.content || []).map((item, idx) => (
                            <tr key={`${item.orderId}-${idx}`} className="hover:bg-slate-50 dark:hover:bg-slate-700/30">
                              <td className="py-2 px-3 font-medium text-slate-900 dark:text-white">
                                {item.orderReference || `#${item.orderId}`}
                              </td>
                              <td className="py-2 px-3">
                                <span className={`px-2 py-0.5 rounded text-[10px] font-semibold border ${SEVERITY_COLORS[item.ruleRiskLevel] || ''}`}>
                                  {item.ruleRiskLevel}
                                </span>
                              </td>
                              <td className="py-2 px-3 font-bold text-slate-800 dark:text-slate-200">{item.ruleRiskScore}/100</td>
                              <td className="py-2 px-3 font-mono">
                                {item.mlProbability !== null && item.mlProbability !== undefined ? Number(item.mlProbability).toFixed(4) : '—'}
                              </td>
                              <td className="py-2 px-3">
                                <span className={`px-2 py-0.5 rounded text-[10px] font-semibold ${item.mlPrediction === 'HIGHER_RISK' ? 'bg-rose-50 text-rose-700 dark:bg-rose-950/60 dark:text-rose-300' : item.mlPrediction === 'LOWER_RISK' ? 'bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300' : 'bg-slate-100 text-slate-600 dark:bg-slate-800 dark:text-slate-400'}`}>
                                  {item.mlPrediction || item.evaluationStatus}
                                </span>
                              </td>
                              <td className="py-2 px-3">
                                {item.agreement === true ? (
                                  <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-emerald-50 text-emerald-700 dark:bg-emerald-950/60 dark:text-emerald-300">AGREE</span>
                                ) : item.agreement === false ? (
                                  <span className="px-2 py-0.5 rounded text-[10px] font-semibold bg-amber-50 text-amber-700 dark:bg-amber-950/60 dark:text-amber-300">{item.disagreementType || 'DISAGREE'}</span>
                                ) : (
                                  <span className="text-slate-400">—</span>
                                )}
                              </td>
                              <td className="py-2 px-3 font-mono text-[11px]">v{item.modelVersion}</td>
                              <td className="py-2 px-3 text-slate-400">{item.evaluatedAt ? new Date(item.evaluatedAt).toLocaleString() : '—'}</td>
                            </tr>
                          ))}
                        </tbody>
                      </table>
                    </div>
                  )}

                  {/* Pagination */}
                  {shadowPage && shadowPage.totalPages > 1 && (
                    <div className="flex items-center justify-between pt-2 text-xs text-slate-500">
                      <span>
                        Page {shadowPage.number + 1} of {shadowPage.totalPages} ({shadowPage.totalElements} records)
                      </span>
                      <div className="flex gap-2">
                        <button
                          disabled={shadowPage.first}
                          onClick={() => setShadowFilters({ ...shadowFilters, page: Math.max(0, shadowFilters.page - 1) })}
                          className="px-3 py-1 rounded border border-slate-300 dark:border-slate-700 disabled:opacity-40"
                        >
                          Previous
                        </button>
                        <button
                          disabled={shadowPage.last}
                          onClick={() => setShadowFilters({ ...shadowFilters, page: shadowFilters.page + 1 })}
                          className="px-3 py-1 rounded border border-slate-300 dark:border-slate-700 disabled:opacity-40"
                        >
                          Next
                        </button>
                      </div>
                    </div>
                  )}
                </div>
              </div>
            </div>
          )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 6: ML EVALUATION & CALIBRATION (SPRINT 3D)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-evaluation' && (
            <div className="space-y-6">
              {evalLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading evaluation reports...
                </div>
              )}

              {evalError && (
                <div className="p-4 rounded-xl bg-rose-50 dark:bg-rose-950/40 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                  {evalError}
                </div>
              )}

              {!evalLoading && !evalError && (!evalSummary || evalSummary.available === false) && (
                <div className="p-10 text-center rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2">
                  <Sliders className="w-8 h-8 text-slate-400 mx-auto" />
                  <h3 className="text-base font-bold text-slate-900 dark:text-white">NO EVALUATION DATA AVAILABLE</h3>
                  <p className="text-xs text-slate-500 max-w-md mx-auto">
                    No genuine shadow evaluation &amp; calibration reports have been recorded yet. Run the offline Python evaluation pipeline (`ml/evaluate_shadow.py`) on adjudicated shadow data to publish a versioned report.
                  </p>
                </div>
              )}

              {!evalLoading && evalSummary?.available && (() => {
                const comp = evalSummary.comparison || {}
                const mlM = comp.ml_metrics || {}
                const ruleM = comp.rule_metrics || {}
                const deltas = comp.metric_deltas || {}
                const agree = comp.agreement || {}
                const dq = evalSummary.dataset_quality || {}
                const thr = evalSummary.thresholds || {}
                const cal = evalSummary.calibration || {}
                const limitations = Array.isArray(evalSummary.limitations) ? evalSummary.limitations : []

                return (
                  <div className="space-y-6">
                    {/* History selector & Overview */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                        <div>
                          <h2 className="text-base font-semibold text-slate-900 dark:text-white">
                            Shadow Evaluation Report: {evalSummary.model_name} (v{evalSummary.model_version})
                          </h2>
                          <p className="text-xs text-slate-500 font-mono">
                            ID: {evalSummary.evaluation_id} &bull; Dataset: {evalSummary.dataset_version} &bull; Evaluated: {new Date(evalSummary.evaluated_at).toLocaleString()}
                          </p>
                        </div>
                        {evalHistory.length > 1 && (
                          <select
                            value={evalSummary.evaluation_id}
                            onChange={(e) => loadModelEvaluationData(e.target.value)}
                            className="px-3 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                          >
                            {evalHistory.map((h) => (
                              <option key={h.evaluation_id} value={h.evaluation_id}>
                                {h.evaluation_id} (v{h.model_version}, n={h.sample_size})
                              </option>
                            ))}
                          </select>
                        )}
                      </div>

                      <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Eligible Sample Size</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{evalSummary.sample_size}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                          <span className="text-lg font-bold text-rose-600">{evalSummary.fraud_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Legitimate</span>
                          <span className="text-lg font-bold text-emerald-600">{evalSummary.legitimate_count}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Label Coverage</span>
                          <span className="text-lg font-bold text-sky-600">{evalSummary.label_coverage_pct}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Agreement Rate</span>
                          <span className="text-lg font-bold text-purple-600">{agree.agreement_rate ?? 0}%</span>
                        </div>
                      </div>
                    </div>

                    {/* Rule vs ML Comparative Table */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Rule-vs-ML Comparative Metrics</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Metric</th>
                              <th className="py-2 px-3">Rule Engine (Authoritative)</th>
                              <th className="py-2 px-3">ML Model (Shadow)</th>
                              <th className="py-2 px-3">Delta (ML - Rule)</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60 font-mono">
                            {[
                              ['Precision', ruleM.precision, mlM.precision, deltas.precision_delta],
                              ['Recall', ruleM.recall, mlM.recall, deltas.recall_delta],
                              ['F1 Score', ruleM.f1, mlM.f1, deltas.f1_delta],
                              ['False Positive Rate', ruleM.false_positive_rate, mlM.false_positive_rate, null],
                              ['False Negative Rate', ruleM.false_negative_rate, mlM.false_negative_rate, null],
                              ['ROC-AUC', null, mlM.roc_auc, null],
                              ['PR-AUC', null, mlM.pr_auc, null],
                              ['Brier Score', null, mlM.brier_score, null],
                            ].map(([label, rVal, mVal, dVal]) => (
                              <tr key={label}>
                                <td className="py-2 px-3 font-sans font-medium text-slate-900 dark:text-white">{label}</td>
                                <td className="py-2 px-3">{rVal !== null && rVal !== undefined ? Number(rVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3 font-bold text-sky-600 dark:text-sky-400">{mVal !== null && mVal !== undefined ? Number(mVal).toFixed(4) : '—'}</td>
                                <td className="py-2 px-3">{dVal !== null && dVal !== undefined ? `${dVal > 0 ? '+' : ''}${Number(dVal).toFixed(4)}` : '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>

                    {/* Threshold Sensitivity & Calibration */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Threshold Sensitivity (Advisory Only)</h3>
                          <span className="text-[10px] font-mono text-slate-400">Registered: {thr.registered_threshold ?? 0.5}</span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Thr</th>
                                <th className="py-1.5 px-2">Prec</th>
                                <th className="py-1.5 px-2">Rec</th>
                                <th className="py-1.5 px-2">F1</th>
                                <th className="py-1.5 px-2">FPR</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(thr.sweep || []).map((row) => (
                                <tr key={row.threshold}>
                                  <td className="py-1.5 px-2 font-bold">{row.threshold}</td>
                                  <td className="py-1.5 px-2">{Number(row.precision).toFixed(3)}</td>
                                  <td className="py-1.5 px-2">{Number(row.recall).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-emerald-600">{Number(row.f1).toFixed(3)}</td>
                                  <td className="py-1.5 px-2 text-rose-600">{Number(row.false_positive_rate).toFixed(3)}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                        <div className="flex items-center justify-between">
                          <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Probability Calibration</h3>
                          <span className="text-[10px] font-mono text-slate-400">
                            ECE: {cal.expected_calibration_error ?? '—'} &bull; Brier: {cal.brier_score ?? '—'}
                          </span>
                        </div>
                        <div className="overflow-x-auto max-h-72">
                          <table className="w-full text-left text-[11px] font-mono text-slate-600 dark:text-slate-300">
                            <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400">
                              <tr>
                                <th className="py-1.5 px-2">Bin</th>
                                <th className="py-1.5 px-2">Count</th>
                                <th className="py-1.5 px-2">Pred</th>
                                <th className="py-1.5 px-2">Obs</th>
                                <th className="py-1.5 px-2">Gap</th>
                              </tr>
                            </thead>
                            <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                              {(cal.bins || []).map((b) => (
                                <tr key={b.bin_range}>
                                  <td className="py-1.5 px-2">{b.bin_range}</td>
                                  <td className="py-1.5 px-2">{b.count}{b.is_small_bin && !b.is_empty ? ' *' : ''}</td>
                                  <td className="py-1.5 px-2">{b.mean_predicted_prob !== null ? Number(b.mean_predicted_prob).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.observed_fraud_rate !== null ? Number(b.observed_fraud_rate).toFixed(3) : '—'}</td>
                                  <td className="py-1.5 px-2">{b.calibration_gap !== null ? Number(b.calibration_gap).toFixed(3) : '—'}</td>
                                </tr>
                              ))}
                            </tbody>
                          </table>
                        </div>
                      </div>
                    </div>

                    {/* Dataset Quality & Limitations */}
                    <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                      <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility</h3>
                        <div className="grid grid-cols-2 gap-2">
                          <div>Total Shadow Records: <strong>{dq.total_shadow_evaluations ?? 0}</strong></div>
                          <div>Eligible Records: <strong>{dq.eligible_records ?? 0}</strong></div>
                          <div>Excluded Records: <strong>{dq.excluded_records ?? 0}</strong></div>
                          <div>Missing Predictions: <strong>{dq.missing_ml_prediction_count ?? 0}</strong></div>
                          <div>Duplicates Detected: <strong>{dq.duplicate_records_count ?? 0}</strong></div>
                          <div>Label Coverage: <strong>{dq.label_coverage_percentage ?? 0}%</strong></div>
                        </div>
                      </div>

                      <div className="p-5 rounded-xl bg-amber-50/70 dark:bg-amber-950/20 border border-amber-200 dark:border-amber-800 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-amber-900 dark:text-amber-200 flex items-center gap-1.5">
                          <AlertTriangle className="w-4 h-4" /> Statistical Limitations &amp; Governance
                        </h3>
                        <ul className="list-disc pl-4 space-y-1 text-amber-800 dark:text-amber-300">
                          {limitations.map((item, idx) => (
                            <li key={idx}>{item}</li>
                          ))}
                        </ul>
                      </div>
                    </div>
                  </div>
                )
              })()}
            </div>
          )}
          {/* ══════════════════════════════════════════════════════════════
              TAB 7: MODEL GOVERNANCE & CANARY (SPRINT 4)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'governance' && (
            <div className="space-y-6">
              {govLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading governance &amp; canary telemetry...
                </div>
              )}

              {!govLoading && (
                <>
                  {/* Permanent Safety Banner */}
                  <div className="p-4 rounded-xl bg-emerald-950/80 border border-emerald-700 text-emerald-100 flex flex-wrap items-center justify-between gap-2">
                    <div className="flex items-center gap-2 text-xs font-semibold tracking-wide">
                      <ShieldCheck className="w-5 h-5 text-emerald-400 flex-shrink-0" />
                      <span>APPROVED MODELS REMAIN INACTIVE. RULE-BASED FRAUD DETECTION REMAINS AUTHORITATIVE.</span>
                    </div>
                    <span className="px-2 py-0.5 rounded font-mono text-[10px] bg-black/50 text-emerald-300 border border-emerald-700">
                      LIVE ML: DISABLED
                    </span>
                  </div>

                  {/* ML MODEL GOVERNANCE CENTER */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-emerald-900/50 space-y-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-base font-bold text-slate-900 dark:text-white">ML MODEL GOVERNANCE CENTER</h3>
                        <p className="text-xs text-slate-500 dark:text-slate-400">
                          Candidate lifecycle: REGISTERED &rarr; VALIDATION_PENDING &rarr; VALIDATED &rarr; APPROVED / REJECTED &rarr; ARCHIVED. No activation control exists.
                        </p>
                      </div>
                      {govStats?.statusCounts && (
                        <div className="flex flex-wrap gap-1.5 text-[10px] font-mono">
                          {Object.entries(govStats.statusCounts).map(([st, cnt]) => (
                            <span key={st} className="px-2 py-0.5 rounded bg-slate-100 dark:bg-black text-slate-700 dark:text-emerald-300 border border-slate-200 dark:border-emerald-900">
                              {st}: {cnt}
                            </span>
                          ))}
                        </div>
                      )}
                    </div>

                    {govModels.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-4 text-center">No ML model candidates registered for governance review.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-black uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-800">
                            <tr>
                              <th className="py-2 px-3">Model</th>
                              <th className="py-2 px-3">Lifecycle</th>
                              <th className="py-2 px-3">Validation</th>
                              <th className="py-2 px-3">Schema / Dataset</th>
                              <th className="py-2 px-3">Artifact Checksum</th>
                              <th className="py-2 px-3">Runtime</th>
                              <th className="py-2 px-3">Governance Actions</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                            {govModels.map((m) => (
                              <tr key={m.modelId}>
                                <td className="py-2 px-3">
                                  <div className="font-semibold text-slate-900 dark:text-white">{m.modelName}</div>
                                  <div className="font-mono text-[10px] text-slate-400">{m.modelId} &bull; v{m.modelVersion} ({m.modelType})</div>
                                </td>
                                <td className="py-2 px-3 font-mono text-[11px] font-semibold text-emerald-500">{m.governanceStatus}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{m.validationStatus}</td>
                                <td className="py-2 px-3 text-[11px]">
                                  v{m.featureSchemaVersion} / {m.trainingDatasetVersion || 'N/A'}
                                </td>
                                <td className="py-2 px-3 font-mono text-[10px]">
                                  {m.artifactChecksum ? `${m.artifactChecksum.slice(0, 12)}...` : 'MISSING'}
                                </td>
                                <td className="py-2 px-3 font-mono text-[10px] text-slate-400">{m.runtimeStatus}</td>
                                <td className="py-2 px-3">
                                  <div className="flex flex-wrap gap-1.5">
                                    <button
                                      type="button"
                                      onClick={() => handleInspectModelGovernance(m.modelId)}
                                      className="px-2 py-1 rounded bg-slate-100 dark:bg-slate-800 text-slate-700 dark:text-slate-200 hover:bg-slate-200 text-[10px]"
                                    >
                                      Inspect
                                    </button>
                                    {(m.governanceStatus === 'REGISTERED' || m.governanceStatus === 'REJECTED') && (
                                      <button
                                        type="button"
                                        onClick={() => handleModelLifecycleAction(m.modelId, 'submit')}
                                        className="px-2 py-1 rounded bg-sky-700 text-white hover:bg-sky-800 text-[10px]"
                                      >
                                        Validate
                                      </button>
                                    )}
                                    {m.governanceStatus === 'VALIDATED' && (
                                      <button
                                        type="button"
                                        onClick={() => handleModelLifecycleAction(m.modelId, 'approve')}
                                        className="px-2 py-1 rounded bg-emerald-700 text-white hover:bg-emerald-800 text-[10px]"
                                      >
                                        Approve
                                      </button>
                                    )}
                                    {m.governanceStatus !== 'ARCHIVED' && m.governanceStatus !== 'APPROVED' && m.governanceStatus !== 'REJECTED' && (
                                      <button
                                        type="button"
                                        onClick={() => handleModelLifecycleAction(m.modelId, 'reject')}
                                        className="px-2 py-1 rounded bg-rose-700 text-white hover:bg-rose-800 text-[10px]"
                                      >
                                        Reject
                                      </button>
                                    )}
                                    {m.governanceStatus !== 'ARCHIVED' && (
                                      <button
                                        type="button"
                                        onClick={() => handleModelLifecycleAction(m.modelId, 'archive')}
                                        className="px-2 py-1 rounded bg-slate-700 text-white hover:bg-slate-600 text-[10px]"
                                      >
                                        Archive
                                      </button>
                                    )}
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}

                    {selectedGovModelId && selectedModelEvidence && (
                      <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 pt-3 border-t border-slate-200 dark:border-slate-800 text-xs">
                        <div className="p-3.5 rounded-lg bg-slate-50 dark:bg-black border border-slate-200 dark:border-slate-800 space-y-2">
                          <div className="font-semibold text-slate-900 dark:text-white">
                            Validation Gate ({selectedGovModelId}): {selectedModelEvidence.eligibleForApproval ? 'ELIGIBLE' : 'BLOCKED'}
                          </div>
                          <ul className="space-y-1 text-[11px]">
                            {(selectedModelEvidence.checks || []).map((c, idx) => (
                              <li key={idx} className={c.passed ? 'text-emerald-500' : 'text-rose-400'}>
                                {c.passed ? '✓' : '✗'} {c.check}: {c.message}
                              </li>
                            ))}
                          </ul>
                        </div>
                        <div className="p-3.5 rounded-lg bg-slate-50 dark:bg-black border border-slate-200 dark:border-slate-800 space-y-2">
                          <div className="font-semibold text-slate-900 dark:text-white">
                            Immutable Governance History ({selectedGovModelId})
                          </div>
                          {selectedModelHistory.length === 0 ? (
                            <p className="text-slate-400 italic">No audit entries yet.</p>
                          ) : (
                            <ul className="space-y-1 text-[11px] max-h-40 overflow-y-auto">
                              {selectedModelHistory.map((h) => (
                                <li key={h.id} className="text-slate-600 dark:text-slate-300">
                                  <span className="font-mono text-emerald-500">{h.action}</span> ({h.previousStatus} &rarr; {h.newStatus}) by {h.administratorId} — {h.reason}
                                </li>
                              ))}
                            </ul>
                          )}
                        </div>
                      </div>
                    )}
                  </div>

                  {/* Canary Configuration & Passive Rollback Banner */}
                  <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex items-center justify-between">
                        <div>
                          <h3 className="text-base font-semibold text-slate-900 dark:text-white">Canary Deployment Configuration</h3>
                          <p className="text-xs text-slate-500">Server-authoritative canary traffic &amp; hybrid weights (disabled by default).</p>
                        </div>
                        <span className={`px-2.5 py-1 rounded text-xs font-bold border ${canaryStatus?.canaryEnabled ? 'bg-purple-50 text-purple-700 border-purple-200' : 'bg-slate-100 text-slate-600 border-slate-200 dark:bg-slate-900 dark:text-slate-400 dark:border-slate-700'}`}>
                          {canaryStatus?.canaryStatus || 'DISABLED'}
                        </span>
                      </div>

                      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Canary %</span>
                          <span className="text-lg font-bold text-slate-900 dark:text-white">{canaryStatus?.canaryPercentage ?? 0}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Model Version</span>
                          <span className="text-sm font-mono font-bold text-slate-900 dark:text-white">v{canaryStatus?.modelVersion || '0.0.0'}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">Rule Weight</span>
                          <span className="text-lg font-bold text-emerald-600">{canaryStatus?.ruleWeight ?? 1.0}</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">ML Weight</span>
                          <span className="text-lg font-bold text-sky-600">{canaryStatus?.mlWeight ?? 0.0}</span>
                        </div>
                      </div>

                      {canaryStatus?.canaryEnabled && (
                        <button
                          onClick={handleManualRollback}
                          className="px-4 py-2 rounded-lg text-xs font-semibold bg-rose-600 text-white hover:bg-rose-700 transition"
                        >
                          Trigger Manual Canary Rollback (Deactivate)
                        </button>
                      )}
                    </div>

                    {/* Canary Monitoring & Passive Rollback */}
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                      <div className="flex items-center justify-between">
                        <div>
                          <h3 className="text-base font-semibold text-slate-900 dark:text-white">Canary Monitoring &amp; Rollback Advisor</h3>
                          <p className="text-xs text-slate-500">Passive monitoring only; never auto-modifies live scoring.</p>
                        </div>
                        <span className={`px-2.5 py-1 rounded text-xs font-bold ${canaryMonitoring?.monitoringStatus === 'HEALTHY' ? 'bg-emerald-50 text-emerald-700' : canaryMonitoring?.monitoringStatus === 'CRITICAL' ? 'bg-rose-50 text-rose-700' : 'bg-amber-50 text-amber-700'}`}>
                          {canaryMonitoring?.monitoringStatus || 'NO_DATA'}
                        </span>
                      </div>

                      <div className="grid grid-cols-2 sm:grid-cols-4 gap-3 text-xs">
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60">
                          <span className="text-slate-400 block text-[10px]">Success Rate</span>
                          <span className="text-base font-bold text-emerald-600">{canaryMonitoring?.inferenceSuccessRate ?? 0}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60">
                          <span className="text-slate-400 block text-[10px]">Failure Rate</span>
                          <span className="text-base font-bold text-rose-600">{canaryMonitoring?.inferenceFailureRate ?? 0}%</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60">
                          <span className="text-slate-400 block text-[10px]">P95 Latency</span>
                          <span className="text-base font-bold text-slate-700 dark:text-slate-300">{canaryMonitoring?.p95LatencyMs ?? 0} ms</span>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60">
                          <span className="text-slate-400 block text-[10px]">Disagreement</span>
                          <span className="text-base font-bold text-amber-600">{canaryMonitoring?.disagreementRate ?? 0}%</span>
                        </div>
                      </div>

                      {rollbackRecs?.rollbackRecommended && (
                        <div className="p-3 rounded-lg bg-rose-50 dark:bg-rose-950/30 border border-rose-200 dark:border-rose-800 text-xs text-rose-700 dark:text-rose-300">
                          <strong>Rollback Recommended:</strong> {(rollbackRecs.reasons || []).join('; ')}
                        </div>
                      )}
                    </div>
                  </div>

                  {/* Dual-Approval Promotion Requests */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Dual-Approval Model Promotion Requests</h3>
                    {promoRequests.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-4 text-center">No model promotion requests recorded yet.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Request ID</th>
                              <th className="py-2 px-3">Model</th>
                              <th className="py-2 px-3">Transition</th>
                              <th className="py-2 px-3">Canary / Weights</th>
                              <th className="py-2 px-3">Requester</th>
                              <th className="py-2 px-3">Status</th>
                              <th className="py-2 px-3 text-right">Actions</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                            {promoRequests.map((r) => (
                              <tr key={r.requestId}>
                                <td className="py-2 px-3 font-mono text-[11px]">{r.requestId}</td>
                                <td className="py-2 px-3">{r.modelId} (v{r.modelVersion})</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{r.currentStatus} &rarr; {r.targetStatus}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{r.canaryPercentage}% | {r.ruleWeight}/{r.mlWeight}</td>
                                <td className="py-2 px-3">{r.requestedBy}</td>
                                <td className="py-2 px-3">
                                  <span className={`px-2 py-0.5 rounded text-[10px] font-bold ${r.requestStatus === 'APPROVED' ? 'bg-emerald-50 text-emerald-700' : r.requestStatus === 'REJECTED' ? 'bg-rose-50 text-rose-700' : 'bg-amber-50 text-amber-700'}`}>
                                    {r.requestStatus}
                                  </span>
                                </td>
                                <td className="py-2 px-3 text-right">
                                  {r.requestStatus === 'PENDING' && (
                                    <div className="inline-flex gap-1">
                                      <button
                                        onClick={() => handlePromotionDecision(r.requestId, true)}
                                        className="px-2 py-1 text-[10px] font-semibold rounded bg-emerald-600 text-white hover:bg-emerald-700"
                                      >
                                        Approve
                                      </button>
                                      <button
                                        onClick={() => handlePromotionDecision(r.requestId, false)}
                                        className="px-2 py-1 text-[10px] font-semibold rounded bg-rose-600 text-white hover:bg-rose-700"
                                      >
                                        Reject
                                      </button>
                                    </div>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Governance Audit Timeline */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Governance Audit History</h3>
                    {govHistory.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-4 text-center">No governance audit events recorded.</p>
                    ) : (
                      <div className="space-y-2 text-xs">
                        {govHistory.map((ev) => (
                          <div key={ev.id} className="p-2.5 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-800 flex flex-col sm:flex-row sm:items-center justify-between gap-1">
                            <div>
                              <span className="font-mono font-bold text-emerald-700 dark:text-emerald-400 mr-2">{ev.action}</span>
                              <span className="text-slate-700 dark:text-slate-300">{ev.details}</span>
                            </div>
                            <span className="text-[10px] text-slate-400 shrink-0">
                              {ev.performedBy} &bull; {ev.createdAt ? new Date(ev.createdAt).toLocaleString() : ''}
                            </span>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>
                </>
              )}
            </div>
          )}
          {/* ══════════════════════════════════════════════════════════════
              TAB 8: DATASET OPERATIONS & LABEL QUALITY (SPRINT 5)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'dataset-ops' && (
            <div className="space-y-6">
              {dsOpsLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading dataset operations &amp; label quality...
                </div>
              )}

              {!dsOpsLoading && (
                <>
                  {/* Sprint 11 Infrastructure & Integrity Status */}
                  <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">
                          Sprint 11 — Infrastructure &amp; Integrity Status
                        </h3>
                        <p className="text-[11px] text-slate-500">
                          System health &amp; verification states only (not fraud risk).
                        </p>
                      </div>
                      <span className="px-2 py-0.5 rounded font-mono text-[10px] bg-rose-100 dark:bg-rose-950 text-rose-800 dark:text-rose-300">
                        ML INFERENCE: {infraIntegrity?.mlInferenceStatus || 'DISABLED'}
                      </span>
                    </div>
                    <div className="grid grid-cols-2 md:grid-cols-6 gap-2.5 text-[11px]">
                      {[
                        ['Collection', infraIntegrity?.fraudCollectionStatus || 'NOT_CHECKED'],
                        ['Outbox', infraIntegrity?.outboxHealthStatus || 'NOT_CHECKED'],
                        ['Data Integrity', infraIntegrity?.dataIntegrityStatus || 'NOT_CHECKED'],
                        ['Dataset Checksums', infraIntegrity?.datasetIntegrityStatus || 'NOT_CHECKED'],
                        ['Experiment Repro', infraIntegrity?.experimentReproducibilityStatus || 'NOT_CHECKED'],
                        ['Feature Manifest', infraIntegrity?.featureManifestStatus || 'VERIFIED'],
                      ].map(([label, st]) => (
                        <div key={label} className="p-2.5 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                          <span className="text-slate-400 block text-[10px]">{label}</span>
                          <span className={`font-mono font-semibold ${
                            st === 'HEALTHY' || st === 'VERIFIED' ? 'text-emerald-600'
                              : st === 'WARNING' || st === 'INCOMPLETE' ? 'text-amber-600'
                              : st === 'ERROR' || st === 'MISMATCH' ? 'text-rose-600'
                              : 'text-slate-500'
                          }`}>{st}</span>
                        </div>
                      ))}
                    </div>
                  </div>

                  {/* Sprint 9 Fraud Data Collection Health & Milestones */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                          Sprint 9 — Fraud Data Collection Health &amp; Label Maturity
                        </h3>
                        <p className="text-xs text-slate-500">
                          Privacy-safe aggregate telemetry of real adjudicated fraud records.
                        </p>
                      </div>
                      <div className="flex flex-wrap gap-1.5 font-mono text-[10px]">
                        <span className="px-2 py-0.5 rounded bg-slate-200 dark:bg-slate-900 text-slate-700 dark:text-slate-300">
                          {(collectionHealth?.collectionStatus || 'INSUFFICIENT_DATA').replaceAll('_', ' ')}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-sky-100 dark:bg-sky-950 text-sky-800 dark:text-sky-300">
                          {(collectionHealth?.technicalReadiness || 'TECHNICALLY_READY').replaceAll('_', ' ')}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-amber-100 dark:bg-amber-950 text-amber-800 dark:text-amber-300">
                          {(collectionHealth?.statisticalReadiness || 'STATISTICALLY_INSUFFICIENT').replaceAll('_', ' ')}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-rose-100 dark:bg-rose-950 text-rose-800 dark:text-rose-300">
                          {(collectionHealth?.researchReadiness || 'RESEARCH_NOT_READY').replaceAll('_', ' ')}
                        </span>
                      </div>
                    </div>

                    <div className="grid grid-cols-2 md:grid-cols-6 gap-3 text-xs">
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Total Evaluations</span>
                        <span className="text-lg font-bold text-slate-900 dark:text-white">{collectionHealth?.totalFraudEvaluations ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Total Alerts</span>
                        <span className="text-lg font-bold text-slate-900 dark:text-white">{collectionHealth?.totalFraudAlerts ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Awaiting Review</span>
                        <span className="text-lg font-bold text-amber-600">{collectionHealth?.awaitingAdjudication ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Finalized Labels</span>
                        <span className="text-lg font-bold text-emerald-600">{collectionHealth?.finalizedLabels ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Reopened Labels</span>
                        <span className="text-lg font-bold text-purple-600">{collectionHealth?.reopenedLabels ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Evidence Complete</span>
                        <span className="text-lg font-bold text-sky-600">{collectionHealth?.completeness?.evidenceCompletenessPct ?? 0}%</span>
                      </div>
                    </div>

                    {collectionHealth?.milestones && (
                      <div className="flex flex-wrap gap-2 text-[11px]">
                        {Object.entries(collectionHealth.milestones).map(([k, v]) => (
                          <span
                            key={k}
                            className={`px-2.5 py-1 rounded-full border ${
                              v
                                ? 'bg-emerald-50 text-emerald-700 border-emerald-200 dark:bg-emerald-950/40 dark:text-emerald-300 dark:border-emerald-800'
                                : 'bg-slate-100 text-slate-600 border-slate-200 dark:bg-slate-900 dark:text-slate-400 dark:border-slate-700'
                            }`}
                          >
                            {v ? '✓' : '○'} {k}
                          </span>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Sprint 10 Dataset Growth Milestones & Collection Trends */}
                  {datasetMilestones?.milestones && (
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <div className="flex flex-wrap items-center justify-between gap-2">
                        <div>
                          <h3 className="text-base font-semibold text-slate-900 dark:text-white">
                            Sprint 10 — Dataset Growth Milestones
                          </h3>
                          <p className="text-xs text-slate-500">
                            Tracking targets only — milestone completion is not deployment permission.
                          </p>
                        </div>
                        <span className="px-2 py-0.5 rounded font-mono text-[10px] bg-slate-100 dark:bg-slate-900 text-slate-600 dark:text-slate-300">
                          REAL PERSISTED DATA ONLY
                        </span>
                      </div>
                      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-3 text-xs">
                        {datasetMilestones.milestones.map((m, idx) => (
                          <div key={idx} className="p-3.5 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800 space-y-2">
                            <div className="flex items-center justify-between gap-1">
                              <span className="font-semibold text-slate-900 dark:text-white text-[11px]">{m.name}</span>
                              <span className={`px-1.5 py-0.5 rounded text-[10px] font-mono ${m.met ? 'bg-emerald-100 text-emerald-700 dark:bg-emerald-950 dark:text-emerald-300' : 'bg-amber-100 text-amber-700 dark:bg-amber-950 dark:text-amber-300'}`}>
                                {m.met ? 'MET' : `${m.remainingRecords} LEFT`}
                              </span>
                            </div>
                            <div className="w-full h-1.5 bg-slate-200 dark:bg-slate-800 rounded-full overflow-hidden">
                              <div className="h-full bg-emerald-600" style={{ width: `${Math.min(100, m.recordsProgressPct || 0)}%` }} />
                            </div>
                            <div className="text-[11px] text-slate-600 dark:text-slate-400 space-y-0.5">
                              <div>Records: <strong>{m.currentRecords}/{m.targetRecords}</strong> ({m.recordsProgressPct}%)</div>
                              <div>Fraud: <strong>{m.currentFraudLabels}/{m.targetFraudLabels}</strong> &bull; Legit: <strong>{m.currentLegitimateLabels}/{m.targetLegitimateLabels}</strong></div>
                              <div>Coverage: <strong>{m.currentLabelCoveragePct}%</strong> / {m.targetLabelCoveragePct}%</div>
                            </div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {/* Sprint 10 Collection Trends (Real Persisted Data) */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-base font-semibold text-slate-900 dark:text-white">Data Collection Trends</h3>
                        <p className="text-xs text-slate-500">Per-day persisted evaluations, alerts, and adjudications (never simulated).</p>
                      </div>
                      <select
                        value={collectionTrendPeriod}
                        onChange={(e) => setCollectionTrendPeriod(e.target.value)}
                        className="px-2.5 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      >
                        <option value="7d">Last 7 days</option>
                        <option value="30d">Last 30 days</option>
                        <option value="90d">Last 90 days</option>
                      </select>
                    </div>
                    {(!collectionTrends?.series || collectionTrends.series.length === 0) ? (
                      <p className="text-xs text-slate-400 italic py-3 text-center">No persisted fraud collection events in the selected window.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Date (UTC)</th>
                              <th className="py-2 px-3">Evaluations</th>
                              <th className="py-2 px-3">Alerts</th>
                              <th className="py-2 px-3">Adjudications</th>
                              <th className="py-2 px-3">Fraud</th>
                              <th className="py-2 px-3">Legit</th>
                              <th className="py-2 px-3">Finalized</th>
                              <th className="py-2 px-3">Reopened</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                            {collectionTrends.series.slice(-14).map((r, i) => (
                              <tr key={i}>
                                <td className="py-1.5 px-3 font-mono">{r.date}</td>
                                <td className="py-1.5 px-3">{r.evaluations}</td>
                                <td className="py-1.5 px-3">{r.alerts}</td>
                                <td className="py-1.5 px-3">{r.adjudications}</td>
                                <td className="py-1.5 px-3 text-rose-600 font-semibold">{r.confirmedFraud}</td>
                                <td className="py-1.5 px-3 text-emerald-600 font-semibold">{r.confirmedLegitimate}</td>
                                <td className="py-1.5 px-3">{r.finalized}</td>
                                <td className="py-1.5 px-3">{r.reopened}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Dataset Quality KPIs & Warnings */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-3">
                      <div>
                        <h3 className="text-base font-semibold text-slate-900 dark:text-white">Dataset Quality &amp; Eligibility Overview</h3>
                        <p className="text-xs text-slate-500">Status: <strong>{dsQuality?.qualityStatus || 'UNKNOWN'}</strong> &bull; Label Coverage: <strong>{dsQuality?.labelCoveragePct ?? 0}%</strong></p>
                      </div>
                      <div className="flex flex-wrap gap-2">
                        <button
                          onClick={handleCreateDatasetVersion}
                          className="px-3.5 py-2 rounded-lg text-xs font-semibold bg-emerald-600 text-white hover:bg-emerald-700 transition"
                        >
                          Create Immutable Dataset Version
                        </button>
                        <button
                          onClick={handleSafeExportCsv}
                          className="px-3.5 py-2 rounded-lg text-xs font-semibold border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-50 dark:hover:bg-slate-700 transition"
                        >
                          Export Privacy-Safe CSV
                        </button>
                      </div>
                    </div>

                    <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Eligible Records</span>
                        <span className="text-lg font-bold text-emerald-600">{dsQuality?.eligibleCount ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Excluded Records</span>
                        <span className="text-lg font-bold text-slate-700 dark:text-slate-300">{dsQuality?.excludedCount ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Confirmed Fraud</span>
                        <span className="text-lg font-bold text-rose-600">{dsQuality?.fraudCount ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Legitimate</span>
                        <span className="text-lg font-bold text-sky-600">{dsQuality?.legitimateCount ?? 0}</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-800">
                        <span className="text-slate-400 block text-[10px]">Unverified Backlog</span>
                        <span className="text-lg font-bold text-amber-600">{dsQuality?.unverifiedCount ?? 0}</span>
                      </div>
                    </div>

                    {Array.isArray(dsQuality?.warnings) && dsQuality.warnings.length > 0 && (
                      <div className="p-3 rounded-lg bg-amber-50 dark:bg-amber-950/30 border border-amber-200 dark:border-amber-800 text-xs text-amber-800 dark:text-amber-300 space-y-1">
                        <strong className="flex items-center gap-1.5"><AlertTriangle className="w-4 h-4" /> Data Quality Warnings</strong>
                        <ul className="list-disc pl-4 space-y-0.5">
                          {dsQuality.warnings.map((w, i) => <li key={i}>{w}</li>)}
                        </ul>
                      </div>
                    )}
                  </div>

                  {/* Admin Adjudication Queue */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <div className="flex flex-col sm:flex-row sm:items-center justify-between gap-2">
                      <h3 className="text-base font-semibold text-slate-900 dark:text-white">Fraud Adjudication Queue</h3>
                      <div className="flex flex-wrap items-center gap-2">
                        <input
                          type="text"
                          value={adjSearch}
                          onChange={(e) => setAdjSearch(e.target.value)}
                          placeholder="Search order ref..."
                          className="px-2.5 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                        />
                        <select
                          value={adjPriorityFilter}
                          onChange={(e) => setAdjPriorityFilter(e.target.value)}
                          className="px-2.5 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                        >
                          <option value="">All Review Priorities</option>
                          <option value="PRIORITY">PRIORITY</option>
                          <option value="NORMAL">NORMAL</option>
                          <option value="LOW_PRIORITY">LOW_PRIORITY</option>
                        </select>
                        <select
                          value={adjMaturityFilter}
                          onChange={(e) => setAdjMaturityFilter(e.target.value)}
                          className="px-2.5 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                        >
                          <option value="">All Maturities</option>
                          <option value="NOT_REVIEWED">NOT_REVIEWED</option>
                          <option value="REVIEW_PENDING">REVIEW_PENDING</option>
                          <option value="REVIEWED">REVIEWED</option>
                          <option value="FINALIZED">FINALIZED</option>
                          <option value="REOPENED">REOPENED</option>
                        </select>
                        <select
                          value={adjOutcomeFilter}
                          onChange={(e) => setAdjOutcomeFilter(e.target.value)}
                          className="px-2.5 py-1.5 text-xs rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                        >
                          <option value="">All Outcomes</option>
                          <option value="UNVERIFIED">UNVERIFIED</option>
                          <option value="INSUFFICIENT_EVIDENCE">INSUFFICIENT_EVIDENCE</option>
                          <option value="CONFIRMED_FRAUD">CONFIRMED_FRAUD</option>
                          <option value="LEGITIMATE_TRANSACTION">LEGITIMATE_TRANSACTION</option>
                          <option value="FALSE_POSITIVE_ALERT">FALSE_POSITIVE_ALERT</option>
                        </select>
                        <button
                          type="button"
                          onClick={loadDatasetOpsData}
                          className="px-2.5 py-1.5 text-xs rounded-lg bg-slate-100 dark:bg-slate-700 text-slate-700 dark:text-slate-200 hover:bg-slate-200"
                        >
                          Apply
                        </button>
                      </div>
                    </div>

                    {(!adjQueue?.content || adjQueue.content.length === 0) ? (
                      <p className="text-xs text-slate-400 italic py-4 text-center">No orders matching adjudication filter.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Order Ref</th>
                              <th className="py-2 px-3">Rule Score</th>
                              <th className="py-2 px-3">Outcome</th>
                              <th className="py-2 px-3">Maturity</th>
                              <th className="py-2 px-3 text-right">Quick Adjudicate</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                            {adjQueue.content.map((row) => (
                              <tr key={row.orderId}>
                                <td className="py-2 px-3 font-medium text-slate-900 dark:text-white">{row.orderReference || `#${row.orderId}`}</td>
                                <td className="py-2 px-3 font-bold">{row.riskScore}/100 ({row.riskLevel})</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{row.adjudicationOutcome}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{row.labelMaturity}</td>
                                <td className="py-2 px-3 text-right">
                                  <div className="inline-flex gap-1">
                                    <button onClick={() => handleQuickAdjudicate(row.orderId, 'CONFIRMED_FRAUD')} className="px-2 py-1 text-[10px] rounded bg-rose-50 text-rose-700 hover:bg-rose-100">Fraud</button>
                                    <button onClick={() => handleQuickAdjudicate(row.orderId, 'LEGITIMATE_TRANSACTION')} className="px-2 py-1 text-[10px] rounded bg-emerald-50 text-emerald-700 hover:bg-emerald-100">Legit</button>
                                    <button onClick={() => handleQuickAdjudicate(row.orderId, 'FALSE_POSITIVE_ALERT')} className="px-2 py-1 text-[10px] rounded bg-purple-50 text-purple-700 hover:bg-purple-100">FP</button>
                                  </div>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Immutable Dataset Versions & Feature Manifest */}
                  <div className="grid grid-cols-1 lg:grid-cols-2 gap-6">
                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Immutable Dataset Versions</h3>
                      {dsVersions.length === 0 ? (
                        <p className="text-xs text-slate-400 italic">No dataset versions created yet.</p>
                      ) : (
                        <div className="space-y-2 text-xs">
                          {dsVersions.map((v) => (
                            <div key={v.datasetVersion} className="p-2.5 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-800">
                              <div className="flex justify-between font-mono font-bold text-slate-900 dark:text-white">
                                <span>{v.datasetVersion}</span>
                                <span>n={v.eligibleCount} ({v.fraudCount}F / {v.legitimateCount}L)</span>
                              </div>
                              <div className="text-[10px] text-slate-400 font-mono truncate">SHA-256: {v.exportChecksum}</div>
                            </div>
                          ))}
                        </div>
                      )}
                    </div>

                    <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                      <h3 className="text-sm font-semibold text-slate-900 dark:text-white">
                        Feature Manifest (v{dsManifest?.manifestVersion || '1.0.0'})
                      </h3>
                      <div className="text-xs space-y-1 max-h-60 overflow-y-auto">
                        {(dsManifest?.allowedFeatures || []).map((f) => (
                          <div key={f.name} className="flex justify-between font-mono text-[11px] py-1 border-b border-slate-100 dark:border-slate-800">
                            <span className="text-emerald-700 dark:text-emerald-400">{f.name}</span>
                            <span className="text-slate-400">{f.dataType}</span>
                          </div>
                        ))}
                        {(dsManifest?.excludedColumns || []).map((e) => (
                          <div key={e.name} className="flex justify-between font-mono text-[11px] py-1 border-b border-slate-100 dark:border-slate-800">
                            <span className="text-rose-600 line-through">{e.name}</span>
                            <span className="text-slate-400">{e.exclusionReason}</span>
                          </div>
                        ))}
                      </div>
                    </div>
                  </div>
                </>
              )}
            </div>
          )}
          {/* ══════════════════════════════════════════════════════════════
              TAB 9: ML EXPERIMENT LABORATORY (SPRINT 6)
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'experiments' && (
            <div className="space-y-6">
              {expLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading ML Experiment Laboratory...
                </div>
              )}

              {!expLoading && (
                <>
                  {/* Experiment Overview KPIs */}
                  <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700">
                      <span className="text-slate-400 block text-[10px]">Total Experiments</span>
                      <span className="text-xl font-bold text-slate-900 dark:text-white">{expOverview?.totalExperiments ?? 0}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700">
                      <span className="text-slate-400 block text-[10px]">Completed</span>
                      <span className="text-xl font-bold text-emerald-600">{expOverview?.completedExperiments ?? 0}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700">
                      <span className="text-slate-400 block text-[10px]">Failed</span>
                      <span className="text-xl font-bold text-rose-600">{expOverview?.failedExperiments ?? 0}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700">
                      <span className="text-slate-400 block text-[10px]">Active (Queued/Running)</span>
                      <span className="text-xl font-bold text-amber-600">{expOverview?.activeExperiments ?? 0}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700">
                      <span className="text-slate-400 block text-[10px]">Avg Duration</span>
                      <span className="text-xl font-bold text-sky-600">{expOverview?.avgTrainingDurationMs ?? 0} ms</span>
                    </div>
                  </div>

                  {/* Sprint 8 Research Evaluation & Rule-vs-ML Evidence Panel */}
                  <div className="p-4 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3 text-xs">
                    <div className="flex flex-wrap items-center justify-between gap-2">
                      <div>
                        <h3 className="text-sm font-semibold text-slate-900 dark:text-white">
                          Sprint 8 — Research Evaluation &amp; Rule-vs-ML Evidence
                        </h3>
                        <p className="text-[11px] text-slate-500 dark:text-slate-400">
                          Rule Engine remains authoritative. Offline research metrics never claim live protection.
                        </p>
                      </div>
                      <div className="flex flex-wrap gap-1.5 font-mono text-[10px]">
                        <span className="px-2 py-0.5 rounded bg-slate-200 dark:bg-slate-900 text-slate-700 dark:text-slate-300">OFFLINE EVALUATION</span>
                        <span className="px-2 py-0.5 rounded bg-purple-100 dark:bg-purple-950 text-purple-800 dark:text-purple-300">RESEARCH ONLY</span>
                        <span className="px-2 py-0.5 rounded bg-sky-100 dark:bg-sky-950 text-sky-800 dark:text-sky-300">ADVISORY</span>
                        <span className="px-2 py-0.5 rounded bg-rose-100 dark:bg-rose-950 text-rose-800 dark:text-rose-300">NOT ACTIVE</span>
                        {researchSummary?.eligibilityStatus !== 'EVALUATION_READY' && (
                          <span className="px-2 py-0.5 rounded bg-amber-100 dark:bg-amber-950 text-amber-800 dark:text-amber-300">INSUFFICIENT EVIDENCE</span>
                        )}
                      </div>
                    </div>
                    <div className="grid grid-cols-1 md:grid-cols-4 gap-3">
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-700">
                        <span className="text-[10px] text-slate-400 block">Dataset Eligibility</span>
                        <span className="font-semibold text-slate-900 dark:text-white">
                          {researchSummary?.eligibilityStatus ?? 'NOT_ELIGIBLE'}
                        </span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-700">
                        <span className="text-[10px] text-slate-400 block">Eligible Real Records</span>
                        <span className="font-semibold text-slate-900 dark:text-white">
                          {researchSummary?.datasetEligibility?.eligibleCount ?? 0}
                        </span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-700">
                        <span className="text-[10px] text-slate-400 block">Live Rule Engine</span>
                        <span className="font-semibold text-emerald-600">AUTHORITATIVE</span>
                      </div>
                      <div className="p-3 rounded-lg bg-slate-50 dark:bg-slate-900/50 border border-slate-200 dark:border-slate-700">
                        <span className="text-[10px] text-slate-400 block">Research Conclusion</span>
                        <span className="font-semibold text-amber-600">
                          {researchSummary?.conclusion ?? 'INCONCLUSIVE — insufficient evidence'}
                        </span>
                      </div>
                    </div>
                  </div>

                  {expRec?.available && (
                    <div className="p-3.5 rounded-xl bg-emerald-50/70 dark:bg-emerald-950/20 border border-emerald-200 dark:border-emerald-800 text-xs text-emerald-900 dark:text-emerald-200 flex flex-wrap items-center justify-between gap-2">
                      <span>
                        <strong>Advisory Candidate:</strong> {expRec.recommendedExperimentId} ({expRec.algorithm} on {expRec.datasetVersion}) — {expRec.criteria}.
                      </span>
                      <div className="flex gap-1.5 font-mono text-[10px]">
                        <span className="px-2 py-0.5 rounded bg-slate-200 dark:bg-slate-800 text-slate-700 dark:text-slate-300">OFFLINE EXPERIMENT</span>
                        <span className="px-2 py-0.5 rounded bg-amber-100 dark:bg-amber-950 text-amber-800 dark:text-amber-300">VALIDATION ONLY</span>
                        <span className="px-2 py-0.5 rounded bg-rose-100 dark:bg-rose-950 text-rose-800 dark:text-rose-300">NOT ACTIVE</span>
                        <span className="px-2 py-0.5 rounded bg-sky-100 dark:bg-sky-950 text-sky-800 dark:text-sky-300">ADVISORY</span>
                      </div>
                    </div>
                  )}

                  {!expRec?.available && (
                    <div className="p-3 rounded-xl bg-slate-100 dark:bg-slate-900/60 border border-slate-200 dark:border-slate-700 text-xs flex flex-wrap items-center justify-between gap-2">
                      <span className="text-slate-600 dark:text-slate-300">Offline experimentation &amp; validation only. Experimental models never protect live transactions.</span>
                      <div className="flex gap-1.5 font-mono text-[10px]">
                        <span className="px-2 py-0.5 rounded bg-slate-200 dark:bg-slate-800 text-slate-700 dark:text-slate-300">OFFLINE EXPERIMENT</span>
                        <span className="px-2 py-0.5 rounded bg-amber-100 dark:bg-amber-950 text-amber-800 dark:text-amber-300">VALIDATION ONLY</span>
                        <span className="px-2 py-0.5 rounded bg-rose-100 dark:bg-rose-950 text-rose-800 dark:text-rose-300">NOT ACTIVE</span>
                        <span className="px-2 py-0.5 rounded bg-sky-100 dark:bg-sky-950 text-sky-800 dark:text-sky-300">ADVISORY</span>
                      </div>
                    </div>
                  )}

                  {/* Bounded Experiment Creation Form */}
                  <form onSubmit={handleCreateExperiment} className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-4">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Queue Bounded Offline Experiment</h3>
                    <div className="grid grid-cols-1 md:grid-cols-3 lg:grid-cols-6 gap-3 text-xs">
                      <input
                        type="text"
                        required
                        value={newExp.experimentName}
                        onChange={(e) => setNewExp({ ...newExp, experimentName: e.target.value })}
                        placeholder="Experiment name"
                        className="p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      />
                      <select
                        required
                        value={newExp.datasetVersion}
                        onChange={(e) => setNewExp({ ...newExp, datasetVersion: e.target.value })}
                        className="p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      >
                        <option value="">Select Dataset Version</option>
                        {dsVersions.map((v) => (
                          <option key={v.datasetVersion} value={v.datasetVersion}>{v.datasetVersion}</option>
                        ))}
                      </select>
                      <select
                        value={newExp.algorithm}
                        onChange={(e) => setNewExp({ ...newExp, algorithm: e.target.value })}
                        className="p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      >
                        <option value="logistic_regression">Logistic Regression</option>
                        <option value="decision_tree">Decision Tree</option>
                        <option value="random_forest">Random Forest</option>
                        <option value="gradient_boosting">Gradient Boosting</option>
                        <option value="lightgbm">LightGBM</option>
                        <option value="xgboost">XGBoost (Optional)</option>
                      </select>
                      <select
                        value={newExp.splitStrategy}
                        onChange={(e) => setNewExp({ ...newExp, splitStrategy: e.target.value })}
                        className="p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      >
                        <option value="stratified">Stratified Split</option>
                        <option value="chronological">Chronological Split</option>
                        <option value="group">Group Split (Customer)</option>
                        <option value="group_chronological">Group + Chronological</option>
                      </select>
                      <select
                        value={newExp.imbalanceStrategy}
                        onChange={(e) => setNewExp({ ...newExp, imbalanceStrategy: e.target.value })}
                        className="p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-900 text-slate-900 dark:text-white"
                      >
                        <option value="class_weight">Class Weights</option>
                        <option value="smote">SMOTE (Train Only)</option>
                        <option value="random_oversample">Random Oversample</option>
                        <option value="random_undersample">Random Undersample</option>
                        <option value="none">No Balancing</option>
                      </select>
                      <button
                        type="submit"
                        className="px-4 py-2 rounded-lg bg-emerald-600 text-white font-semibold hover:bg-emerald-700 transition"
                      >
                        Queue Experiment
                      </button>
                    </div>
                  </form>

                  {/* Experiment History Table */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-800 border border-slate-200 dark:border-slate-700 space-y-3">
                    <h3 className="text-base font-semibold text-slate-900 dark:text-white">Experiment Registry &amp; Comparison</h3>
                    {expList.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-4 text-center">No experiments recorded yet.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-slate-900/60 uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-700">
                            <tr>
                              <th className="py-2 px-3">Experiment ID &amp; Name</th>
                              <th className="py-2 px-3">Algorithm</th>
                              <th className="py-2 px-3">Dataset</th>
                              <th className="py-2 px-3">Split / Balance</th>
                              <th className="py-2 px-3">F1 / ROC-AUC</th>
                              <th className="py-2 px-3">Status</th>
                              <th className="py-2 px-3 text-right">Actions</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-700/60">
                            {expList.map((e) => (
                              <tr key={e.experimentId}>
                                <td className="py-2 px-3">
                                  <span className="font-semibold text-slate-900 dark:text-white block">{e.experimentName}</span>
                                  <span className="text-[10px] font-mono text-slate-400">{e.experimentId}</span>
                                </td>
                                <td className="py-2 px-3 font-mono text-[11px]">{e.algorithm}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{e.datasetVersion}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">{e.splitStrategy} / {e.imbalanceStrategy}</td>
                                <td className="py-2 px-3 font-mono text-[11px]">
                                  {e.metrics?.f1 !== undefined ? `F1: ${e.metrics.f1} | AUC: ${e.metrics.roc_auc ?? '—'}` : '—'}
                                </td>
                                <td className="py-2 px-3">
                                  <span className={`px-2 py-0.5 rounded text-[10px] font-bold ${e.status === 'COMPLETED' ? 'bg-emerald-50 text-emerald-700' : e.status === 'FAILED' || e.status === 'CANCELLED' ? 'bg-rose-50 text-rose-700' : 'bg-amber-50 text-amber-700'}`}>
                                    {e.status}
                                  </span>
                                </td>
                                <td className="py-2 px-3 text-right">
                                  {(e.status === 'QUEUED' || e.status === 'RUNNING') && (
                                    <button
                                      onClick={() => handleCancelExperiment(e.experimentId)}
                                      className="px-2 py-1 text-[10px] rounded bg-rose-50 text-rose-700 hover:bg-rose-100"
                                    >
                                      Cancel
                                    </button>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                </>
              )}
            </div>
          )}
        </>
      )}

          {/* ══════════════════════════════════════════════════════════════
              TAB 10: FRAUD ML MONITORING & DRIFT CENTER
             ══════════════════════════════════════════════════════════════ */}
          {activeTab === 'ml-monitoring' && (
            <div className="space-y-6">
              <div className="p-4 rounded-xl bg-emerald-950/80 border border-emerald-700 text-emerald-100 flex flex-wrap items-center justify-between gap-3">
                <div className="text-xs font-semibold">
                  OBSERVATIONAL &amp; ADVISORY MONITORING ONLY — LIVE ML REMAINS DISABLED. RULE ENGINE REMAINS AUTHORITATIVE.
                </div>
                <button
                  type="button"
                  onClick={handleTriggerMonitoringRun}
                  disabled={monLoading}
                  className="px-3.5 py-2 rounded-lg text-xs font-semibold bg-emerald-600 text-white hover:bg-emerald-700 transition"
                >
                  Trigger Advisory Monitoring Run
                </button>
              </div>

              {monLoading && (
                <div className="p-8 text-center text-sm text-slate-500 flex items-center justify-center gap-2">
                  <Loader2 className="w-4 h-4 animate-spin text-emerald-600" /> Loading ML Monitoring &amp; Drift Center...
                </div>
              )}

              {!monLoading && (
                <>
                  {/* Dashboard Summary Cards */}
                  <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                      <span className="text-slate-400 block text-[10px]">Data Quality</span>
                      <span className="text-lg font-bold text-emerald-500">
                        {monSummary?.latestRun?.dataQualityStatus || 'NO_DATA'} ({monSummary?.latestRun?.dataQualityScore ?? 0})
                      </span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                      <span className="text-slate-400 block text-[10px]">Drift Status</span>
                      <span className="text-lg font-bold text-sky-500">{monSummary?.latestRun?.driftStatus || 'INSUFFICIENT_SAMPLE'}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                      <span className="text-slate-400 block text-[10px]">Performance Monitoring</span>
                      <span className="text-lg font-bold text-amber-500">{monSummary?.latestRun?.performanceStatus || 'INSUFFICIENT_LABELS'}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                      <span className="text-slate-400 block text-[10px]">Open Alerts</span>
                      <span className="text-lg font-bold text-rose-500">{monSummary?.alertCounts?.open ?? 0}</span>
                    </div>
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800">
                      <span className="text-slate-400 block text-[10px]">Total Runs</span>
                      <span className="text-lg font-bold text-slate-900 dark:text-white">{monSummary?.totalRuns ?? 0}</span>
                    </div>
                  </div>

                  {/* Performance & Drift Eligibility Note */}
                  {monLatest?.available && (
                    <div className="p-4 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 text-xs space-y-2">
                      <div className="font-semibold text-slate-900 dark:text-white">
                        Latest Run: <span className="font-mono">{monLatest.runId}</span> ({monLatest.dataOrigin})
                      </div>
                      <div className="text-slate-500 dark:text-slate-400">
                        Reference sample: <strong>{monLatest.referenceSampleSize}</strong> &bull; Current sample: <strong>{monLatest.currentSampleSize}</strong> &bull;
                        Performance eligibility: <strong>{monLatest.performanceReport?.reason || monLatest.performanceStatus}</strong>
                      </div>
                    </div>
                  )}

                  {/* Advisory Monitoring Alerts */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 space-y-3">
                    <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Advisory Monitoring Alerts</h3>
                    {monAlerts.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-3 text-center">No monitoring alerts recorded.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-black uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-800">
                            <tr>
                              <th className="py-2 px-3">Severity</th>
                              <th className="py-2 px-3">Category</th>
                              <th className="py-2 px-3">Title &amp; Message</th>
                              <th className="py-2 px-3">Status</th>
                              <th className="py-2 px-3 text-right">Actions</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                            {monAlerts.map((a) => (
                              <tr key={a.alertId}>
                                <td className="py-2 px-3 font-mono font-semibold">{a.severity}</td>
                                <td className="py-2 px-3 font-mono">{a.category}</td>
                                <td className="py-2 px-3">
                                  <div className="font-semibold text-slate-900 dark:text-white">{a.title}</div>
                                  <div className="text-[11px] text-slate-400">{a.message}</div>
                                </td>
                                <td className="py-2 px-3 font-mono">{a.status}</td>
                                <td className="py-2 px-3 text-right space-x-1.5">
                                  {a.status === 'OPEN' && (
                                    <button
                                      type="button"
                                      onClick={() => handleMonitoringAlertAction(a.alertId, 'acknowledge')}
                                      className="px-2 py-1 rounded bg-sky-700 text-white text-[10px]"
                                    >
                                      Acknowledge
                                    </button>
                                  )}
                                  {a.status !== 'RESOLVED' && (
                                    <button
                                      type="button"
                                      onClick={() => handleMonitoringAlertAction(a.alertId, 'resolve')}
                                      className="px-2 py-1 rounded bg-emerald-700 text-white text-[10px]"
                                    >
                                      Resolve
                                    </button>
                                  )}
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Monitoring Run History */}
                  <div className="p-5 rounded-xl bg-white dark:bg-slate-900 border border-slate-200 dark:border-slate-800 space-y-3">
                    <h3 className="text-sm font-semibold text-slate-900 dark:text-white">Monitoring Run History</h3>
                    {monRuns.length === 0 ? (
                      <p className="text-xs text-slate-400 italic py-3 text-center">No monitoring runs yet. Trigger a manual run above.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full text-left text-xs text-slate-600 dark:text-slate-300">
                          <thead className="bg-slate-50 dark:bg-black uppercase text-[10px] text-slate-400 border-b border-slate-200 dark:border-slate-800">
                            <tr>
                              <th className="py-2 px-3">Run ID</th>
                              <th className="py-2 px-3">Quality</th>
                              <th className="py-2 px-3">Drift</th>
                              <th className="py-2 px-3">Performance</th>
                              <th className="py-2 px-3">Samples (Ref/Cur)</th>
                              <th className="py-2 px-3">Duration</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-100 dark:divide-slate-800">
                            {monRuns.map((r) => (
                              <tr key={r.runId}>
                                <td className="py-2 px-3 font-mono">{r.runId}</td>
                                <td className="py-2 px-3">{r.dataQualityStatus} ({r.dataQualityScore})</td>
                                <td className="py-2 px-3 font-mono">{r.driftStatus}</td>
                                <td className="py-2 px-3 font-mono">{r.performanceStatus}</td>
                                <td className="py-2 px-3">{r.referenceSampleSize} / {r.currentSampleSize}</td>
                                <td className="py-2 px-3">{r.executionDurationMs ?? 0} ms</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                </>
              )}
            </div>
          )}

          {/* TAB 11: LABEL & DATASET INTELLIGENCE CENTER (SPRINT 10) */}
          {activeTab === 'label-dataset-center' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <FileText className="w-5 h-5 text-emerald-400" />
                    Trusted Fraud Label & Leakage-Safe Dataset Intelligence Center
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Offline dataset engineering & label governance. Rule-based engine remains authoritative; live ML remains disabled.
                  </p>
                </div>
                <button
                  onClick={loadLabelDatasetCenterData}
                  disabled={s10Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s10Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Intelligence
                </button>
              </div>

              {/* A. Label Overview & C. Label Quality */}
              {s10Quality && (
                <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                    <div className="flex items-center justify-between">
                      <h3 className="text-sm font-semibold text-emerald-400">A. Label Overview</h3>
                      <span className="text-xs px-2 py-0.5 rounded border border-emerald-700 bg-emerald-950/60 text-emerald-300 font-mono">
                        {s10Quality.readinessStatus}
                      </span>
                    </div>
                    <div className="grid grid-cols-3 gap-2 text-xs">
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Total Labeled</div>
                        <div className="text-lg font-bold">{s10Quality.totalLabeledCases ?? 0}</div>
                      </div>
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Confirmed Fraud</div>
                        <div className="text-lg font-bold text-rose-400">{s10Quality.confirmedFraudCount ?? 0}</div>
                      </div>
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Confirmed Legit</div>
                        <div className="text-lg font-bold text-emerald-400">{s10Quality.confirmedLegitimateCount ?? 0}</div>
                      </div>
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Inconclusive</div>
                        <div className="text-base font-semibold">{s10Quality.inconclusiveCount ?? 0}</div>
                      </div>
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Pending</div>
                        <div className="text-base font-semibold">{s10Quality.pendingCount ?? 0}</div>
                      </div>
                      <div className="p-2.5 rounded-lg bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Confirmed Coverage</div>
                        <div className="text-base font-semibold">{s10Quality.confirmedCoveragePct ?? 0}%</div>
                      </div>
                    </div>
                  </div>

                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                    <div className="flex items-center justify-between">
                      <h3 className="text-sm font-semibold text-emerald-400">C. Label Quality & Readiness</h3>
                      <span className="text-xs font-mono text-slate-300">
                        Score: {s10Quality.labelQualityScore != null ? `${s10Quality.labelQualityScore}/100` : 'WITHHELD'}
                      </span>
                    </div>
                    <div className="grid grid-cols-2 sm:grid-cols-3 gap-2 text-xs">
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Missing Evidence</div>
                        <div className="font-semibold">{s10Quality.missingEvidenceCount ?? 0}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Disputed Labels</div>
                        <div className="font-semibold">{s10Quality.disputedCount ?? 0}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Imbalance Ratio</div>
                        <div className="font-semibold">{s10Quality.classImbalanceRatio != null ? `${s10Quality.classImbalanceRatio}:1` : 'N/A'}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Median Delay</div>
                        <div className="font-semibold">{s10Quality.medianLabelDelayHours != null ? `${s10Quality.medianLabelDelayHours}h` : 'N/A'}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Corrections</div>
                        <div className="font-semibold">{s10Quality.correctedLabelCount ?? 0}</div>
                      </div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">
                        <div className="text-slate-400">Evaluated Orders</div>
                        <div className="font-semibold">{s10Quality.totalEvaluatedOrders ?? 0}</div>
                      </div>
                    </div>
                    {(s10Quality.warnings || []).length > 0 && (
                      <div className="text-xs text-amber-300 bg-amber-950/40 border border-amber-800/60 rounded-lg p-2.5 space-y-1">
                        {s10Quality.warnings.map((w, idx) => <div key={idx}>• {w}</div>)}
                      </div>
                    )}
                  </div>
                </div>
              )}

              {/* B. Adjudication Review */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <h3 className="text-sm font-semibold text-emerald-400">B. Adjudication Review & Label Audit</h3>
                {s10Labels.length === 0 ? (
                  <p className="text-xs text-slate-400">
                    No trusted fraud labels recorded yet. Genuine production adjudications will appear here without fabricated data.
                  </p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-xs">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Label UUID</th>
                          <th className="py-2 px-2">Order Hash</th>
                          <th className="py-2 px-2">Outcome</th>
                          <th className="py-2 px-2">Review Status</th>
                          <th className="py-2 px-2">Evidence</th>
                          <th className="py-2 px-2">Version</th>
                          <th className="py-2 px-2">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s10Labels.map((lbl) => (
                          <tr key={lbl.labelUuid}>
                            <td className="py-2 px-2 font-mono">{lbl.labelUuid}</td>
                            <td className="py-2 px-2 font-mono text-slate-300">{lbl.orderRefHash}</td>
                            <td className="py-2 px-2 font-mono">{lbl.adjudicationOutcome}</td>
                            <td className="py-2 px-2 font-mono">{lbl.reviewStatus}</td>
                            <td className="py-2 px-2">{lbl.evidenceReference || 'MISSING'}</td>
                            <td className="py-2 px-2">v{lbl.labelVersion}</td>
                            <td className="py-2 px-2 flex flex-wrap gap-1.5">
                              <button onClick={() => handleS10Review(lbl.labelUuid, 'APPROVED')} className="px-2 py-0.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">Approve</button>
                              <button onClick={() => handleS10Correct(lbl.labelUuid)} className="px-2 py-0.5 rounded bg-slate-800 hover:bg-slate-700 text-white">Correct</button>
                              <button onClick={() => handleS10Dispute(lbl.labelUuid)} className="px-2 py-0.5 rounded bg-rose-900 hover:bg-rose-800 text-white">Dispute</button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>

              {/* D. Dataset Builder & E. Dataset Validation */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                <form onSubmit={handleS10BuildDataset} className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <h3 className="text-sm font-semibold text-emerald-400">D. Versioned Leakage-Safe Dataset Builder</h3>
                  <div className="grid grid-cols-2 gap-2 text-xs">
                    <div>
                      <label className="block text-slate-400 mb-1">Dataset Version (optional)</label>
                      <input
                        type="text"
                        value={s10BuilderForm.datasetVersion}
                        onChange={(e) => setS10BuilderForm({ ...s10BuilderForm, datasetVersion: e.target.value })}
                        placeholder="e.g. ds-s10-research-v1"
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      />
                    </div>
                    <div>
                      <label className="block text-slate-400 mb-1">Construction Mode</label>
                      <select
                        value={s10BuilderForm.constructionMode}
                        onChange={(e) => setS10BuilderForm({ ...s10BuilderForm, constructionMode: e.target.value })}
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      >
                        <option value="STRICT_ADJUDICATED">STRICT_ADJUDICATED</option>
                        <option value="REVIEWED_LABELS">REVIEWED_LABELS</option>
                        <option value="EXCLUDE_INCONCLUSIVE">EXCLUDE_INCONCLUSIVE</option>
                        <option value="TEMPORAL_EVALUATION">TEMPORAL_EVALUATION</option>
                      </select>
                    </div>
                    <div>
                      <label className="block text-slate-400 mb-1">Split Strategy</label>
                      <select
                        value={s10BuilderForm.splitStrategy}
                        onChange={(e) => setS10BuilderForm({ ...s10BuilderForm, splitStrategy: e.target.value })}
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      >
                        <option value="GROUP_CHRONOLOGICAL">GROUP_CHRONOLOGICAL</option>
                        <option value="GROUP">GROUP</option>
                        <option value="CHRONOLOGICAL">CHRONOLOGICAL</option>
                        <option value="STRATIFIED">STRATIFIED</option>
                      </select>
                    </div>
                    <div>
                      <label className="block text-slate-400 mb-1">Export Format</label>
                      <select
                        value={s10BuilderForm.exportFormat}
                        onChange={(e) => setS10BuilderForm({ ...s10BuilderForm, exportFormat: e.target.value })}
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      >
                        <option value="CSV">CSV</option>
                        <option value="JSONL">JSONL</option>
                      </select>
                    </div>
                  </div>
                  <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium">
                    Build Immutable Dataset Version
                  </button>
                </form>

                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <h3 className="text-sm font-semibold text-emerald-400">E. Dataset Validation & Leakage Report</h3>
                  {!s10SelectedManifest ? (
                    <p className="text-xs text-slate-400">Select or build a dataset version below to inspect its manifest, checksum, leakage checks, and readiness.</p>
                  ) : (
                    <div className="text-xs space-y-2">
                      <div className="font-mono text-slate-300">Version: {s10SelectedManifest.datasetVersion}</div>
                      <div className="font-mono text-slate-400 break-all">Checksum: {s10SelectedManifest.datasetChecksum}</div>
                      <div className="flex flex-wrap gap-2">
                        <span className="px-2 py-0.5 rounded bg-emerald-950/60 border border-emerald-700 text-emerald-300">
                          Leakage: {s10SelectedLeakage?.status}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-slate-900 border border-slate-700 text-slate-200">
                          Readiness: {s10SelectedReadiness?.status}
                        </span>
                        <span className="px-2 py-0.5 rounded bg-slate-900 border border-slate-700 text-slate-200">
                          Eligible: {s10SelectedManifest.eligibleCount}
                        </span>
                      </div>
                      <div className="text-slate-400">{s10SelectedReadiness?.reason}</div>
                    </div>
                  )}
                </div>
              </div>

              {/* F. Dataset History & Access Audit */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <h3 className="text-sm font-semibold text-emerald-400">F. Versioned Dataset History ({s10Datasets.length}) & Access Log ({s10AccessLogs.length})</h3>
                {s10Datasets.length === 0 ? (
                  <p className="text-xs text-slate-400">No dataset versions created yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-xs">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Version</th>
                          <th className="py-2 px-2">Mode</th>
                          <th className="py-2 px-2">Split</th>
                          <th className="py-2 px-2">Eligible</th>
                          <th className="py-2 px-2">Leakage</th>
                          <th className="py-2 px-2">Readiness</th>
                          <th className="py-2 px-2">Action</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s10Datasets.map((ds) => (
                          <tr key={ds.datasetVersion}>
                            <td className="py-2 px-2 font-mono">{ds.datasetVersion}</td>
                            <td className="py-2 px-2">{ds.constructionMode}</td>
                            <td className="py-2 px-2">{ds.splitStrategy}</td>
                            <td className="py-2 px-2">{ds.eligibleCount}</td>
                            <td className="py-2 px-2 font-mono">{ds.leakageStatus}</td>
                            <td className="py-2 px-2 font-mono">{ds.readinessStatus}</td>
                            <td className="py-2 px-2">
                              <button onClick={() => handleInspectDatasetVersion(ds.datasetVersion)} className="px-2 py-0.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">
                                Inspect Manifest
                              </button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 12: ADVANCED RESEARCH & EXPLAINABILITY CENTER (SPRINT 11) */}
          {activeTab === 'advanced-research' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <BrainCircuit className="w-5 h-5 text-emerald-400" />
                    Advanced Fraud Research, Feature Ablation & Explainability Center
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Strictly offline research & advisory analysis. Rule-based engine remains authoritative; live ML remains disabled.
                  </p>
                </div>
                <button
                  onClick={loadAdvancedResearchData}
                  disabled={s11Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s11Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Research
                </button>
              </div>

              {/* 1. Feature Group Analysis & Ablation */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <div className="flex items-center justify-between">
                    <h3 className="text-sm font-semibold text-emerald-400">Feature Group Analysis (v{s11FeatureGroups?.frameworkVersion || '2.0.0'})</h3>
                    <span className="text-xs font-mono text-slate-400">
                      {s11FeatureGroups?.totalFeatureCount ?? 0} features / {s11FeatureGroups?.groupCount ?? 0} groups
                    </span>
                  </div>
                  <div className="space-y-2 text-xs">
                    {(s11FeatureGroups?.groups || []).map((g) => (
                      <label key={g.name} className="flex items-start gap-2.5 p-2.5 rounded-lg bg-slate-900 border border-slate-800 cursor-pointer">
                        <input
                          type="checkbox"
                          checked={s11AblationForm.selectedGroups.includes(g.name)}
                          onChange={() => toggleS11Group(g.name)}
                          className="mt-0.5 accent-emerald-500"
                        />
                        <div className="flex-1">
                          <div className="font-mono font-semibold text-emerald-300">{g.name}</div>
                          <div className="text-slate-400">{g.description}</div>
                          <div className="text-[11px] text-slate-500 mt-1 font-mono">{(g.features || []).join(', ')}</div>
                        </div>
                      </label>
                    ))}
                  </div>
                </div>

                <form onSubmit={handleS11QueueAblation} className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <h3 className="text-sm font-semibold text-emerald-400">Queue Offline Feature Ablation</h3>
                  <div className="space-y-2 text-xs">
                    <div>
                      <label className="block text-slate-400 mb-1">Validated Dataset Version (must be READY & PASSED leakage)</label>
                      <input
                        type="text"
                        value={s11AblationForm.datasetVersion}
                        onChange={(e) => setS11AblationForm({ ...s11AblationForm, datasetVersion: e.target.value })}
                        placeholder="e.g. ds-s10-research-v1"
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      />
                    </div>
                    <div>
                      <label className="block text-slate-400 mb-1">Algorithm (Supervised or Unsupervised Baseline)</label>
                      <select
                        value={s11AblationForm.algorithm}
                        onChange={(e) => setS11AblationForm({ ...s11AblationForm, algorithm: e.target.value })}
                        className="w-full p-2 rounded bg-slate-900 border border-slate-700 text-white"
                      >
                        <option value="logistic_regression">Logistic Regression (Supervised)</option>
                        <option value="decision_tree">Decision Tree (Supervised)</option>
                        <option value="random_forest">Random Forest (Supervised)</option>
                        <option value="extra_trees">Extra Trees (Supervised)</option>
                        <option value="gradient_boosting">Gradient Boosting (Supervised)</option>
                        <option value="hist_gradient_boosting">HistGradientBoosting (Supervised)</option>
                        <option value="lightgbm">LightGBM (Supervised)</option>
                        <option value="isolation_forest">Isolation Forest (Unsupervised Baseline)</option>
                      </select>
                    </div>
                  </div>
                  <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium">
                    Queue Offline Ablation Experiment
                  </button>
                </form>
              </div>

              {/* 2. Model Comparison & Hypothetical Cost Scenario */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Model Comparison (Supervised vs Unsupervised Separated)</h3>
                  <div className="flex items-center gap-2 text-xs">
                    <span className="text-slate-400">Hypothetical Cost FP:</span>
                    <input type="number" value={s11CostFp} onChange={(e) => setS11CostFp(Number(e.target.value))} className="w-16 p-1 rounded bg-slate-900 border border-slate-700 text-white" />
                    <span className="text-slate-400">FN:</span>
                    <input type="number" value={s11CostFn} onChange={(e) => setS11CostFn(Number(e.target.value))} className="w-16 p-1 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                </div>
                {s11Comparison?.status === 'NO_EXPERIMENTS' ? (
                  <p className="text-xs text-slate-400">
                    No completed offline experiments exist yet. Honest empty state shown — no fabricated PR/ROC/calibration charts.
                  </p>
                ) : (
                  <div className="text-xs text-slate-300">
                    Supervised models: {s11Comparison?.supervisedModels?.length ?? 0} | Unsupervised baselines: {s11Comparison?.unsupervisedBaselines?.length ?? 0}
                  </div>
                )}
              </div>

              {/* 3. Explainability */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <h3 className="text-sm font-semibold text-emerald-400">Explainability & Interpretability</h3>
                <p className="text-xs text-slate-400">
                  {s11Explainability?.status === 'NO_ARTIFACTS'
                    ? 'No completed real-data model artifacts available for SHAP/permutation explainability.'
                    : `${(s11Explainability?.reports || []).length} explainability report(s) loaded.`}
                </p>
                <div className="text-xs text-amber-300 bg-amber-950/30 border border-amber-800/50 rounded-lg p-2.5 space-y-1">
                  {(s11Explainability?.limitations || ['Explanations are associative, NOT causal evidence.']).map((l, i) => (
                    <div key={i}>• {l}</div>
                  ))}
                </div>
              </div>

              {/* 4. Research History */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <h3 className="text-sm font-semibold text-emerald-400">Research History ({s11History.length})</h3>
                {s11History.length === 0 ? (
                  <p className="text-xs text-slate-400">No research experiments recorded yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full text-xs">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Experiment ID</th>
                          <th className="py-2 px-2">Dataset</th>
                          <th className="py-2 px-2">Schema</th>
                          <th className="py-2 px-2">Algorithm</th>
                          <th className="py-2 px-2">PR-AUC / ROC-AUC</th>
                          <th className="py-2 px-2">Checksum</th>
                          <th className="py-2 px-2">Status</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s11History.map((h) => (
                          <tr key={h.experimentId}>
                            <td className="py-2 px-2 font-mono">{h.experimentId}</td>
                            <td className="py-2 px-2 font-mono">{h.datasetVersion}</td>
                            <td className="py-2 px-2">{h.featureSchemaVersion}</td>
                            <td className="py-2 px-2 font-mono">{h.algorithm}</td>
                            <td className="py-2 px-2">{h.prAuc ?? 'N/A'} / {h.rocAuc ?? 'N/A'}</td>
                            <td className="py-2 px-2 font-mono text-slate-400">{h.artifactChecksum || 'PENDING'}</td>
                            <td className="py-2 px-2 font-mono">{h.status}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 13: RESEARCH VALIDATION & OPERATIONAL DECISION INTELLIGENCE (SPRINT 12) */}
          {activeTab === 'research-validation' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <ShieldAlert className="w-5 h-5 text-emerald-400" />
                    Research Validation, Statistical Confidence & Operational Decision Intelligence
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Offline research validation only. READY_FOR_SHADOW_REVIEW never activates ML or shadow mode.
                  </p>
                </div>
                <button
                  onClick={loadResearchValidationData}
                  disabled={s12Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s12Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Validation
                </button>
              </div>

              {s12Error && (
                <div className="p-3 rounded-lg bg-rose-950/60 border border-rose-800 text-rose-200 text-xs">{s12Error}</div>
              )}

              {/* 1. Dataset Statistical Readiness & 7. Research Decision Report */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2.5">
                  <div className="flex items-center justify-between">
                    <h3 className="text-sm font-semibold text-emerald-400">Dataset Statistical Readiness</h3>
                    <span className="text-xs px-2 py-0.5 rounded bg-emerald-950/60 border border-emerald-700 font-mono text-emerald-300">
                      {s12Sufficiency?.status || 'NO_DATA'}
                    </span>
                  </div>
                  <div className="grid grid-cols-3 gap-2 text-xs">
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Total</div><div className="font-bold">{s12Sufficiency?.totalSamples ?? 0}</div></div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Fraud (+)</div><div className="font-bold text-rose-400">{s12Sufficiency?.positiveSamples ?? 0}</div></div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Legit (-)</div><div className="font-bold text-emerald-400">{s12Sufficiency?.negativeSamples ?? 0}</div></div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Span Days</div><div className="font-semibold">{s12Sufficiency?.temporalSpanDays ?? 0}</div></div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Customers</div><div className="font-semibold">{s12Sufficiency?.distinctCustomers ?? 0}</div></div>
                    <div className="p-2 rounded bg-slate-900 border border-slate-800"><div className="text-slate-400">Leakage</div><div className="font-mono">{s12Sufficiency?.leakageStatus || 'N/A'}</div></div>
                  </div>
                  {(s12Sufficiency?.reasons || []).map((r, i) => (
                    <div key={i} className="text-xs text-amber-300">• {r}</div>
                  ))}
                </div>

                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2.5">
                  <div className="flex items-center justify-between">
                    <h3 className="text-sm font-semibold text-emerald-400">Research Decision Report</h3>
                    <span className="text-xs px-2 py-0.5 rounded bg-slate-900 border border-slate-700 font-mono text-white">
                      {s12DecisionReport?.overallResearchStatus || 'INSUFFICIENT_DATA'}
                    </span>
                  </div>
                  <div className="text-xs text-slate-300 space-y-1">
                    <div>Authorizes Shadow Mode: <span className="font-mono text-rose-400">{String(s12DecisionReport?.authorizesShadowMode ?? false)}</span></div>
                    <div>Live ML Active: <span className="font-mono text-rose-400">{String(s12DecisionReport?.liveMlActive ?? false)}</span></div>
                  </div>
                  {(s12DecisionReport?.limitations || []).map((l, i) => (
                    <div key={i} className="text-xs text-amber-300">• {l}</div>
                  ))}
                </div>
              </div>

              {/* 2. Statistical Confidence, 3. Robustness, 4. Operating Points, 6. Rule vs ML */}
              <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-4 gap-4 text-xs">
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h4 className="font-semibold text-emerald-400">Statistical Confidence</h4>
                  <div className="font-mono text-slate-300">Status: {s12Confidence?.status || 'INSUFFICIENT_DATA'}</div>
                  <div className="text-slate-400">{(s12Confidence?.limitations || [])[0] || 'Bootstrap CIs withheld until sufficiency passes.'}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h4 className="font-semibold text-emerald-400">Robustness & Stability</h4>
                  <div className="font-mono text-slate-300">Status: {s12Robustness?.status || 'INSUFFICIENT_RUNS'}</div>
                  <div className="text-slate-400">Stability Score: {s12Robustness?.stabilityScore != null ? `${s12Robustness.stabilityScore}/100` : 'WITHHELD'}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h4 className="font-semibold text-emerald-400">Operating Points</h4>
                  <div className="font-mono text-slate-300">Status: {s12OperatingPoints?.status || 'NO_EXPERIMENTS'}</div>
                  <div className="text-slate-400">Partition: {s12OperatingPoints?.optimizationPartition || 'VALIDATION_ONLY'}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h4 className="font-semibold text-emerald-400">Rule vs ML Research</h4>
                  <div className="font-mono text-slate-300">Status: {s12RuleVsMl?.status || 'REFUSED_INSUFFICIENT_GROUND_TRUTH'}</div>
                  <div className="text-slate-400">{s12RuleVsMl?.reason || s12RuleVsMl?.note}</div>
                </div>
              </div>

              {/* 5. Investigation Workload (HYPOTHETICAL RESEARCH ESTIMATES) */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Investigation Workload Estimator</h3>
                  <span className="text-[11px] px-2 py-0.5 rounded bg-amber-950/60 border border-amber-700 text-amber-300 font-mono">
                    HYPOTHETICAL RESEARCH ESTIMATES
                  </span>
                </div>
                <form onSubmit={handleS12WorkloadEstimate} className="grid grid-cols-2 md:grid-cols-6 gap-2 text-xs">
                  <div>
                    <label className="block text-slate-400 mb-1">Daily Tx</label>
                    <input type="number" value={s12WorkloadForm.dailyTxVolume} onChange={(e) => setS12WorkloadForm({ ...s12WorkloadForm, dailyTxVolume: Number(e.target.value) })} className="w-full p-1.5 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <div>
                    <label className="block text-slate-400 mb-1">Flagged Rate</label>
                    <input type="number" step="0.01" value={s12WorkloadForm.flaggedRate} onChange={(e) => setS12WorkloadForm({ ...s12WorkloadForm, flaggedRate: Number(e.target.value) })} className="w-full p-1.5 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <div>
                    <label className="block text-slate-400 mb-1">Assumed Precision</label>
                    <input type="number" step="0.01" value={s12WorkloadForm.precision} onChange={(e) => setS12WorkloadForm({ ...s12WorkloadForm, precision: Number(e.target.value) })} className="w-full p-1.5 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <div>
                    <label className="block text-slate-400 mb-1">Review Min</label>
                    <input type="number" value={s12WorkloadForm.avgReviewMinutes} onChange={(e) => setS12WorkloadForm({ ...s12WorkloadForm, avgReviewMinutes: Number(e.target.value) })} className="w-full p-1.5 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <div>
                    <label className="block text-slate-400 mb-1">Reviewers</label>
                    <input type="number" value={s12WorkloadForm.reviewersAvailable} onChange={(e) => setS12WorkloadForm({ ...s12WorkloadForm, reviewersAvailable: Number(e.target.value) })} className="w-full p-1.5 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <div className="flex items-end">
                    <button type="submit" className="w-full py-1.5 px-3 rounded bg-emerald-700 hover:bg-emerald-600 text-white font-medium">
                      Estimate
                    </button>
                  </div>
                </form>
                {s12Workload && (
                  <div className="grid grid-cols-2 md:grid-cols-4 gap-2 text-xs pt-2 border-t border-slate-800">
                    <div className="p-2 rounded bg-slate-900"><span className="text-slate-400">Daily Alerts:</span> <span className="font-bold">{s12Workload.projectedDailyAlerts}</span></div>
                    <div className="p-2 rounded bg-slate-900"><span className="text-slate-400">Alerts / 1k Tx:</span> <span className="font-bold">{s12Workload.alertsPer1kTx}</span></div>
                    <div className="p-2 rounded bg-slate-900"><span className="text-slate-400">Daily Review Hrs:</span> <span className="font-bold">{s12Workload.estimatedDailyReviewHours}h</span></div>
                    <div className="p-2 rounded bg-slate-900"><span className="text-slate-400">Staff Required:</span> <span className="font-bold">{s12Workload.estimatedReviewersRequired}</span></div>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 14: EXPERIMENT ORCHESTRATION & RESEARCH EVIDENCE (SPRINT 13) */}
          {activeTab === 'experiment-orchestration' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <TrendingUp className="w-5 h-5 text-emerald-400" />
                    Experiment Orchestration, Reproducibility & Research Evidence Center
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Bounded offline experiment batches, immutable artifact integrity, and PII-safe ZIP evidence bundles.
                  </p>
                </div>
                <button
                  onClick={loadOrchestrationData}
                  disabled={s13Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s13Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Orchestration
                </button>
              </div>

              {/* Experiment Configuration & Batch Launch */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4">
                <form onSubmit={handleS13SaveConfig} className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                  <h3 className="text-sm font-semibold text-emerald-400">Experiment Configuration</h3>
                  <div className="grid grid-cols-2 gap-2">
                    <input type="text" required placeholder="Experiment Name" value={s13CfgForm.experimentName} onChange={(e) => setS13CfgForm({ ...s13CfgForm, experimentName: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <input type="text" required placeholder="Dataset Version (READY)" value={s13CfgForm.datasetVersion} onChange={(e) => setS13CfgForm({ ...s13CfgForm, datasetVersion: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <select value={s13CfgForm.algorithm} onChange={(e) => setS13CfgForm({ ...s13CfgForm, algorithm: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white">
                      <option value="random_forest">random_forest</option>
                      <option value="logistic_regression">logistic_regression</option>
                      <option value="gradient_boosting">gradient_boosting</option>
                      <option value="lightgbm">lightgbm</option>
                      <option value="isolation_forest">isolation_forest</option>
                    </select>
                    <select value={s13CfgForm.evaluationStrategy} onChange={(e) => setS13CfgForm({ ...s13CfgForm, evaluationStrategy: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white">
                      <option value="GROUP_CHRONOLOGICAL">GROUP_CHRONOLOGICAL</option>
                      <option value="GROUP">GROUP</option>
                      <option value="CHRONOLOGICAL">CHRONOLOGICAL</option>
                      <option value="STRATIFIED">STRATIFIED</option>
                    </select>
                  </div>
                  <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white font-medium">
                    Validate & Save Configuration
                  </button>
                  <div className="pt-2 border-t border-slate-800 space-y-1">
                    {s13Configs.length === 0 ? (
                      <div className="text-slate-400">No validated configurations saved yet.</div>
                    ) : (
                      s13Configs.map((c) => (
                        <div key={c.configId} className="flex items-center justify-between p-2 rounded bg-slate-900 border border-slate-800">
                          <div>
                            <span className="font-mono text-emerald-300">{c.configId}</span> — {c.experimentName} ({c.algorithm})
                          </div>
                          <button type="button" onClick={() => handleS13LaunchBatch(c.configId)} className="px-2 py-0.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">
                            Queue Batch
                          </button>
                        </div>
                      ))
                    )}
                  </div>
                </form>

                {/* Research Evidence Bundle & Safe ZIP Export */}
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                  <h3 className="text-sm font-semibold text-emerald-400">Research Evidence Bundles & Safe Export</h3>
                  <form onSubmit={handleS13CreateBundle} className="flex gap-2">
                    <input type="text" placeholder="Dataset Version for Bundle" value={s13BundleDataset} onChange={(e) => setS13BundleDataset(e.target.value)} className="flex-1 p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <button type="submit" className="px-3 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white font-medium">
                      Build Bundle
                    </button>
                  </form>
                  {s13Bundles.length === 0 ? (
                    <div className="text-slate-400">No evidence bundles generated yet.</div>
                  ) : (
                    <div className="space-y-1.5">
                      {s13Bundles.map((b) => (
                        <div key={b.bundleId} className="flex items-center justify-between p-2 rounded bg-slate-900 border border-slate-800">
                          <div>
                            <div className="font-mono text-emerald-300">{b.bundleId} ({b.completenessStatus})</div>
                            <div className="text-slate-400 font-mono truncate max-w-xs">{b.bundleChecksum}</div>
                          </div>
                          <button onClick={() => handleS13ExportZip(b.bundleId)} className="px-2.5 py-1 rounded bg-emerald-800 hover:bg-emerald-700 text-white">
                            Export ZIP
                          </button>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              </div>

              {/* Batches & Run History */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <h3 className="text-sm font-semibold text-emerald-400">Batches ({s13Batches.length}) & Run History ({s13Runs.length})</h3>
                {s13Runs.length === 0 ? (
                  <p className="text-slate-400">No orchestrated runs yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Run ID</th>
                          <th className="py-2 px-2">Dataset</th>
                          <th className="py-2 px-2">Algorithm</th>
                          <th className="py-2 px-2">Status</th>
                          <th className="py-2 px-2">Reproducibility</th>
                          <th className="py-2 px-2">Retries</th>
                          <th className="py-2 px-2">Actions</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s13Runs.map((r) => (
                          <tr key={r.runId}>
                            <td className="py-2 px-2 font-mono">{r.runId}</td>
                            <td className="py-2 px-2 font-mono">{r.datasetVersion}</td>
                            <td className="py-2 px-2 font-mono">{r.algorithm}</td>
                            <td className="py-2 px-2 font-mono">{r.status}</td>
                            <td className="py-2 px-2 font-mono">{r.reproducibilityStatus}</td>
                            <td className="py-2 px-2">{r.retryCount}</td>
                            <td className="py-2 px-2 flex gap-1.5">
                              <button onClick={() => cancelOrchestrationRun(r.runId).then(loadOrchestrationData)} className="px-2 py-0.5 rounded bg-rose-900 hover:bg-rose-800 text-white">Cancel</button>
                              <button onClick={() => retryOrchestrationRun(r.runId).then(loadOrchestrationData).catch((e) => alert(e?.response?.data?.message || 'Cannot retry'))} className="px-2 py-0.5 rounded bg-slate-800 hover:bg-slate-700 text-white">Retry</button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>

              {/* Artifact Registry */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <h3 className="text-sm font-semibold text-emerald-400">Immutable Artifact Registry ({s13Artifacts.length})</h3>
                {s13Artifacts.length === 0 ? (
                  <p className="text-slate-400">No artifacts registered yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Artifact ID</th>
                          <th className="py-2 px-2">Run ID</th>
                          <th className="py-2 px-2">Type</th>
                          <th className="py-2 px-2">SHA-256</th>
                          <th className="py-2 px-2">Integrity</th>
                          <th className="py-2 px-2">Action</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s13Artifacts.map((a) => (
                          <tr key={a.artifactId}>
                            <td className="py-2 px-2 font-mono">{a.artifactId}</td>
                            <td className="py-2 px-2 font-mono">{a.runId}</td>
                            <td className="py-2 px-2">{a.artifactType}</td>
                            <td className="py-2 px-2 font-mono text-slate-400">{a.sha256Checksum?.slice(0, 16)}...</td>
                            <td className="py-2 px-2 font-mono">{a.integrityStatus}</td>
                            <td className="py-2 px-2">
                              <button onClick={() => verifyOrchestrationArtifact(a.artifactId).then(loadOrchestrationData)} className="px-2 py-0.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">Verify</button>
                            </td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 15: RESEARCH GOVERNANCE & QUALITY GATES (SPRINT 14) */}
          {activeTab === 'research-governance' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <CheckCircle2 className="w-5 h-5 text-emerald-400" />
                    Research Governance, Automated Quality Gates & Lineage
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Policy-driven offline research governance only. PASS_RESEARCH_POLICY never authorizes model deployment or live ML.
                  </p>
                </div>
                <button
                  onClick={() => loadResearchGovernanceData(s14DatasetInput.trim())}
                  disabled={s14Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s14Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Governance
                </button>
              </div>

              {/* Policy Management & Assessment Trigger */}
              <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 text-xs">
                <form onSubmit={handleS14CreatePolicy} className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <h3 className="text-sm font-semibold text-emerald-400">Policy Management ({s14Policies.length})</h3>
                  <div className="grid grid-cols-2 gap-2">
                    <input type="text" required placeholder="Policy Name" value={s14PolicyForm.policyName} onChange={(e) => setS14PolicyForm({ ...s14PolicyForm, policyName: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <input type="text" required placeholder="Version (e.g. 1.0.0)" value={s14PolicyForm.policyVersion} onChange={(e) => setS14PolicyForm({ ...s14PolicyForm, policyVersion: e.target.value })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <input type="number" placeholder="Min Samples" value={s14PolicyForm.minSamples} onChange={(e) => setS14PolicyForm({ ...s14PolicyForm, minSamples: Number(e.target.value) })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <input type="number" placeholder="Min Positives" value={s14PolicyForm.minPositiveSamples} onChange={(e) => setS14PolicyForm({ ...s14PolicyForm, minPositiveSamples: Number(e.target.value) })} className="p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                  </div>
                  <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white font-medium">
                    Save Versioned Policy
                  </button>
                </form>

                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3">
                  <h3 className="text-sm font-semibold text-emerald-400">Run Quality-Gate Assessment</h3>
                  <form onSubmit={handleS14Assess} className="flex gap-2">
                    <input type="text" required placeholder="Dataset Version" value={s14DatasetInput} onChange={(e) => setS14DatasetInput(e.target.value)} className="flex-1 p-2 rounded bg-slate-900 border border-slate-700 text-white" />
                    <button type="submit" className="px-4 py-2 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white font-medium">
                      Assess
                    </button>
                  </form>
                  {s14LatestAsm && (
                    <div className="p-3 rounded-lg bg-slate-900 border border-slate-800 space-y-1">
                      <div className="flex items-center justify-between">
                        <span className="font-mono text-emerald-300">{s14LatestAsm.assessmentId}</span>
                        <span className="px-2 py-0.5 rounded bg-emerald-950/60 border border-emerald-700 font-mono">{s14LatestAsm.decisionStatus}</span>
                      </div>
                      <div className="text-slate-400">
                        Evidence Quality Indicator: {s14LatestAsm.researchQualityScore != null ? `${s14LatestAsm.researchQualityScore}/100` : 'UNSCORED'} | Live ML Authorized: false
                      </div>
                    </div>
                  )}
                </div>
              </div>

              {/* Quality Gates Table */}
              {s14LatestAsm?.checks?.length > 0 && (
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                  <h3 className="text-sm font-semibold text-emerald-400">Quality Gates ({s14LatestAsm.checks.length})</h3>
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">ID</th>
                          <th className="py-2 px-2">Check</th>
                          <th className="py-2 px-2">Category</th>
                          <th className="py-2 px-2">Status</th>
                          <th className="py-2 px-2">Severity</th>
                          <th className="py-2 px-2">Explanation</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s14LatestAsm.checks.map((c) => (
                          <tr key={c.checkId}>
                            <td className="py-2 px-2 font-mono">{c.checkId}</td>
                            <td className="py-2 px-2">{c.checkName}</td>
                            <td className="py-2 px-2">{c.category}</td>
                            <td className="py-2 px-2 font-mono">{c.status}</td>
                            <td className="py-2 px-2 font-mono">{c.severity}</td>
                            <td className="py-2 px-2 text-slate-300">{c.explanation}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                </div>
              )}

              {/* Lineage, Reproducibility & Remediation */}
              <div className="grid grid-cols-1 lg:grid-cols-3 gap-4 text-xs">
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Research Lineage</h3>
                  {!s14Lineage ? (
                    <p className="text-slate-400">Assess a dataset version to inspect lineage nodes and missing links.</p>
                  ) : (
                    <div className="space-y-1">
                      <div>Complete: <span className="font-mono">{String(s14Lineage.complete)}</span></div>
                      {(s14Lineage.nodes || []).map((n) => (
                        <div key={n.type} className="font-mono text-slate-300">{n.type}: {n.id || 'MISSING'}</div>
                      ))}
                    </div>
                  )}
                </div>

                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Reproducibility</h3>
                  {!s14Repro ? (
                    <p className="text-slate-400">Assess a dataset version to inspect reproducibility evidence completeness.</p>
                  ) : (
                    <div className="space-y-1">
                      <div className="font-mono">{s14Repro.verificationStatus}</div>
                      <div className="text-slate-400">Missing: {(s14Repro.missingEvidence || []).join(', ') || 'None'}</div>
                    </div>
                  )}
                </div>

                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Remediation Recommendations</h3>
                  {(s14Remediation?.recommendations || []).length === 0 ? (
                    <p className="text-slate-400">No remediation items reported.</p>
                  ) : (
                    <ul className="space-y-1 text-amber-300">
                      {s14Remediation.recommendations.map((r, i) => <li key={i}>• {r}</li>)}
                    </ul>
                  )}
                </div>
              </div>

              {/* Assessment History */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <h3 className="text-sm font-semibold text-emerald-400">Assessment History ({s14Assessments.length})</h3>
                {s14Assessments.length === 0 ? (
                  <p className="text-slate-400">No governance assessments recorded yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Assessment ID</th>
                          <th className="py-2 px-2">Dataset</th>
                          <th className="py-2 px-2">Policy</th>
                          <th className="py-2 px-2">Decision</th>
                          <th className="py-2 px-2">Indicator</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s14Assessments.map((a) => (
                          <tr key={a.assessmentId}>
                            <td className="py-2 px-2 font-mono">{a.assessmentId}</td>
                            <td className="py-2 px-2 font-mono">{a.datasetVersion}</td>
                            <td className="py-2 px-2">v{a.policyVersion}</td>
                            <td className="py-2 px-2 font-mono">{a.decisionStatus}</td>
                            <td className="py-2 px-2">{a.researchQualityScore != null ? `${a.researchQualityScore}/100` : 'UNSCORED'}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 16: RESEARCH ANALYTICS & GOVERNANCE INSIGHTS (SPRINT 15) */}
          {activeTab === 'research-analytics' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <PieChart className="w-5 h-5 text-emerald-400" />
                    Fraud Research Analytics, Governance Insights & Activity Timeline
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Observed historical aggregations only. Live ML remains inactive and rule-based engine remains authoritative.
                  </p>
                </div>
                <button
                  onClick={() => loadResearchAnalyticsData(s15CategoryFilter)}
                  disabled={s15Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s15Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Analytics
                </button>
              </div>

              {s15Error && (
                <div className="p-3 rounded-lg bg-rose-950/60 border border-rose-800 text-rose-200 text-xs">{s15Error}</div>
              )}

              {/* Overview Cards */}
              {s15Overview && (
                <div className="grid grid-cols-2 md:grid-cols-4 lg:grid-cols-5 gap-3 text-xs">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Datasets</div><div className="text-xl font-bold text-emerald-400">{s15Overview.totalDatasets ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Trusted Labels</div><div className="text-xl font-bold">{s15Overview.totalTrustedLabels ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Experiments & Runs</div><div className="text-xl font-bold">{s15Overview.totalExperimentsAndRuns ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Governance Assessments</div><div className="text-xl font-bold">{s15Overview.totalGovernanceAssessments ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Open Mon. Alerts</div><div className="text-xl font-bold text-amber-400">{s15Overview.openMonitoringAlerts ?? 0}</div></div>
                </div>
              )}

              {/* 6 Domain Intelligence Panels */}
              <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4 text-xs">
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">A. Dataset Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Datasets?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">Versions: {s15Datasets?.totalDatasetVersions ?? 0} | Eligible Rows: {s15Datasets?.totalEligibleRows ?? 0}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">B. Experiment Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Experiments?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">Total: {s15Experiments?.totalExperiments ?? 0} | Completion: {s15Experiments?.completionRatePct != null ? `${s15Experiments.completionRatePct}%` : 'N/A'}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">C. Model Research Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Models?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">Total Models: {s15Models?.totalModels ?? 0} | Research Approved: {s15Models?.approvedResearchModelsCount ?? 0}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">D. Reproducibility Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Repro?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">Runs: {s15Repro?.totalRunsTracked ?? 0} | Artifacts: {s15Repro?.totalArtifacts ?? 0} | Bundles: {s15Repro?.totalEvidenceBundles ?? 0}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">E. Governance Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Governance?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">PASS: {s15Governance?.passCount ?? 0} | BLOCKED: {s15Governance?.blockedCount ?? 0} | INCOMPLETE: {s15Governance?.incompleteCount ?? 0}</div>
                </div>
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-1.5">
                  <h3 className="text-sm font-semibold text-emerald-400">F. Monitoring Intelligence</h3>
                  <div className="font-mono text-slate-300">Status: {s15Monitoring?.status || 'NO_DATA'}</div>
                  <div className="text-slate-400">Snapshots: {s15Monitoring?.monitoringSnapshotCount ?? 0} | Alerts: {s15Monitoring?.monitoringAlertCount ?? 0}</div>
                </div>
              </div>

              {/* Research Trends (OBSERVED DATA) */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                <div className="flex items-center justify-between">
                  <h3 className="text-sm font-semibold text-emerald-400">Observed Historical Trends</h3>
                  <span className="font-mono text-slate-400">{s15Trends?.dataClassification || 'OBSERVED_HISTORICAL_DATA'}</span>
                </div>
                <p className="text-slate-400">{s15Trends?.interpretationNote}</p>
                {s15Trends?.status === 'NO_DATA' && (
                  <div className="text-slate-500">No historical research records available for trend aggregation yet.</div>
                )}
              </div>

              {/* Activity Timeline */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Research Activity Timeline ({s15Activity.length})</h3>
                  <select
                    value={s15CategoryFilter}
                    onChange={(e) => { setS15CategoryFilter(e.target.value); loadResearchAnalyticsData(e.target.value) }}
                    className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white"
                  >
                    <option value="">All Categories</option>
                    <option value="DATASET">DATASET</option>
                    <option value="EXPERIMENT">EXPERIMENT</option>
                    <option value="GOVERNANCE">GOVERNANCE</option>
                    <option value="EVIDENCE">EVIDENCE</option>
                    <option value="MONITORING">MONITORING</option>
                    <option value="AUDIT">AUDIT</option>
                  </select>
                </div>
                {s15Activity.length === 0 ? (
                  <p className="text-slate-400">No research activity events recorded yet.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Category</th>
                          <th className="py-2 px-2">Event</th>
                          <th className="py-2 px-2">Entity Ref</th>
                          <th className="py-2 px-2">Actor Hash</th>
                          <th className="py-2 px-2">Timestamp</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s15Activity.map((ev, i) => (
                          <tr key={i}>
                            <td className="py-2 px-2 font-mono text-emerald-300">{ev.category}</td>
                            <td className="py-2 px-2 font-mono">{ev.eventType}</td>
                            <td className="py-2 px-2 font-mono">{ev.entityRef}</td>
                            <td className="py-2 px-2 font-mono text-slate-400">{ev.actorRef}</td>
                            <td className="py-2 px-2 text-slate-400">{ev.timestamp}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 17: AUTOMATED RESEARCH INSIGHTS ENGINE (SPRINT 16) */}
          {activeTab === 'research-insights' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <AlertTriangle className="w-5 h-5 text-emerald-400" />
                    Automated Research Insights & Decision Support Engine
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Deterministic rule-based insights separating OBSERVED FACTS from SYSTEM INTERPRETATION. Live ML remains inactive.
                  </p>
                </div>
                <div className="flex gap-2">
                  <button
                    onClick={handleS16Generate}
                    disabled={s16Loading}
                    className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                  >
                    {s16Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Play className="w-3.5 h-3.5" />}
                    Run Insight Engine
                  </button>
                </div>
              </div>

              {/* Overview Cards */}
              {s16Overview && (
                <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Active Insights</div><div className="text-xl font-bold text-emerald-400">{s16Overview.activeInsights ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Critical (P0)</div><div className="text-xl font-bold text-rose-400">{s16Overview.criticalActiveInsights ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">High Priority</div><div className="text-xl font-bold text-amber-400">{s16Overview.highActiveInsights ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Acknowledged</div><div className="text-xl font-bold">{s16Overview.acknowledgedInsights ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Resolved</div><div className="text-xl font-bold">{s16Overview.resolvedInsights ?? 0}</div></div>
                </div>
              )}

              {/* Filters & Insights Table */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <div className="flex flex-wrap gap-2">
                  <input
                    type="text"
                    placeholder="Search insights..."
                    value={s16Filters.search}
                    onChange={(e) => setS16Filters({ ...s16Filters, search: e.target.value })}
                    className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white"
                  />
                  <select value={s16Filters.category} onChange={(e) => setS16Filters({ ...s16Filters, category: e.target.value })} className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white">
                    <option value="">All Categories</option>
                    <option value="DATASET">DATASET</option>
                    <option value="EXPERIMENT">EXPERIMENT</option>
                    <option value="MODEL">MODEL</option>
                    <option value="GOVERNANCE">GOVERNANCE</option>
                    <option value="MONITORING">MONITORING</option>
                    <option value="REPRODUCIBILITY">REPRODUCIBILITY</option>
                  </select>
                  <select value={s16Filters.severity} onChange={(e) => setS16Filters({ ...s16Filters, severity: e.target.value })} className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white">
                    <option value="">All Severities</option>
                    <option value="CRITICAL">CRITICAL</option>
                    <option value="HIGH">HIGH</option>
                    <option value="MEDIUM">MEDIUM</option>
                    <option value="LOW">LOW</option>
                  </select>
                  <select value={s16Filters.status} onChange={(e) => setS16Filters({ ...s16Filters, status: e.target.value })} className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white">
                    <option value="">All Statuses</option>
                    <option value="ACTIVE">ACTIVE</option>
                    <option value="ACKNOWLEDGED">ACKNOWLEDGED</option>
                    <option value="RESOLVED">RESOLVED</option>
                    <option value="DISMISSED">DISMISSED</option>
                  </select>
                  <button onClick={() => loadResearchInsightsData(s16Filters)} className="px-3 py-1.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">Apply</button>
                </div>

                {s16Insights.length === 0 ? (
                  <p className="text-slate-400">No research insights recorded yet. Click "Run Insight Engine" to evaluate existing research records.</p>
                ) : (
                  <div className="space-y-2">
                    {s16Insights.map((ins) => (
                      <div key={ins.insightId} className="p-3 rounded-lg bg-slate-900 border border-slate-800 space-y-1.5">
                        <div className="flex flex-wrap items-center justify-between gap-2">
                          <div className="font-semibold text-white">
                            <span className="font-mono text-emerald-400 mr-2">[{ins.priority} / {ins.severity}]</span>
                            {ins.title}
                          </div>
                          <div className="flex items-center gap-2">
                            <span className="font-mono px-2 py-0.5 rounded bg-black border border-slate-700">{ins.status}</span>
                            <span className="text-slate-400">Hits: {ins.occurrenceCount}</span>
                          </div>
                        </div>
                        <div className="text-slate-300"><span className="text-emerald-400 font-semibold">Observed Facts:</span> {ins.observedFacts}</div>
                        <div className="text-slate-400"><span className="text-amber-300 font-semibold">System Interpretation:</span> {ins.systemInterpretation}</div>
                        <div className="text-slate-300"><span className="text-sky-300 font-semibold">Recommended Action:</span> {ins.recommendedAction}</div>
                        {!['RESOLVED', 'DISMISSED'].includes(ins.status) && (
                          <div className="flex gap-2 pt-1">
                            <button onClick={() => handleS16Lifecycle(ins.insightId, 'acknowledge')} className="px-2 py-0.5 rounded bg-slate-800 hover:bg-slate-700 text-white">Acknowledge</button>
                            <button onClick={() => handleS16Lifecycle(ins.insightId, 'resolve')} className="px-2 py-0.5 rounded bg-emerald-800 hover:bg-emerald-700 text-white">Resolve</button>
                            <button onClick={() => handleS16Lifecycle(ins.insightId, 'dismiss')} className="px-2 py-0.5 rounded bg-rose-900 hover:bg-rose-800 text-white">Dismiss</button>
                          </div>
                        )}
                      </div>
                    ))}
                  </div>
                )}
              </div>

              {/* Rule Catalog */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                <h3 className="text-sm font-semibold text-emerald-400">Insight Rule Catalog ({s16Rules.length})</h3>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
                  {s16Rules.map((r) => (
                    <div key={r.ruleId} className="p-2.5 rounded bg-slate-900 border border-slate-800">
                      <div className="font-mono text-emerald-300">{r.ruleId} ({r.category} / {r.severity}) — v{r.ruleVersion}</div>
                      <div className="font-semibold text-white">{r.ruleName}</div>
                      <div className="text-slate-400">{r.recommendedAction}</div>
                    </div>
                  ))}
                </div>
              </div>
            </div>
          )}

          {/* TAB 18: RESEARCH PLATFORM HEALTH (SPRINT 17) */}
          {activeTab === 'platform-health' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <Cpu className="w-5 h-5 text-emerald-400" />
                    Research Platform Health, Integrity & Performance Engineering
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Read-only integrity validation, SQL-optimized analytics, V48 indexes & lightweight performance observability.
                  </p>
                </div>
                <div className="flex gap-2">
                  <button
                    onClick={handleS17RunIntegrity}
                    disabled={s17Loading}
                    className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                  >
                    {s17Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <Play className="w-3.5 h-3.5" />}
                    Run Read-Only Integrity Check
                  </button>
                  <button
                    onClick={handleS17ExportFindings}
                    className="px-3 py-1.5 rounded-lg bg-slate-800 hover:bg-slate-700 text-white text-xs font-medium flex items-center gap-1.5"
                  >
                    <Download className="w-3.5 h-3.5" />
                    Export Findings
                  </button>
                </div>
              </div>

              {/* 6. Platform Status & 1. Health Overview */}
              {s17Overview && (
                <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 text-xs">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                    <h3 className="text-sm font-semibold text-emerald-400">Platform Status (Verified Backend Config)</h3>
                    <div className="grid grid-cols-2 gap-2 font-mono">
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Fraud Rule Engine: <span className="text-emerald-400">{s17Overview.platformStatus?.fraudRuleEngine}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">ML Scoring: <span className="text-rose-400">{s17Overview.platformStatus?.mlScoring}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Offline Research: <span className="text-emerald-400">{s17Overview.platformStatus?.offlineMlResearch}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Live ML: <span className="text-rose-400">{s17Overview.platformStatus?.liveMl}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Shadow ML: <span className="text-rose-400">{s17Overview.platformStatus?.shadowMl}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Canary / Hybrid: <span className="text-rose-400">{s17Overview.platformStatus?.canaryMl} / {s17Overview.platformStatus?.hybridMl}</span></div>
                    </div>
                  </div>

                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                    <h3 className="text-sm font-semibold text-emerald-400">Performance Audit & Optimizations</h3>
                    <ul className="space-y-1 text-slate-300">
                      {(s17Overview.auditOptimizations || []).map((o, i) => <li key={i}>• {o}</li>)}
                    </ul>
                  </div>
                </div>
              )}

              {/* 2. Performance Overview */}
              {s17Overview?.performanceSummary && (
                <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                  <h3 className="text-sm font-semibold text-emerald-400">Performance Observability ({s17Overview.performanceSummary.totalRecordedMetrics} measurements)</h3>
                  {(s17Overview.performanceSummary.operations || []).length === 0 ? (
                    <p className="text-slate-400">No recorded operation timings yet. Run an integrity check or insight evaluation to collect actual timings.</p>
                  ) : (
                    <div className="grid grid-cols-1 md:grid-cols-3 gap-2">
                      {s17Overview.performanceSummary.operations.map((op) => (
                        <div key={op.operationName} className="p-2.5 rounded bg-slate-900 border border-slate-800 font-mono">
                          <div className="text-emerald-300">{op.operationName}</div>
                          <div className="text-slate-300">Runs: {op.count} | Avg: {op.avgDurationMs}ms | Max: {op.maxDurationMs}ms</div>
                        </div>
                      ))}
                    </div>
                  )}
                </div>
              )}

              {/* 3. Integrity Findings & 4. Run History */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-emerald-400">
                    Read-Only Integrity Findings ({s17Findings.length}) | Validation Runs ({s17Runs.length})
                  </h3>
                  <select
                    value={s17SeverityFilter}
                    onChange={(e) => { setS17SeverityFilter(e.target.value); loadPlatformHealthData(e.target.value) }}
                    className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white"
                  >
                    <option value="">All Severities</option>
                    <option value="CRITICAL">CRITICAL</option>
                    <option value="HIGH">HIGH</option>
                    <option value="MEDIUM">MEDIUM</option>
                    <option value="LOW">LOW</option>
                  </select>
                </div>

                {s17Findings.length === 0 ? (
                  <p className="text-slate-400">No integrity findings recorded for the selected filter.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Finding</th>
                          <th className="py-2 px-2">Severity</th>
                          <th className="py-2 px-2">Category</th>
                          <th className="py-2 px-2">Entity</th>
                          <th className="py-2 px-2">Observed Issue</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s17Findings.map((f) => (
                          <tr key={f.findingId}>
                            <td className="py-2 px-2 font-mono">{f.findingId}</td>
                            <td className="py-2 px-2 font-mono">{f.severity}</td>
                            <td className="py-2 px-2">{f.category}</td>
                            <td className="py-2 px-2 font-mono">{f.entityType}:{f.entityRef}</td>
                            <td className="py-2 px-2 text-slate-300">{f.observedIssue}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 19: RESEARCH SECURITY CENTER (SPRINT 18) */}
          {activeTab === 'security-center' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-emerald-800/70 p-4 flex flex-wrap items-center justify-between gap-3">
                <div>
                  <h2 className="text-lg font-bold flex items-center gap-2 text-white">
                    <ShieldCheck className="w-5 h-5 text-emerald-400" />
                    Research Security Center, Threat Hardening & Auditability
                  </h2>
                  <p className="text-xs text-slate-300 mt-0.5">
                    Server-side ADMIN authorization, HTTP security headers, CSV injection sanitization & fixed-window rate limiting.
                  </p>
                </div>
                <button
                  onClick={() => loadSecurityCenterData(s18CategoryFilter)}
                  disabled={s18Loading}
                  className="px-3 py-1.5 rounded-lg bg-emerald-700 hover:bg-emerald-600 text-white text-xs font-medium flex items-center gap-1.5 disabled:opacity-50"
                >
                  {s18Loading ? <Loader2 className="w-3.5 h-3.5 animate-spin" /> : <RefreshCw className="w-3.5 h-3.5" />}
                  Refresh Security
                </button>
              </div>

              {/* Section 1 & 2: Security Overview & Event Counts */}
              {s18Overview && (
                <div className="grid grid-cols-2 md:grid-cols-5 gap-3 text-xs">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Total Security Events</div><div className="text-xl font-bold text-emerald-400">{s18Overview.totalSecurityEvents ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Access Denied</div><div className="text-xl font-bold text-rose-400">{s18Overview.accessDeniedCount ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Export Events</div><div className="text-xl font-bold">{s18Overview.exportEventsCount ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Validation Failures</div><div className="text-xl font-bold text-amber-400">{s18Overview.validationFailuresCount ?? 0}</div></div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-3"><div className="text-slate-400">Rate Limit Hits</div><div className="text-xl font-bold">{s18Overview.rateLimitEventsCount ?? 0}</div></div>
                </div>
              )}

              {/* Section 5 & 7: API Security Controls & ML Safety Status */}
              {s18Overview && (
                <div className="grid grid-cols-1 lg:grid-cols-2 gap-4 text-xs">
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                    <h3 className="text-sm font-semibold text-emerald-400">API Security Controls (Verified Backend)</h3>
                    <div className="space-y-1 font-mono text-slate-300">
                      <div>ADMIN Authorization: {s18Overview.controlsStatus?.adminAuthorization}</div>
                      <div>Security Headers: {s18Overview.controlsStatus?.securityHeaders}</div>
                      <div>Export Protection: {s18Overview.controlsStatus?.exportProtection}</div>
                      <div>Input Validation: {s18Overview.controlsStatus?.inputValidation}</div>
                      <div>Rate Limiting: {s18Overview.controlsStatus?.rateLimiting}</div>
                    </div>
                  </div>
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2">
                    <h3 className="text-sm font-semibold text-emerald-400">ML Safety Status</h3>
                    <div className="grid grid-cols-2 gap-2 font-mono">
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Fraud Rule Engine: <span className="text-emerald-400">{s18Overview.mlSafetyStatus?.fraudRuleEngine}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">ML Scoring: <span className="text-rose-400">{s18Overview.mlSafetyStatus?.mlScoring}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Live ML: <span className="text-rose-400">{s18Overview.mlSafetyStatus?.liveMl}</span></div>
                      <div className="p-2 rounded bg-slate-900 border border-slate-800">Shadow / Canary / Hybrid: <span className="text-rose-400">{s18Overview.mlSafetyStatus?.shadowMl}</span></div>
                    </div>
                  </div>
                </div>
              )}

              {/* Section 4: Security Audit Findings */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                <h3 className="text-sm font-semibold text-emerald-400">Security Audit Findings ({s18AuditFindings.length})</h3>
                <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
                  {s18AuditFindings.map((f) => (
                    <div key={f.findingId} className="p-2.5 rounded bg-slate-900 border border-slate-800 space-y-1">
                      <div className="font-mono text-emerald-300">{f.findingId} [{f.riskLevel} / {f.status}]</div>
                      <div className="text-slate-200">{f.description}</div>
                      <div className="text-slate-400">{f.recommendedAction}</div>
                    </div>
                  ))}
                </div>
              </div>

              {/* Section 3 & 6: Security Events & Timeline */}
              <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                <div className="flex flex-wrap items-center justify-between gap-2">
                  <h3 className="text-sm font-semibold text-emerald-400">Security Events & Activity ({s18Events.length})</h3>
                  <select
                    value={s18CategoryFilter}
                    onChange={(e) => { setS18CategoryFilter(e.target.value); loadSecurityCenterData(e.target.value) }}
                    className="p-1.5 rounded bg-slate-900 border border-slate-700 text-white"
                  >
                    <option value="">All Categories</option>
                    <option value="ACCESS_DENIED">ACCESS_DENIED</option>
                    <option value="EXPORT_COMPLETED">EXPORT_COMPLETED</option>
                    <option value="RATE_LIMIT_EXCEEDED">RATE_LIMIT_EXCEEDED</option>
                    <option value="ADMIN_OPERATION">ADMIN_OPERATION</option>
                  </select>
                </div>
                {s18Events.length === 0 ? (
                  <p className="text-slate-400">No security events recorded yet for this filter.</p>
                ) : (
                  <div className="overflow-x-auto">
                    <table className="w-full">
                      <thead>
                        <tr className="border-b border-slate-800 text-slate-400 text-left">
                          <th className="py-2 px-2">Event ID</th>
                          <th className="py-2 px-2">Category</th>
                          <th className="py-2 px-2">Operation</th>
                          <th className="py-2 px-2">Outcome</th>
                          <th className="py-2 px-2">Actor Hash</th>
                          <th className="py-2 px-2">Timestamp</th>
                        </tr>
                      </thead>
                      <tbody className="divide-y divide-slate-800">
                        {s18Events.map((ev) => (
                          <tr key={ev.eventId}>
                            <td className="py-2 px-2 font-mono">{ev.eventId}</td>
                            <td className="py-2 px-2 font-mono text-emerald-300">{ev.category}</td>
                            <td className="py-2 px-2 font-mono">{ev.operation}</td>
                            <td className="py-2 px-2 font-mono">{ev.outcome}</td>
                            <td className="py-2 px-2 font-mono text-slate-400">{ev.actorRef}</td>
                            <td className="py-2 px-2 text-slate-400">{ev.createdAt}</td>
                          </tr>
                        ))}
                      </tbody>
                    </table>
                  </div>
                )}
              </div>
            </div>
          )}

          {/* TAB 20: RESEARCH OPERATIONS & RECOVERY CENTER (SPRINT 19) */}
          {activeTab === 'operations-recovery' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-slate-800 p-5">
                <div className="flex items-center justify-between flex-wrap gap-3">
                  <div>
                    <h2 className="text-lg font-bold text-emerald-400">Research Operations &amp; Recovery Center</h2>
                    <p className="text-xs text-slate-400 mt-1">
                      Operational readiness, experiment recovery, artifact integrity, backup validation &amp; resilience — Sprint 19
                    </p>
                  </div>
                  <div className="flex gap-2">
                    <button
                      onClick={loadOperationsRecoveryData}
                      disabled={s19Loading}
                      className="flex items-center gap-1.5 px-3 py-1.5 text-xs rounded-lg bg-emerald-900/40 border border-emerald-700 text-emerald-300 hover:bg-emerald-800/40"
                    >
                      <RefreshCw className={`w-3 h-3 ${s19Loading ? 'animate-spin' : ''}`} />
                      Refresh
                    </button>
                  </div>
                </div>
                {s19ActionMsg && (
                  <div className="mt-3 p-2.5 rounded-lg bg-emerald-950/40 border border-emerald-800 text-emerald-300 text-xs">
                    {s19ActionMsg}
                  </div>
                )}
              </div>

              {s19Loading ? (
                <div className="flex items-center gap-2 text-slate-400 text-sm p-4">
                  <Loader2 className="w-4 h-4 animate-spin" />
                  Loading operational data…
                </div>
              ) : (
                <>
                  {/* Section 1 — Operational Overview */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§1 — Operational Overview</h3>
                    {s19Readiness && (
                      <div className="grid grid-cols-1 md:grid-cols-3 gap-3">
                        <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                          <div className="text-slate-400 mb-1">Application</div>
                          <div className={`font-bold ${s19Readiness.applicationHealth?.status === 'UP' ? 'text-emerald-400' : 'text-rose-400'}`}>
                            {s19Readiness.applicationHealth?.status || 'UNKNOWN'}
                          </div>
                          <div className="text-slate-500 mt-1">Java {s19Readiness.applicationHealth?.javaVersion}</div>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                          <div className="text-slate-400 mb-1">Database</div>
                          <div className={`font-bold ${s19Readiness.databaseHealth?.status === 'CONNECTED' ? 'text-emerald-400' : 'text-rose-400'}`}>
                            {s19Readiness.databaseHealth?.status || 'UNKNOWN'}
                          </div>
                          {s19Readiness.databaseHealth?.appliedMigrations !== undefined && (
                            <div className="text-slate-500 mt-1">{s19Readiness.databaseHealth.appliedMigrations} migrations applied</div>
                          )}
                        </div>
                        <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                          <div className="text-slate-400 mb-1">Research Subsystem</div>
                          <div className={`font-bold ${s19Readiness.researchSubsystem?.status === 'AVAILABLE' ? 'text-emerald-400' : 'text-amber-400'}`}>
                            {s19Readiness.researchSubsystem?.status || 'UNKNOWN'}
                          </div>
                          <div className="text-slate-500 mt-1">{s19Readiness.researchSubsystem?.totalExperimentRuns} runs | {s19Readiness.researchSubsystem?.activeRuns} active</div>
                        </div>
                        <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                          <div className="text-slate-400 mb-1">Artifact Storage</div>
                          <div className={`font-bold ${s19Readiness.artifactStorage?.status === 'ACCESSIBLE' ? 'text-emerald-400' : 'text-amber-400'}`}>
                            {s19Readiness.artifactStorage?.status || 'UNKNOWN'}
                          </div>
                          {s19Readiness.artifactStorage?.note && (
                            <div className="text-slate-500 mt-1 text-xs leading-tight">{s19Readiness.artifactStorage.note.substring(0, 60)}…</div>
                          )}
                        </div>
                        <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                          <div className="text-slate-400 mb-1">Orchestration</div>
                          <div className={`font-bold ${s19Readiness.orchestrationHealth?.status === 'AVAILABLE' ? 'text-emerald-400' : 'text-amber-400'}`}>
                            {s19Readiness.orchestrationHealth?.status || 'UNKNOWN'}
                          </div>
                          <div className="text-slate-500 mt-1">{s19Readiness.orchestrationHealth?.pendingRecoveries} pending recoveries</div>
                        </div>
                        {s19Overview && (
                          <div className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                            <div className="text-slate-400 mb-1">Open Recommendations</div>
                            <div className="font-bold text-amber-400">{s19Overview.openRecommendations?.total || 0}</div>
                            <div className="text-slate-500 mt-1">Critical: {s19Overview.openRecommendations?.critical || 0} | High: {s19Overview.openRecommendations?.high || 0}</div>
                          </div>
                        )}
                      </div>
                    )}
                  </div>

                  {/* Section 2 — Experiment Recovery */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <div className="flex items-center justify-between flex-wrap gap-2">
                      <h3 className="text-sm font-semibold text-emerald-400">§2 — Experiment Recovery</h3>
                      <button
                        onClick={handleDetectStaleExperiments}
                        disabled={s19ActionLoading}
                        className="flex items-center gap-1.5 px-3 py-1.5 text-xs rounded-lg bg-amber-900/30 border border-amber-700 text-amber-300 hover:bg-amber-800/30"
                      >
                        {s19ActionLoading ? <Loader2 className="w-3 h-3 animate-spin" /> : <Activity className="w-3 h-3" />}
                        Detect Stale Experiments
                      </button>
                    </div>
                    {s19Overview && (
                      <div className="grid grid-cols-2 md:grid-cols-4 gap-2">
                        {[
                          { label: 'Running', val: s19Overview.experimentSummary?.running, color: 'text-blue-400' },
                          { label: 'Interrupted', val: s19Overview.experimentSummary?.interrupted, color: 'text-amber-400' },
                          { label: 'Failed', val: s19Overview.experimentSummary?.failed, color: 'text-rose-400' },
                          { label: 'Recovery Records', val: s19Overview.recoverySummary?.totalRecoveryRecords, color: 'text-emerald-400' },
                        ].map(({ label, val, color }) => (
                          <div key={label} className="p-2.5 rounded bg-slate-900 border border-slate-800 text-center">
                            <div className="text-slate-400">{label}</div>
                            <div className={`text-lg font-bold ${color}`}>{val ?? '—'}</div>
                          </div>
                        ))}
                      </div>
                    )}
                    {s19RecoveryRecords.length === 0 ? (
                      <p className="text-slate-400">No recovery records yet. Run stale detection to identify and mark interrupted experiments.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full">
                          <thead>
                            <tr className="border-b border-slate-800 text-slate-400 text-left">
                              <th className="py-2 px-2">Recovery ID</th>
                              <th className="py-2 px-2">Run ID</th>
                              <th className="py-2 px-2">Action</th>
                              <th className="py-2 px-2">Status</th>
                              <th className="py-2 px-2">Stale (min)</th>
                              <th className="py-2 px-2">Applied At</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-800">
                            {s19RecoveryRecords.map((r) => (
                              <tr key={r.recoveryId}>
                                <td className="py-2 px-2 font-mono text-emerald-300">{r.recoveryId}</td>
                                <td className="py-2 px-2 font-mono">{r.runId}</td>
                                <td className="py-2 px-2">{r.recoveryAction}</td>
                                <td className="py-2 px-2">
                                  <span className={`px-1.5 py-0.5 rounded text-xs font-medium ${r.recoveryStatus === 'APPLIED' ? 'bg-emerald-900/40 text-emerald-300' : 'bg-amber-900/40 text-amber-300'}`}>
                                    {r.recoveryStatus}
                                  </span>
                                </td>
                                <td className="py-2 px-2 text-slate-400">{r.staleDurationMs ? Math.round(r.staleDurationMs / 60000) : '—'}</td>
                                <td className="py-2 px-2 text-slate-400">{r.appliedAt || '—'}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Section 3 — Artifact Integrity */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <div className="flex items-center justify-between flex-wrap gap-2">
                      <h3 className="text-sm font-semibold text-emerald-400">§3 — Artifact Integrity</h3>
                      <button
                        onClick={handleValidateArtifactIntegrity}
                        disabled={s19ActionLoading}
                        className="flex items-center gap-1.5 px-3 py-1.5 text-xs rounded-lg bg-blue-900/30 border border-blue-700 text-blue-300 hover:bg-blue-800/30"
                      >
                        {s19ActionLoading ? <Loader2 className="w-3 h-3 animate-spin" /> : <ShieldCheck className="w-3 h-3" />}
                        Validate All Artifacts
                      </button>
                    </div>
                    {s19Overview && (
                      <div className="grid grid-cols-2 md:grid-cols-4 gap-2">
                        {[
                          { label: 'Total Checks', val: s19Overview.artifactIntegritySummary?.totalIntegrityChecks, color: 'text-slate-300' },
                          { label: 'Valid', val: s19Overview.artifactIntegritySummary?.validArtifacts, color: 'text-emerald-400' },
                          { label: 'Missing', val: s19Overview.artifactIntegritySummary?.missingArtifacts, color: 'text-rose-400' },
                          { label: 'Checksum Mismatches', val: s19Overview.artifactIntegritySummary?.checksumMismatches, color: 'text-amber-400' },
                        ].map(({ label, val, color }) => (
                          <div key={label} className="p-2.5 rounded bg-slate-900 border border-slate-800 text-center">
                            <div className="text-slate-400">{label}</div>
                            <div className={`text-lg font-bold ${color}`}>{val ?? '—'}</div>
                          </div>
                        ))}
                      </div>
                    )}
                    {s19IntegrityHistory.length > 0 && (
                      <div className="overflow-x-auto">
                        <table className="w-full">
                          <thead>
                            <tr className="border-b border-slate-800 text-slate-400 text-left">
                              <th className="py-2 px-2">Artifact ID</th>
                              <th className="py-2 px-2">Type</th>
                              <th className="py-2 px-2">Exists</th>
                              <th className="py-2 px-2">Status</th>
                              <th className="py-2 px-2">Validated At</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-800">
                            {s19IntegrityHistory.map((c) => (
                              <tr key={c.checkId}>
                                <td className="py-2 px-2 font-mono text-xs">{c.artifactId}</td>
                                <td className="py-2 px-2">{c.artifactType}</td>
                                <td className="py-2 px-2">{c.fileExists ? '✓' : '✗'}</td>
                                <td className="py-2 px-2">
                                  <span className={`px-1.5 py-0.5 rounded text-xs font-medium ${c.validationStatus === 'VALID' ? 'bg-emerald-900/40 text-emerald-300' : c.validationStatus === 'MISSING' ? 'bg-rose-900/40 text-rose-300' : 'bg-amber-900/40 text-amber-300'}`}>
                                    {c.validationStatus}
                                  </span>
                                </td>
                                <td className="py-2 px-2 text-slate-400">{c.validatedAt}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Section 4 — Backup Readiness */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§4 — Backup Readiness</h3>
                    {s19BackupStatus ? (
                      <div className="space-y-2">
                        <div className="grid grid-cols-2 md:grid-cols-3 gap-2">
                          <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                            <div className="text-slate-400">Framework</div>
                            <div className="font-bold text-emerald-400">{s19BackupStatus.frameworkStatus}</div>
                          </div>
                          <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                            <div className="text-slate-400">Backups Not Configured</div>
                            <div className="font-bold text-amber-400">{s19BackupStatus.backupsNotConfigured}</div>
                          </div>
                          <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                            <div className="text-slate-400">Restore Test</div>
                            <div className="font-bold text-slate-400">{s19BackupStatus.restoreTestStatus}</div>
                          </div>
                        </div>
                        <div className="p-3 rounded bg-slate-900 border border-amber-900/40 text-amber-200">
                          <div className="font-semibold text-amber-400 mb-1">Limitations</div>
                          <ul className="space-y-0.5">
                            {(s19BackupStatus.limitations || []).map((l, i) => (
                              <li key={i}>• {l}</li>
                            ))}
                          </ul>
                        </div>
                        <div className="p-3 rounded bg-slate-900 border border-blue-900/40 text-blue-200">
                          <span className="font-semibold text-blue-400">Recommendation: </span>{s19BackupStatus.recommendation}
                        </div>
                      </div>
                    ) : (
                      <p className="text-slate-400">Loading backup status…</p>
                    )}
                  </div>

                  {/* Section 5 — Recovery Recommendations */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§5 — Recovery Recommendations</h3>
                    {s19Recommendations.length === 0 ? (
                      <p className="text-slate-400">No open recovery recommendations.</p>
                    ) : (
                      <div className="space-y-2">
                        {s19Recommendations.map((r) => (
                          <div key={r.recommendationId} className="p-3 rounded-lg bg-slate-900 border border-slate-800">
                            <div className="flex items-center gap-2 mb-1">
                              <span className={`px-1.5 py-0.5 rounded text-xs font-bold ${r.severity === 'CRITICAL' ? 'bg-rose-900/50 text-rose-300' : r.severity === 'HIGH' ? 'bg-orange-900/50 text-orange-300' : r.severity === 'MEDIUM' ? 'bg-amber-900/50 text-amber-300' : 'bg-sky-900/50 text-sky-300'}`}>
                                {r.severity}
                              </span>
                              <span className="text-emerald-300 font-semibold">{r.failureCategory}</span>
                              {r.resourceId && <span className="text-slate-400 font-mono">{r.resourceId}</span>}
                            </div>
                            <div className="text-slate-300 mb-1"><span className="text-slate-400">Evidence: </span>{r.observedEvidence}</div>
                            <div className="text-blue-200"><span className="text-blue-400">Action: </span>{r.recommendedAction}</div>
                            <div className="text-slate-500 mt-1">Status: {r.recoveryStatus} | {r.createdAt}</div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* Section 6 — Operational Timeline */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§6 — Operational Timeline</h3>
                    {s19Timeline.length === 0 ? (
                      <p className="text-slate-400">No operational events recorded yet.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full">
                          <thead>
                            <tr className="border-b border-slate-800 text-slate-400 text-left">
                              <th className="py-2 px-2">Event Type</th>
                              <th className="py-2 px-2">Category</th>
                              <th className="py-2 px-2">Severity</th>
                              <th className="py-2 px-2">Resource</th>
                              <th className="py-2 px-2">Description</th>
                              <th className="py-2 px-2">Time</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-800">
                            {s19Timeline.map((ev) => (
                              <tr key={ev.eventId}>
                                <td className="py-2 px-2 font-mono text-emerald-300">{ev.eventType}</td>
                                <td className="py-2 px-2">{ev.eventCategory}</td>
                                <td className="py-2 px-2">
                                  <span className={`px-1.5 py-0.5 rounded text-xs ${ev.severity === 'ERROR' || ev.severity === 'CRITICAL' ? 'bg-rose-900/40 text-rose-300' : ev.severity === 'WARN' ? 'bg-amber-900/40 text-amber-300' : 'bg-slate-800 text-slate-300'}`}>
                                    {ev.severity}
                                  </span>
                                </td>
                                <td className="py-2 px-2 text-slate-400 font-mono">{ev.resourceId || '—'}</td>
                                <td className="py-2 px-2 text-slate-300 max-w-xs truncate">{ev.description}</td>
                                <td className="py-2 px-2 text-slate-400">{ev.createdAt}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>

                  {/* Section 7 — ML Safety */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§7 — ML Safety Status</h3>
                    {s19MlSafety ? (
                      <div className="grid grid-cols-2 md:grid-cols-4 gap-2">
                        {[
                          { label: 'Fraud Rule Engine', key: 'fraudRuleEngine', active: true },
                          { label: 'ML Scoring', key: 'mlScoring', active: false },
                          { label: 'Offline ML Research', key: 'offlineMlResearch', available: true },
                          { label: 'Live ML', key: 'liveMl', active: false },
                          { label: 'Shadow ML', key: 'shadowMl', active: false },
                          { label: 'Canary ML', key: 'canaryMl', active: false },
                          { label: 'Hybrid ML', key: 'hybridMl', active: false },
                        ].map(({ label, key }) => {
                          const val = s19MlSafety[key]
                          const isPositive = val === 'ACTIVE' || val === 'AVAILABLE'
                          const isNeutral = val === 'DISABLED' || val === 'INACTIVE'
                          return (
                            <div key={key} className="p-2.5 rounded bg-slate-900 border border-slate-800">
                              <div className="text-slate-400 text-xs">{label}</div>
                              <div className={`font-bold text-sm mt-0.5 ${isPositive ? 'text-emerald-400' : isNeutral ? 'text-slate-400' : 'text-rose-400'}`}>
                                {val}
                              </div>
                            </div>
                          )
                        })}
                      </div>
                    ) : (
                      <p className="text-slate-400">Loading ML safety status…</p>
                    )}
                    <p className="text-slate-500 italic">These values reflect actual backend configuration. No ML model is active in the transaction path.</p>
                  </div>
                </>
              )}
            </div>
          )}

          {/* TAB 21: DEPLOYMENT READINESS & CONFIGURATION GOVERNANCE (SPRINT 20) */}
          {activeTab === 'deployment-readiness' && (
            <div className="space-y-6">
              <div className="bg-black text-white rounded-xl border border-slate-800 p-5">
                <div className="flex items-center justify-between flex-wrap gap-3">
                  <div>
                    <h2 className="text-lg font-bold text-emerald-400">Deployment Readiness &amp; Configuration Governance</h2>
                    <p className="text-xs text-slate-400 mt-1">
                      Assessment-only configuration validation, drift detection, dependency &amp; migration readiness, and secret-free release evidence — Sprint 20
                    </p>
                  </div>
                  <div className="flex gap-2">
                    <button
                      onClick={handleRunDeploymentAssessment}
                      disabled={s20ActionLoading}
                      className="flex items-center gap-1.5 px-3 py-1.5 text-xs rounded-lg bg-emerald-700 text-white hover:bg-emerald-600"
                    >
                      {s20ActionLoading ? <Loader2 className="w-3 h-3 animate-spin" /> : <Play className="w-3 h-3" />}
                      Run Readiness Assessment
                    </button>
                    <button
                      onClick={loadDeploymentReadinessData}
                      disabled={s20Loading}
                      className="flex items-center gap-1.5 px-3 py-1.5 text-xs rounded-lg bg-slate-900 border border-slate-700 text-slate-300 hover:bg-slate-800"
                    >
                      <RefreshCw className={`w-3 h-3 ${s20Loading ? 'animate-spin' : ''}`} />
                      Refresh
                    </button>
                  </div>
                </div>
                {s20ActionMsg && (
                  <div className="mt-3 p-2.5 rounded-lg bg-emerald-950/40 border border-emerald-800 text-emerald-300 text-xs">
                    {s20ActionMsg}
                  </div>
                )}
              </div>

              {s20Loading ? (
                <div className="flex items-center gap-2 text-slate-400 text-sm p-4">
                  <Loader2 className="w-4 h-4 animate-spin" />
                  Loading deployment readiness checks…
                </div>
              ) : (
                <>
                  {/* §1 Readiness Overview */}
                  {s20Overview?.latestAssessment && (
                    <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                      <h3 className="text-sm font-semibold text-emerald-400">§1 — Readiness Overview</h3>
                      <div className="grid grid-cols-2 md:grid-cols-6 gap-2">
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">Status</div>
                          <div className={`font-bold ${s20Overview.latestAssessment.readinessStatus === 'READY_FOR_REVIEW' ? 'text-emerald-400' : s20Overview.latestAssessment.readinessStatus === 'BLOCKED' ? 'text-rose-400' : 'text-amber-400'}`}>
                            {s20Overview.latestAssessment.readinessStatus}
                          </div>
                        </div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">Profile</div>
                          <div className="font-mono font-bold text-slate-200">{s20Overview.activeProfile}</div>
                        </div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">PASS</div>
                          <div className="font-bold text-emerald-400">{s20Overview.latestAssessment.passCount}</div>
                        </div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">WARNING</div>
                          <div className="font-bold text-amber-400">{s20Overview.latestAssessment.warningCount}</div>
                        </div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">FAIL</div>
                          <div className="font-bold text-rose-400">{s20Overview.latestAssessment.failCount}</div>
                        </div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">
                          <div className="text-slate-400">NOT_VERIFIED</div>
                          <div className="font-bold text-slate-300">{s20Overview.latestAssessment.notVerifiedCount}</div>
                        </div>
                      </div>
                    </div>
                  )}

                  {/* §2 Configuration Governance */}
                  {s20Inventory && (
                    <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-3 text-xs">
                      <h3 className="text-sm font-semibold text-emerald-400">§2 — Configuration Governance ({s20Inventory.totalItems} items, secrets redacted)</h3>
                      <div className="overflow-x-auto">
                        <table className="w-full">
                          <thead>
                            <tr className="border-b border-slate-800 text-slate-400 text-left">
                              <th className="py-2 px-2">Key</th>
                              <th className="py-2 px-2">Category</th>
                              <th className="py-2 px-2">Status</th>
                              <th className="py-2 px-2">Value Preview</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-800">
                            {(s20Inventory.items || []).map((it) => (
                              <tr key={it.key}>
                                <td className="py-2 px-2 font-mono text-emerald-300">{it.key}</td>
                                <td className="py-2 px-2">{it.category}</td>
                                <td className="py-2 px-2 font-bold">{it.status}</td>
                                <td className="py-2 px-2 font-mono text-slate-400">{it.valuePreview}</td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    </div>
                  )}

                  {/* §3 Configuration Drift */}
                  {s20Drift && (
                    <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                      <h3 className="text-sm font-semibold text-emerald-400">§3 — Configuration Drift ({s20Drift.totalDrifts} findings)</h3>
                      <div className="space-y-2">
                        {(s20Drift.drifts || []).map((d) => (
                          <div key={d.driftId} className="p-2.5 rounded bg-slate-900 border border-slate-800">
                            <div className="flex items-center gap-2 font-semibold">
                              <span className="text-amber-400">[{d.severity}]</span>
                              <span className="font-mono text-emerald-300">{d.configKey}</span>
                              <span className="text-slate-500">({d.sources})</span>
                            </div>
                            <div className="text-slate-300 mt-1">{d.detail}</div>
                            <div className="text-blue-300 mt-0.5">Remediation: {d.remediation}</div>
                          </div>
                        ))}
                      </div>
                    </div>
                  )}

                  {/* §4 Security Readiness & §7 API Compatibility */}
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                    {s20Security && (
                      <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-emerald-400">§4 — Security Readiness</h3>
                        {(s20Security.checks || []).map((c) => (
                          <div key={c.check} className="p-2 rounded bg-slate-900 border border-slate-800 flex justify-between gap-2">
                            <div>
                              <div className="font-semibold text-slate-200">{c.check}</div>
                              <div className="text-slate-400">{c.detail}</div>
                            </div>
                            <span className={`font-bold ${c.status === 'PASS' ? 'text-emerald-400' : c.status === 'FAIL' ? 'text-rose-400' : 'text-amber-400'}`}>{c.status}</span>
                          </div>
                        ))}
                      </div>
                    )}
                    {s20ApiCompat && (
                      <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-emerald-400">§7 — API Compatibility</h3>
                        {(s20ApiCompat.checks || []).map((c) => (
                          <div key={c.check} className="p-2 rounded bg-slate-900 border border-slate-800 flex justify-between gap-2">
                            <div>
                              <div className="font-semibold text-slate-200">{c.check}</div>
                              <div className="text-slate-400">{c.detail}</div>
                            </div>
                            <span className={`font-bold ${c.status === 'PASS' ? 'text-emerald-400' : 'text-amber-400'}`}>{c.status}</span>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* §5 Dependencies & §6 Migrations */}
                  <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                    {s20Deps && (
                      <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-emerald-400">§5 — Dependency Compatibility</h3>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">Java: {s20Deps.java?.runtimeJavaVersion} | Spring Boot: {s20Deps.java?.springBootVersion} ({s20Deps.java?.status})</div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">Frontend: React {s20Deps.frontend?.reactVersion || 'N/A'} | Vite {s20Deps.frontend?.viteVersion || 'N/A'} ({s20Deps.frontend?.status})</div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">Python ML &amp; Inference requirements: {s20Deps.python?.status}</div>
                      </div>
                    )}
                    {s20Migrations && (
                      <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                        <h3 className="text-sm font-semibold text-emerald-400">§6 — Database Migration Readiness</h3>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">Scripts Found: {s20Migrations.totalSqlScriptsFound} | Latest: {s20Migrations.latestScriptVersion} | Status: {s20Migrations.status}</div>
                        <div className="p-2.5 rounded bg-slate-900 border border-slate-800">Sequence Gaps: {(s20Migrations.sequenceGaps || []).join(', ') || 'None'}</div>
                        <div className="text-slate-400">{s20Migrations.note}</div>
                      </div>
                    )}
                  </div>

                  {/* §8 Release Risk Findings */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§8 — Release Risk Findings ({s20Findings.length})</h3>
                    {s20Findings.length === 0 ? (
                      <p className="text-slate-400">No persisted findings yet. Click &quot;Run Readiness Assessment&quot; to evaluate and persist findings.</p>
                    ) : (
                      <div className="space-y-2">
                        {s20Findings.map((f) => (
                          <div key={f.findingId} className="p-2.5 rounded bg-slate-900 border border-slate-800">
                            <div className="flex items-center gap-2 font-semibold">
                              <span className="text-amber-400">[{f.severity}]</span>
                              <span className="text-emerald-300">{f.category}</span>
                              <span>{f.title}</span>
                            </div>
                            <div className="text-slate-300 mt-1">{f.evidence}</div>
                            <div className="text-blue-300 mt-0.5">Remediation: {f.remediation}</div>
                          </div>
                        ))}
                      </div>
                    )}
                  </div>

                  {/* §9 Release Evidence History */}
                  <div className="bg-black text-white rounded-xl border border-slate-800 p-4 space-y-2 text-xs">
                    <h3 className="text-sm font-semibold text-emerald-400">§9 — Release Evidence &amp; Assessment History ({s20History.length})</h3>
                    {s20History.length === 0 ? (
                      <p className="text-slate-400">No persisted assessments yet.</p>
                    ) : (
                      <div className="overflow-x-auto">
                        <table className="w-full">
                          <thead>
                            <tr className="border-b border-slate-800 text-slate-400 text-left">
                              <th className="py-2 px-2">Assessment ID</th>
                              <th className="py-2 px-2">Profile</th>
                              <th className="py-2 px-2">Status</th>
                              <th className="py-2 px-2">Pass / Warn / Fail</th>
                              <th className="py-2 px-2">Evidence</th>
                            </tr>
                          </thead>
                          <tbody className="divide-y divide-slate-800">
                            {s20History.map((h) => (
                              <tr key={h.assessmentId}>
                                <td className="py-2 px-2 font-mono text-emerald-300">{h.assessmentId}</td>
                                <td className="py-2 px-2 font-mono">{h.activeProfile}</td>
                                <td className="py-2 px-2 font-bold">{h.readinessStatus}</td>
                                <td className="py-2 px-2">{h.passCount} / {h.warningCount} / {h.failCount}</td>
                                <td className="py-2 px-2">
                                  <button
                                    onClick={() => handleExportEvidence(h.assessmentId)}
                                    className="px-2 py-1 rounded bg-emerald-900/40 border border-emerald-700 text-emerald-300 hover:bg-emerald-800/40"
                                  >
                                    Export JSON
                                  </button>
                                </td>
                              </tr>
                            ))}
                          </tbody>
                        </table>
                      </div>
                    )}
                  </div>
                </>
              )}
            </div>
          )}

      {/* Model Registration Modal */}
      {showModelModal && (
        <div className="fixed inset-0 z-50 flex items-center justify-center p-4 bg-black/60 backdrop-blur-sm">
          <div className="bg-white dark:bg-slate-900 rounded-xl max-w-lg w-full p-6 space-y-4 border border-slate-200 dark:border-slate-800 shadow-xl">
            <div className="flex items-center justify-between border-b border-slate-100 dark:border-slate-800 pb-3">
              <h3 className="text-base font-bold text-slate-900 dark:text-white">Register Candidate Machine Learning Model</h3>
              <button onClick={() => setShowModelModal(false)} className="text-slate-400 hover:text-slate-600">
                <X className="w-5 h-5" />
              </button>
            </div>

            <form onSubmit={handleRegisterModel} className="space-y-3 text-xs">
              <div>
                <label className="block text-slate-600 dark:text-slate-400 mb-1">Model ID (Unique identifier)</label>
                <input
                  type="text"
                  required
                  value={newModel.modelId}
                  onChange={(e) => setNewModel({ ...newModel, modelId: e.target.value })}
                  placeholder="e.g. lgbm-fraud-v1"
                  className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                />
              </div>

              <div>
                <label className="block text-slate-600 dark:text-slate-400 mb-1">Model Display Name</label>
                <input
                  type="text"
                  required
                  value={newModel.modelName}
                  onChange={(e) => setNewModel({ ...newModel, modelName: e.target.value })}
                  placeholder="e.g. LightGBM Supervised Fraud Classifier"
                  className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                />
              </div>

              <div className="grid grid-cols-2 gap-3">
                <div>
                  <label className="block text-slate-600 dark:text-slate-400 mb-1">Model Type</label>
                  <select
                    value={newModel.modelType}
                    onChange={(e) => setNewModel({ ...newModel, modelType: e.target.value })}
                    className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                  >
                    <option value="LIGHTGBM">LightGBM</option>
                    <option value="XGBOOST">XGBoost</option>
                    <option value="RANDOM_FOREST">Random Forest</option>
                    <option value="ISOLATION_FOREST">Isolation Forest</option>
                    <option value="NEURAL_NET">Neural Network</option>
                  </select>
                </div>

                <div>
                  <label className="block text-slate-600 dark:text-slate-400 mb-1">Version</label>
                  <input
                    type="text"
                    required
                    value={newModel.modelVersion}
                    onChange={(e) => setNewModel({ ...newModel, modelVersion: e.target.value })}
                    className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                  />
                </div>
              </div>

              <div className="grid grid-cols-3 gap-2">
                <div>
                  <label className="block text-slate-600 dark:text-slate-400 mb-1">AUC-ROC</label>
                  <input
                    type="number"
                    step="0.01"
                    value={newModel.aucRoc}
                    onChange={(e) => setNewModel({ ...newModel, aucRoc: e.target.value })}
                    className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                  />
                </div>
                <div>
                  <label className="block text-slate-600 dark:text-slate-400 mb-1">F1 Score</label>
                  <input
                    type="number"
                    step="0.01"
                    value={newModel.f1}
                    onChange={(e) => setNewModel({ ...newModel, f1: e.target.value })}
                    className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                  />
                </div>
                <div>
                  <label className="block text-slate-600 dark:text-slate-400 mb-1">Accuracy</label>
                  <input
                    type="number"
                    step="0.01"
                    value={newModel.accuracy}
                    onChange={(e) => setNewModel({ ...newModel, accuracy: e.target.value })}
                    className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                  />
                </div>
              </div>

              <div>
                <label className="block text-slate-600 dark:text-slate-400 mb-1">Description / Notes</label>
                <textarea
                  rows={2}
                  value={newModel.description}
                  onChange={(e) => setNewModel({ ...newModel, description: e.target.value })}
                  placeholder="Notes on features, training epochs, hyperparameters..."
                  className="w-full p-2 rounded-lg border border-slate-300 dark:border-slate-700 bg-white dark:bg-slate-800 text-slate-900 dark:text-white"
                />
              </div>

              <div className="flex justify-end gap-2 pt-3 border-t border-slate-100 dark:border-slate-800">
                <button
                  type="button"
                  onClick={() => setShowModelModal(false)}
                  className="px-4 py-2 rounded-lg border border-slate-300 dark:border-slate-700 text-slate-700 dark:text-slate-300 hover:bg-slate-50"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  className="px-4 py-2 rounded-lg bg-emerald-600 text-white font-medium hover:bg-emerald-700"
                >
                  Register Model
                </button>
              </div>
            </form>
          </div>
        </div>
      )}
    </div>
  )
}
