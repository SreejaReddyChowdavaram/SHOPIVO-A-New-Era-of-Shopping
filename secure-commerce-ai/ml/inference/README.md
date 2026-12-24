# SHOPIVO — Secure Fraud ML Inference Service (Sprint 3B)

Isolated FastAPI microservice for offline/shadow fraud model inference.

> **IMPORTANT**: This service does **not** activate ML scoring in customer checkout or order flows. The deterministic rule-based Fraud Engine remains authoritative.

## Endpoints

| Method | Path | Auth | Description |
|--------|------|------|-------------|
| `GET` | `/health` | Public | Minimal liveness check (`UP`) |
| `GET` | `/health/ready` | Public | Readiness & model status (`READY` or `DEGRADED_DISABLED`) |
| `GET` | `/health/model` | Required | Detailed model version, schema, checksum status & metrics |
| `POST` | `/api/v1/fraud/predict` | Required | Predict fraud probability from validated transaction-time features |

## Environment Configuration

| Variable | Required | Default | Description |
|----------|----------|---------|-------------|
| `FRAUD_INFERENCE_API_TOKEN` | Yes (for `/predict`, `/health/model`) | `""` | Shared service-to-service token (`X-Service-Token` or `Authorization: Bearer`) |
| `FRAUD_INFERENCE_MODEL_ENABLED` | No | `false` | Must be `true` to load a model; otherwise runs safely as `DISABLED` |
| `FRAUD_INFERENCE_MODEL_DIR` | If enabled | `""` | Explicit path to artifact directory containing `model.joblib` & `metadata.json` |
| `FRAUD_INFERENCE_SCALER_PATH` | If enabled | `""` | Explicit path to `feature_scaler.joblib` |
| `FRAUD_INFERENCE_MODEL_CHECKSUM` | Recommended | `""` | Expected SHA-256 checksum of `model.joblib` |
| `FRAUD_INFERENCE_MODEL_VERSION` | No | `""` | Optional strict version pin |
| `FRAUD_INFERENCE_SCHEMA_VERSION` | No | `1.0.0` | Expected feature schema version |
| `FRAUD_INFERENCE_ALLOWED_ROOT` | No | `ml/models` | Allowed root directory (path traversal guard) |
| `FRAUD_INFERENCE_MAX_BYTES` | No | `65536` | Max request body size in bytes |
| `FRAUD_INFERENCE_RATE_LIMIT` | No | `300` | Max authenticated requests per minute per client |

## Local Development

```bash
cd ml/inference
pip install -r requirements-inference.txt
export FRAUD_INFERENCE_API_TOKEN="dev-local-token-change-me"
uvicorn app.main:app --host 127.0.0.1 --port 8090
```

## Security Controls

- **Fail-Closed Auth**: `/api/v1/fraud/predict` and `/health/model` reject requests if `FRAUD_INFERENCE_API_TOKEN` is unset (`503`) or invalid (`401`, constant-time `hmac.compare_digest`).
- **No Arbitrary Model Loading**: Artifacts are loaded only from explicitly configured paths inside `FRAUD_INFERENCE_ALLOWED_ROOT`, verified against SHA-256 checksums before `joblib.load()`.
- **Strict Feature Schema**: `extra="forbid"` rejects PII (`customer_email`, `customer_hash`), labels (`is_fraud_label`), or rule scores (`rule_risk_score`).
- **No Sensitive Logging**: Structured JSON logs record `order_reference`, model metadata, and latency only — never raw feature payloads or tokens.
- **No Stack Traces**: Unhandled errors return generic JSON messages.
