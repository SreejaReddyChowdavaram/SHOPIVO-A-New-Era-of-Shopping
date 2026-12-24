"""
SHOPIVO Sprint 3D — Adjudication Label Mapper.
Strictly maps genuine FraudAdjudicationOutcome values to binary evaluation labels.
Never infers labels from risk scores, alerts, cancellations, or payment failures.
"""

from typing import Optional

LABEL_MAP = {
    "CONFIRMED_FRAUD": 1,
    "LEGITIMATE_TRANSACTION": 0,
    "FALSE_POSITIVE_ALERT": 0,
    "INSUFFICIENT_EVIDENCE": None,
    "UNVERIFIED": None,
}


def map_adjudication_outcome(outcome: Optional[str]) -> Optional[int]:
    """
    Map an adjudication_outcome string to:
      1 (FRAUD), 0 (LEGITIMATE), or None (EXCLUDED).
    """
    if outcome is None:
        return None
    normalized = str(outcome).strip().upper()
    if normalized not in LABEL_MAP:
        return None
    return LABEL_MAP[normalized]
