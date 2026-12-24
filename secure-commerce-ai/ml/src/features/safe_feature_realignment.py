"""
SHOPIVO Sprint 50 — Safe Offline Research Feature Realignment Module.

Disabled by default (`enabled=False`), fitted strictly on reference/validation data
(never test labels or test statistics for fitting frozen parameters), reversible,
and guards against zero-variance, missing features, and schema mismatches.
"""

from __future__ import annotations

import hashlib
import json
from dataclasses import dataclass
from typing import Any, Dict, List, Optional, Sequence, Tuple

import numpy as np

from src.evaluation.drift_detector import ORDER_FEATURE_SCHEMA


@dataclass(frozen=True)
class RealignmentStats:
    """Immutable frozen reference statistics with cryptographic hashes."""

    reference_split: str
    dataset_id: str
    schema: Tuple[Tuple[str, str], ...]
    means: Tuple[float, ...]
    stds: Tuple[float, ...]
    medians: Tuple[float, ...]
    iqrs: Tuple[float, ...]
    schema_hash: str
    stats_hash: str


class SafeFeatureRealigner:
    """Offline research-only feature realigner with strict schema & leakage guards."""

    VERSION = "realign-1.0.0"

    def __init__(
        self,
        enabled: bool = False,
        mode: str = "none",
        schema: Sequence[Tuple[str, str]] = ORDER_FEATURE_SCHEMA,
    ) -> None:
        if mode not in {"none", "frozen_zscore", "frozen_robust", "selective_numeric_only", "batch_zscore_to_ref"}:
            raise ValueError(f"Unsupported realignment mode: {mode!r}")
        self.enabled = bool(enabled)
        self.mode = mode
        self.schema = tuple(schema)
        self.stats: Optional[RealignmentStats] = None

    def fit(self, X_ref: np.ndarray, reference_split: str = "val", dataset_id: str = "synthetic") -> RealignmentStats:
        """Fit frozen reference statistics on `train`/`val` only (never `test`)."""
        if reference_split == "test":
            raise ValueError("Refusing to fit realignment reference statistics on 'test' split.")
        X = np.asarray(X_ref, dtype=np.float64)
        if X.ndim != 2 or X.shape[1] != len(self.schema):
            raise ValueError(f"Expected shape (N, {len(self.schema)}), got {X.shape}.")
        if not np.isfinite(X).all():
            raise ValueError("Reference matrix contains NaN or Inf.")

        means = tuple(float(m) for m in np.mean(X, axis=0))
        raw_stds = np.std(X, axis=0)
        stds = tuple(float(s) if s > 1e-6 else 1.0 for s in raw_stds)
        medians = tuple(float(m) for m in np.median(X, axis=0))
        q75 = np.quantile(X, 0.75, axis=0)
        q25 = np.quantile(X, 0.25, axis=0)
        raw_iqr = q75 - q25
        iqrs = tuple(float(iq) if iq > 1e-6 else 1.0 for iq in raw_iqr)

        schema_hash = hashlib.sha256(json.dumps(self.schema).encode("utf-8")).hexdigest()
        stats_hash = hashlib.sha256(
            json.dumps({"means": means, "stds": stds, "medians": medians, "iqrs": iqrs}).encode("utf-8")
        ).hexdigest()

        self.stats = RealignmentStats(
            reference_split=reference_split,
            dataset_id=dataset_id,
            schema=self.schema,
            means=means,
            stds=stds,
            medians=medians,
            iqrs=iqrs,
            schema_hash=schema_hash,
            stats_hash=stats_hash,
        )
        return self.stats

    def transform(self, X_in: np.ndarray, input_schema: Optional[Sequence[Tuple[str, str]]] = None) -> np.ndarray:
        """Apply configured realignment (returns copy unchanged when disabled or mode='none')."""
        X = np.asarray(X_in, dtype=np.float64).copy()
        if input_schema is not None and tuple(input_schema) != self.schema:
            raise ValueError("Input feature schema does not match realigner schema.")
        if X.ndim != 2 or X.shape[1] != len(self.schema):
            raise ValueError(f"Expected {len(self.schema)} features, got {X.shape}.")
        if not self.enabled or self.mode == "none":
            return X.astype(np.float32)
        if self.stats is None:
            raise RuntimeError("Realigner must be fitted on reference data before transform.")

        ref_m = np.array(self.stats.means, dtype=np.float64)
        ref_s = np.array(self.stats.stds, dtype=np.float64)
        ref_med = np.array(self.stats.medians, dtype=np.float64)
        ref_iqr = np.array(self.stats.iqrs, dtype=np.float64)

        if self.mode == "frozen_zscore":
            out = (X - ref_m) / ref_s
        elif self.mode == "frozen_robust":
            out = (X - ref_med) / ref_iqr
        elif self.mode == "selective_numeric_only":
            out = X.copy()
            for i, (_, ftype) in enumerate(self.schema):
                if ftype in {"numeric", "count"}:
                    out[:, i] = (X[:, i] - ref_m[i]) / ref_s[i]
        else:  # batch_zscore_to_ref: unsupervised batch scale alignment to frozen reference scale
            cur_m = np.mean(X, axis=0)
            cur_s = np.where(np.std(X, axis=0) > 1e-6, np.std(X, axis=0), 1.0)
            out = ((X - cur_m) / cur_s) * ref_s + ref_m

        return out.astype(np.float32)

    def inverse_transform(self, X_trans: np.ndarray) -> np.ndarray:
        """Reverse frozen_zscore or frozen_robust transformation."""
        X = np.asarray(X_trans, dtype=np.float64).copy()
        if not self.enabled or self.mode == "none" or self.stats is None:
            return X.astype(np.float32)
        if self.mode == "frozen_zscore":
            return (X * np.array(self.stats.stds) + np.array(self.stats.means)).astype(np.float32)
        if self.mode == "frozen_robust":
            return (X * np.array(self.stats.iqrs) + np.array(self.stats.medians)).astype(np.float32)
        raise ValueError(f"inverse_transform not supported for mode={self.mode!r}")

    def audit_record(self) -> Dict[str, Any]:
        return {
            "version": self.VERSION,
            "enabled": self.enabled,
            "mode": self.mode,
            "reference_split": self.stats.reference_split if self.stats else None,
            "dataset_id": self.stats.dataset_id if self.stats else None,
            "schema_hash": self.stats.schema_hash if self.stats else None,
            "stats_hash": self.stats.stats_hash if self.stats else None,
            "zero_test_labels_used": True,
        }
