"""
SHOPIVO Sprint 10 — Trusted Fraud Label Management & Label Quality Engine.

Provides:
1. Schema-validated, immutable-history trusted label store (synthetic/offline research).
2. Duplicate-label prevention, conflict detection, and adjudicator disagreement tracking.
3. Configurable LabelQualityEngine with explicit NO_DATA / INSUFFICIENT_LABELS /
   LABEL_QUALITY_WARNING / LABEL_QUALITY_READY / REQUIRES_REVIEW statuses.
"""

from __future__ import annotations

import uuid
from dataclasses import dataclass, field
from datetime import datetime, timezone
from typing import Any, Dict, List, Optional

import numpy as np
import pandas as pd


ALLOWED_OUTCOMES = frozenset({
    "CONFIRMED_FRAUD",
    "CONFIRMED_LEGITIMATE",
    "INCONCLUSIVE",
    "PENDING_INVESTIGATION",
    "LABEL_REQUIRES_REVIEW",
})

ALLOWED_REVIEW_STATUSES = frozenset({
    "PENDING_REVIEW",
    "REVIEWED",
    "APPROVED",
    "DISPUTED",
})

ALLOWED_SOURCES = frozenset({
    "ADMIN_ADJUDICATION",
    "INVESTIGATION_CASE",
    "SYSTEM_BACKFILL",
    "EXTERNAL_CHARGEBACK",
    "MULTI_REVIEW_CONSENSUS",
})


@dataclass
class LabelQualityConfig:
    min_sample_size: int = 30
    min_confirmed_coverage_pct: float = 60.0
    max_pending_pct: float = 30.0
    max_inconclusive_pct: float = 25.0
    min_evidence_completeness_pct: float = 80.0
    max_stale_age_days: int = 90
    max_imbalance_ratio: float = 20.0


@dataclass
class TrustedLabelRecord:
    label_uuid: str
    transaction_ref: str
    adjudication_outcome: str
    review_status: str
    label_source: str
    adjudicator_ref: str
    adjudicated_at: datetime
    label_available_at: datetime
    evidence_reference: Optional[str] = None
    confidence_score: Optional[float] = None
    label_version: int = 1
    correlation_id: str = field(default_factory=lambda: str(uuid.uuid4()))
    dispute_flag: bool = False
    dispute_reason: Optional[str] = None
    independent_reviews: List[Dict[str, str]] = field(default_factory=list)


