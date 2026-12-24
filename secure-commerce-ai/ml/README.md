# SHOPIVO — Offline Fraud Detection ML Pipeline (Sprint 3A)

Offline machine learning pipeline that trains, evaluates, compares, and registers fraud detection models using SHOPIVO's verified historical fraud dataset.

> **IMPORTANT**: This pipeline is strictly **OFFLINE**. Trained models are registered as `INACTIVE` in `FraudModelMetadata` and are **never** auto-activated in customer transactions.

## Directory Structure

```
ml/
├── config.yaml                  # Pipeline configuration & hyperparameters
├── requirements.txt             # Python dependencies
├── train.py                     # End-to-end training orchestrator
├── evaluate.py                  # Standalone evaluation & comparison script
├── data/                        # Exported datasets (gitignored)
├── models/                      # Saved joblib artifacts & metadata (gitignored)
├── reports/                     # Evaluation JSON/CSV & figures
│   └── figures/                 # EDA, ROC, PR, Confusion Matrix, SHAP plots
├── src/
│   ├── data/                    # dataset_loader.py, dataset_validator.py
│   ├── preprocessing/           # eda.py, data_splitter.py
│   ├── features/                # feature_engineering.py
│   ├── training/                # trainer.py (LR, RF, XGBoost, LightGBM)
│   ├── evaluation/              # evaluator.py, explainability.py
│   ├── registry/                # artifact_manager.py, spring_registry.py
│   └── utils/                   # config_loader.py, logging_utils.py
└── tests/                       # pytest unit & integration tests
```

## Setup

```bash
cd ml
pip install -r requirements.txt
```

## Usage

### 1. Train from a local CSV export
```bash
python train.py --csv data/shopivo_fraud_dataset.csv
```

### 2. Download from SHOPIVO Admin API, train, and register candidates
```bash
export SHOPIVO_ADMIN_JWT="<admin-jwt-token>"
python train.py --from-api --register
```

### 3. Evaluate saved models
```bash
python evaluate.py --csv data/shopivo_fraud_dataset.csv
```

### 4. Run tests
```bash
pytest tests/ -v
```

## Data Leakage & PII Safeguards

- `customer_hash` (pseudonymous PII) is **excluded** from model features.
- `rule_risk_score` and `rule_risk_level` are **excluded** to prevent target/system leakage.
- `adjudication_outcome`, `is_fraud_label`, `is_false_positive_alert`, `order_id`, and `evaluated_at` are **excluded** from features.
- `StandardScaler` and `SMOTE` are fitted **only** on the training partition after splitting.
- `UNVERIFIED` and `INSUFFICIENT_EVIDENCE` records (`is_fraud_label == -1`) are excluded from supervised training.
