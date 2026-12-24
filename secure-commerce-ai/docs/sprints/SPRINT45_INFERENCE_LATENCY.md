# SHOPIVO Sprint 45 — Inference Latency Benchmark (`sprint45_large_30k`)

**Module:** `ml/src/training/sprint45_benchmarks.py` (`run_inference_latency_benchmark`)  
**Scope:** Offline bounded 2-hop subgraph sampling (`fanout=[15, 10]`) + HGT embedding + LightGBM fusion (`10` repeats per batch size). Not a production SLA claim.

## 1. Setup & Full-Graph Device Comparison
- **CSV Load:** `297.07 ms` | **Graph Build (`30,000` orders):** `1,074.36 ms`
- **Full-Graph Forward (`30,000` orders):**
  - CPU: `HGT = 369.26 ms`, `LayerNorm GraphSAGE = 146.94 ms`
  - CUDA GPU: `HGT = 222.81 ms` (`1.66x`), `LayerNorm GraphSAGE = 27.52 ms` (`5.34x`)

## 2. Batch Latency & Throughput (`batch_sizes = [1, 8, 32, 64, 128]`)

| Batch Size | Subgraph Sample (Median) | HGT Emb (Median) | LGB Fusion (Median) | E2E Median | E2E P95 | E2E P99 | Throughput (orders/sec) |
| :---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: |
| `1` | `38.01 ms` | `18.14 ms` | `1.79 ms` | `59.06 ms` | `64.34 ms` | `65.42 ms` | `16.9` |
| `8` | `44.41 ms` | `26.05 ms` | `1.42 ms` | `71.83 ms` | `84.94 ms` | `85.60 ms` | `111.4` |
| `32` | `49.70 ms` | `43.70 ms` | `1.80 ms` | `95.29 ms` | `104.44 ms` | `104.64 ms` | `335.8` |
| `64` | `48.90 ms` | `54.12 ms` | `1.36 ms` | `102.70 ms` | `114.03 ms` | `116.53 ms` | `623.2` |
| `128` | `52.15 ms` | `65.90 ms` | `1.39 ms` | `121.22 ms` | `126.52 ms` | `127.85 ms` | `1,055.9` |