class TrustedLabelManager:
    """In-memory auditable label manager with duplicate prevention & immutable history."""

    def __init__(self) -> None:
        self._labels_by_tx: Dict[str, TrustedLabelRecord] = {}
        self._history: List[Dict[str, Any]] = []

    def create_label(
        self,
        transaction_ref: str,
        adjudication_outcome: str,
        adjudicator_ref: str,
        adjudicated_at: datetime,
        label_available_at: Optional[datetime] = None,
        label_source: str = "ADMIN_ADJUDICATION",
        evidence_reference: Optional[str] = None,
        confidence_score: Optional[float] = None,
    ) -> TrustedLabelRecord:
        if not transaction_ref or not str(transaction_ref).strip():
            raise ValueError("transaction_ref is required.")
        if adjudication_outcome not in ALLOWED_OUTCOMES:
            raise ValueError(f"Invalid adjudication_outcome: {adjudication_outcome}")
        if label_source not in ALLOWED_SOURCES:
            raise ValueError(f"Invalid label_source: {label_source}")
        if transaction_ref in self._labels_by_tx:
            raise ValueError(f"Duplicate label prevented for transaction_ref={transaction_ref}")
        if confidence_score is not None and not (0.0 <= float(confidence_score) <= 1.0):
            raise ValueError("confidence_score must be in [0.0, 1.0]")

        avail = label_available_at or adjudicated_at
        if avail < adjudicated_at:
            raise ValueError("label_available_at cannot precede adjudicated_at.")

        rec = TrustedLabelRecord(
            label_uuid=f"LBL-{uuid.uuid4().hex[:12].upper()}",
            transaction_ref=transaction_ref,
            adjudication_outcome=adjudication_outcome,
            review_status="PENDING_REVIEW",
            label_source=label_source,
            adjudicator_ref=adjudicator_ref,
            adjudicated_at=adjudicated_at,
            label_available_at=avail,
            evidence_reference=evidence_reference,
            confidence_score=confidence_score,
        )
        self._labels_by_tx[transaction_ref] = rec
        self._history.append({
            "label_uuid": rec.label_uuid,
            "transaction_ref": transaction_ref,
            "label_version": 1,
            "previous_outcome": None,
            "new_outcome": adjudication_outcome,
            "previous_review_status": None,
            "new_review_status": "PENDING_REVIEW",
            "actor_ref": adjudicator_ref,
            "correction_reason": "Initial label creation",
            "correlation_id": rec.correlation_id,
        })
        return rec

    def correct_label(
        self,
        transaction_ref: str,
        new_outcome: str,
        actor_ref: str,
        correction_reason: str,
        evidence_reference: Optional[str] = None,
    ) -> TrustedLabelRecord:
        if transaction_ref not in self._labels_by_tx:
            raise KeyError(f"Unknown transaction_ref={transaction_ref}")
        if new_outcome not in ALLOWED_OUTCOMES:
            raise ValueError(f"Invalid adjudication_outcome: {new_outcome}")
        if not correction_reason or not correction_reason.strip():
            raise ValueError("correction_reason is mandatory for label corrections.")

        rec = self._labels_by_tx[transaction_ref]
        prev_outcome = rec.adjudication_outcome
        prev_review = rec.review_status
        rec.label_version += 1
        rec.adjudication_outcome = new_outcome
        rec.review_status = "REVIEWED"
        if evidence_reference is not None:
            rec.evidence_reference = evidence_reference
        rec.correlation_id = str(uuid.uuid4())

        self._history.append({
            "label_uuid": rec.label_uuid,
            "transaction_ref": transaction_ref,
            "label_version": rec.label_version,
            "previous_outcome": prev_outcome,
            "new_outcome": new_outcome,
            "previous_review_status": prev_review,
            "new_review_status": "REVIEWED",
            "actor_ref": actor_ref,
            "correction_reason": correction_reason.strip(),
            "correlation_id": rec.correlation_id,
        })
        return rec

    def add_independent_review(
        self, transaction_ref: str, reviewer_ref: str, proposed_outcome: str
    ) -> TrustedLabelRecord:
        if transaction_ref not in self._labels_by_tx:
            raise KeyError(f"Unknown transaction_ref={transaction_ref}")
        if proposed_outcome not in ALLOWED_OUTCOMES:
            raise ValueError(f"Invalid proposed_outcome: {proposed_outcome}")
        rec = self._labels_by_tx[transaction_ref]
        rec.independent_reviews.append({"reviewer_ref": reviewer_ref, "outcome": proposed_outcome})
        if proposed_outcome != rec.adjudication_outcome:
            rec.dispute_flag = True
            rec.review_status = "DISPUTED"
            rec.dispute_reason = f"Independent reviewer {reviewer_ref} proposed {proposed_outcome}"
        return rec

    def get_history(self, transaction_ref: str) -> List[Dict[str, Any]]:
        return [h for h in self._history if h["transaction_ref"] == transaction_ref]

    def to_dataframe(self) -> pd.DataFrame:
        if not self._labels_by_tx:
            return pd.DataFrame(columns=[
                "label_uuid", "transaction_ref", "adjudication_outcome", "review_status",
                "label_source", "adjudicator_ref", "adjudicated_at", "label_available_at",
                "evidence_reference", "confidence_score", "label_version", "dispute_flag",
            ])
        rows = []
        for rec in self._labels_by_tx.values():
            distinct_outcomes = {r["outcome"] for r in rec.independent_reviews}
            if rec.independent_reviews:
                distinct_outcomes.add(rec.adjudication_outcome)
            rows.append({
                "label_uuid": rec.label_uuid,
                "transaction_ref": rec.transaction_ref,
                "adjudication_outcome": rec.adjudication_outcome,
                "review_status": rec.review_status,
                "label_source": rec.label_source,
                "adjudicator_ref": rec.adjudicator_ref,
                "adjudicated_at": rec.adjudicated_at,
                "label_available_at": rec.label_available_at,
                "evidence_reference": rec.evidence_reference,
                "confidence_score": rec.confidence_score,
                "label_version": rec.label_version,
                "dispute_flag": rec.dispute_flag,
                "adjudicator_disagreement": len(distinct_outcomes) > 1,
            })
        return pd.DataFrame(rows)


