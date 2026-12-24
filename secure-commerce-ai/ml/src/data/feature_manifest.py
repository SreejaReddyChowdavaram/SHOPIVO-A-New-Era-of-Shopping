"""
SHOPIVO Sprint 5 — Formal Feature Manifest & Leakage Guard.
Matches Spring Boot DatasetOperationsServiceImpl and Sprint 3A/3B schema v1.0.0.
"""

from typing import Dict, List, Set

MANIFEST_VERSION = "1.0.0"
SCHEMA_VERSION = "1.0.0"

ALLOWED_FEATURES: List[Dict[str, object]] = [
    {"name": "order_amount", "data_type": "DECIMAL", "source": "Order.totalAmount", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "total_item_count", "data_type": "INTEGER", "source": "OrderItems", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "account_age_hours", "data_type": "BIGINT", "source": "User.createdAt", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "total_orders_count", "data_type": "BIGINT", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "historical_total_spend", "data_type": "DECIMAL", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "average_order_value", "data_type": "DECIMAL", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "amount_deviation_ratio", "data_type": "DOUBLE", "source": "FraudFeatureExtractor", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "amount_z_score", "data_type": "DOUBLE", "source": "FraudFeatureExtractor", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "orders_in_last_10_minutes", "data_type": "BIGINT", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "orders_in_last_60_minutes", "data_type": "BIGINT", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "orders_in_last_24_hours", "data_type": "BIGINT", "source": "OrderRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "distinct_ips_last_30_days", "data_type": "BIGINT", "source": "UserLoginEvent", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "failed_logins_last_24_hours", "data_type": "BIGINT", "source": "UserLoginEvent", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "payment_failures_last_24_hours", "data_type": "BIGINT", "source": "PaymentRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "payment_failure_rate", "data_type": "DOUBLE", "source": "PaymentRepository", "availability": "PRE_EVALUATION", "allowed": True},
    {"name": "has_impossible_travel", "data_type": "BOOLEAN", "source": "UserLoginEvent", "availability": "PRE_EVALUATION", "allowed": True},
]

EXCLUDED_COLUMNS: Dict[str, str] = {
    "order_id": "Identifier memorization risk",
    "order_ref_hash": "Identifier memorization risk",
    "customer_email": "Raw PII prohibited",
    "customer_hash": "Pseudonymous PII prohibited as predictive feature",
    "rule_risk_score": "System leakage from rule engine",
    "rule_risk_level": "System leakage from rule engine",
    "adjudication_outcome": "Target leakage (post-hoc admin decision)",
    "is_fraud_label": "Target variable",
    "is_false_positive_alert": "Post-hoc adjudication metadata",
    "evaluated_at": "Temporal metadata",
}


def validate_feature_columns(columns: List[str]) -> Dict[str, object]:
    allowed_set: Set[str] = {str(f["name"]) for f in ALLOWED_FEATURES}
    leaked = [c for c in columns if c in EXCLUDED_COLUMNS]
    unknown = [c for c in columns if c not in allowed_set and c not in EXCLUDED_COLUMNS]
    return {
        "valid": len(leaked) == 0 and len(unknown) == 0,
        "leaked_columns": leaked,
        "unknown_columns": unknown,
        "manifest_version": MANIFEST_VERSION,
        "schema_version": SCHEMA_VERSION,
    }
