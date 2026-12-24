# SHOPIVO Sprint 44 — Graph Model Probability Calibration

**Module:** `ml/src/evaluation/graph_calibration.py`  
**Plots:** `ml/reports/graph_experiments/sprint44/plots/hgt_calibration_curve.png`, `graphsage_calibration_curve.png`  
**Protocol:** Calibrators fitted strictly on `val` (`1,000` orders), evaluated once on `test` (`1,000` orders).

## 1. HGT Calibration (`seed=42`)

| Method | Brier Score | Log Loss | ECE | ROC-AUC | PR-AUC | F1 (@val_th) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `raw` | `0.1970` | `0.5707` | `0.3019` | `0.7789` | `0.5459` | `0.3622` |
| `temperature_scaling` | `0.1962` | `0.5507` | `0.2759` | `0.7789` | `0.5459` | `0.3475` |
| **`platt_scaling`** | `0.0956` | `0.3332` | `0.0341` | `0.7789` | `0.5459` | `0.0000` *(at raw th)* |
| **`isotonic_regression`** | **`0.0721`** | **`0.2773`** | **`0.0332`** | `0.8045` | `0.5185` | **`0.5683`** |

## 2. HeteroGraphSAGE Calibration (`seed=42`)

| Method | Brier Score | Log Loss | ECE | ROC-AUC | PR-AUC | F1 (@val_th) |
| :--- | ---: | ---: | ---: | ---: | ---: | ---: |
| `raw` | `0.0952` | `1.3890` | `0.0962` | `0.7445` | `0.4250` | `0.5243` |
| `temperature_scaling` | `0.0866` | `0.6166` | `0.0824` | `0.8261` | `0.5602` | `0.4746` |
| **`platt_scaling`** | **`0.0763`** | **`0.2838`** | `0.0338` | `0.8317` | `0.5639` | `0.1818` |
| `isotonic_regression` | `0.0789` | `0.2866` | **`0.0264`** | `0.7640` | `0.4485` | `0.0000` |

## 3. Limitations
- Note: Evaluating calibrated probabilities at the *raw* validation threshold (`0.7`/`0.8`) lowers F1 under Platt scaling because Platt shifts probability scale down toward the `12%` prior; thresholds must be re-selected after calibration (as done in `run_calibrated_blend`).
- Calibrators assume stationary `12%` fraud prevalence and are fitted on `1,000` synthetic validation orders.