class LabelQualityEngine:
    """Evaluates fraud label trustworthiness, coverage, delays, conflicts, and readiness."""

    def __init__(self, config: Optional[LabelQualityConfig] = None) -> None:
        self.config = config or LabelQualityConfig()

    def evaluate(
        self,
        df: pd.DataFrame,
        reference_now: Optional[datetime] = None,
    ) -> Dict[str, Any]:
        if df is None or len(df) == 0:
            return {
                "readiness_status": "NO_DATA",
                "label_quality_score": None,
                "total_labels": 0,
                "confirmed_coverage_pct": 0.0,
                "pending_pct": 0.0,
                "inconclusive_pct": 0.0,
                "duplicate_count": 0,
                "conflict_count": 0,
                "missing_evidence_count": 0,
                "disagreement_count": 0,
                "correction_frequency_pct": 0.0,
                "class_imbalance_ratio": None,
                "delayed_label_stats": {"count": 0, "median_hours": None, "p95_hours": None},
                "stale_label_count": 0,
                "warnings": ["No fraud labels available."],
                "confidence_limitations": ["Empty dataset; quality score withheld."],
                "methodology": "Quality score computed only when n >= min_sample_size.",
            }

        now = reference_now or datetime.now(timezone.utc)
        n = len(df)
        warnings: List[str] = []
        limitations: List[str] = []

        outcomes = df["adjudication_outcome"].fillna("PENDING_INVESTIGATION").astype(str)
        fraud_n = int((outcomes == "CONFIRMED_FRAUD").sum())
        legit_n = int((outcomes == "CONFIRMED_LEGITIMATE").sum())
        inconclusive_n = int((outcomes == "INCONCLUSIVE").sum())
        pending_n = int((outcomes == "PENDING_INVESTIGATION").sum())
        requires_rev_n = int((outcomes == "LABEL_REQUIRES_REVIEW").sum())

        confirmed_n = fraud_n + legit_n
        confirmed_coverage_pct = round(confirmed_n * 100.0 / n, 2)
        pending_pct = round(pending_n * 100.0 / n, 2)
        inconclusive_pct = round(inconclusive_n * 100.0 / n, 2)

        duplicate_count = int(df["transaction_ref"].duplicated().sum()) if "transaction_ref" in df.columns else 0

        conflict_count = 0
        if "is_fraud_label" in df.columns:
            c1 = ((outcomes == "CONFIRMED_FRAUD") & (df["is_fraud_label"] != 1)).sum()
            c2 = ((outcomes == "CONFIRMED_LEGITIMATE") & (df["is_fraud_label"] != 0)).sum()
            conflict_count = int(c1 + c2)

        if "evidence_reference" in df.columns:
            missing_evidence = int(df["evidence_reference"].fillna("").astype(str).str.strip().eq("").sum())
        else:
            missing_evidence = n
        evidence_completeness_pct = round((n - missing_evidence) * 100.0 / n, 2)

        disputed_n = int(df["dispute_flag"].fillna(False).astype(bool).sum()) if "dispute_flag" in df.columns else 0
        disagreement_n = int(df["adjudicator_disagreement"].fillna(False).astype(bool).sum()) if "adjudicator_disagreement" in df.columns else disputed_n

        corrected_n = int((df["label_version"].fillna(1).astype(int) > 1).sum()) if "label_version" in df.columns else 0
        correction_freq_pct = round(corrected_n * 100.0 / n, 2)

        imbalance_ratio: Optional[float] = None
        if fraud_n > 0 and legit_n > 0:
            imbalance_ratio = round(max(fraud_n, legit_n) / min(fraud_n, legit_n), 2)
            if imbalance_ratio > self.config.max_imbalance_ratio:
                warnings.append(f"High class imbalance ratio ({imbalance_ratio}:1 > {self.config.max_imbalance_ratio}:1).")
        else:
            limitations.append("Missing at least one confirmed class (CONFIRMED_FRAUD or CONFIRMED_LEGITIMATE).")

        delay_stats: Dict[str, Any] = {"count": 0, "median_hours": None, "p95_hours": None}
        if "transaction_created_at" in df.columns and "label_available_at" in df.columns:
            tx_t = pd.to_datetime(df["transaction_created_at"], utc=True, errors="coerce")
            av_t = pd.to_datetime(df["label_available_at"], utc=True, errors="coerce")
            delays = ((av_t - tx_t).dt.total_seconds() / 3600.0).dropna()
            delays = delays[delays >= 0]
            if len(delays) > 0:
                delay_stats = {
                    "count": int(len(delays)),
                    "median_hours": round(float(np.median(delays)), 2),
                    "p95_hours": round(float(np.percentile(delays, 95)), 2),
                }

        stale_count = 0
        if "adjudicated_at" in df.columns:
            adj_t = pd.to_datetime(df["adjudicated_at"], utc=True, errors="coerce")
            age_days = (pd.Timestamp(now) - adj_t).dt.total_seconds() / 86400.0
            stale_count = int((age_days > self.config.max_stale_age_days).fillna(False).sum())

        if duplicate_count > 0:
            warnings.append(f"Detected {duplicate_count} duplicate transaction_ref labels.")
        if conflict_count > 0:
            warnings.append(f"Detected {conflict_count} conflicting outcome-vs-binary labels.")
        if disagreement_n > 0:
            warnings.append(f"Detected {disagreement_n} labels with adjudicator disagreement.")
        if missing_evidence > 0:
            warnings.append(f"{missing_evidence} labels lack an evidence_reference.")

        if n < self.config.min_sample_size:
            readiness_status = "INSUFFICIENT_LABELS"
            quality_score = None
            limitations.append(f"Sample size {n} < min_sample_size {self.config.min_sample_size}.")
        else:
            score = 100.0
            score -= max(0.0, (100.0 - confirmed_coverage_pct) * 0.35)
            score -= max(0.0, (100.0 - evidence_completeness_pct) * 0.25)
            score -= min(20.0, (conflict_count + duplicate_count + disagreement_n) * 100.0 / n * 0.6)
            score -= min(15.0, inconclusive_pct * 0.3)
            quality_score = round(max(0.0, min(100.0, score)), 2)

            if conflict_count > 0 or duplicate_count > 0 or disagreement_n > 0 or requires_rev_n > 0:
                readiness_status = "REQUIRES_REVIEW"
            elif (
                confirmed_coverage_pct < self.config.min_confirmed_coverage_pct
                or pending_pct > self.config.max_pending_pct
                or inconclusive_pct > self.config.max_inconclusive_pct
                or evidence_completeness_pct < self.config.min_evidence_completeness_pct
            ):
                readiness_status = "LABEL_QUALITY_WARNING"
            else:
                readiness_status = "LABEL_QUALITY_READY"

        return {
            "readiness_status": readiness_status,
            "label_quality_score": quality_score,
            "total_labels": n,
            "confirmed_fraud_count": fraud_n,
            "confirmed_legitimate_count": legit_n,
            "inconclusive_count": inconclusive_n,
            "pending_count": pending_n,
            "requires_review_count": requires_rev_n,
            "confirmed_coverage_pct": confirmed_coverage_pct,
            "pending_pct": pending_pct,
            "inconclusive_pct": inconclusive_pct,
            "evidence_completeness_pct": evidence_completeness_pct,
            "duplicate_count": duplicate_count,
            "conflict_count": conflict_count,
            "missing_evidence_count": missing_evidence,
            "disagreement_count": disagreement_n,
            "correction_frequency_pct": correction_freq_pct,
            "class_imbalance_ratio": imbalance_ratio,
            "delayed_label_stats": delay_stats,
            "stale_label_count": stale_count,
            "warnings": warnings,
            "confidence_limitations": limitations,
            "methodology": "Weighted quality score (coverage 35%, evidence 25%, conflict/duplicate/disagreement penalty, inconclusive penalty); withheld when n < min_sample_size.",
        }
