# SHOPIVO Sprint 43 — Validation-Only Model Tuning

**Module:** `ml/src/training/sprint43_experiments.py` (`run_bounded_tuning`)  
**Selection Criterion:** `val_pr_auc` (strictly validation set; zero test leakage)

## 1. HGT Bounded Tuning Trials (`seed=42`, 20 epochs, patience 6)

| Trial | `hidden_channels` | `num_heads` | `num_layers` | `dropout` | `lr` | `weight_decay` | `val_pr_auc` | `val_roc_auc` | `val_f1` | Train ms |
| :---: | :---: | :---: | :---: | :---: | :---: | :---: | ---: | ---: | ---: | ---: |
| 1 | 32 | 2 | 2 | 0.20 | 0.010 | 1e-4 | `0.5234` | `0.7614` | `0.5198` | `10,634.42` |
| **2 (Best)** | **48** | **2** | **2** | **0.25** | **0.008** | **1e-4** | **`0.7802`** | **`0.9322`** | `0.5147` | `24,055.15` |
| 3 | 32 | 4 | 2 | 0.20 | 0.008 | 5e-4 | `0.6290` | `0.8263` | `0.3640` | `17,093.12` |
| 4 | 64 | 2 | 3 | 0.30 | 0.005 | 5e-4 | `0.6012` | `0.8709` | `0.2898` | `33,596.84` |

## 2. HeteroGraphSAGE Bounded Tuning Trials (`seed=42`, 20 epochs, patience 6)

| Trial | `hidden_channels` | `num_layers` | `dropout` | `lr` | `weight_decay` | `val_pr_auc` | `val_roc_auc` | `val_f1` | Train ms |
| :---: | :---: | :---: | :---: | :---: | :---: | ---: | ---: | ---: | ---: |
| 1 | 32 | 2 | 0.20 | 0.010 | 1e-4 | `0.1200` | `0.5000` | `0.2143` | `3,903.01` |
| **2 (Best)** | **48** | **2** | **0.25** | **0.008** | **1e-4** | **`0.3107`** | **`0.6083`** | **`0.3217`** | `9,590.27` |
| 3 | 64 | 2 | 0.30 | 0.008 | 5e-4 | `0.2113` | `0.4640` | `0.2360` | `14,278.84` |
| 4 | 48 | 3 | 0.30 | 0.005 | 5e-4 | `0.1200` | `0.5000` | `0.2143` | `5,628.33` |
