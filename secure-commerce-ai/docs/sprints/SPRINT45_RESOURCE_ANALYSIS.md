# SHOPIVO Sprint 45 — Resource & Optimization Analysis

**Environment:** Python `3.11.9`, PyTorch `2.5.1+cu121`, PyG `2.8.1`, Windows 11 (`16` CPUs, CUDA GPU available)

## 1. Dependency & Acceleration Findings
- `cuda: True`, `psutil: True`, `pyg_lib: False`, `torch_sparse: False`.
- PyG `NeighborLoader` cannot be used without `pyg-lib`/`torch-sparse`; pure-PyTorch `sample_hetero_subgraph` (`38–52 ms` per batch) was used without modifying global Python packages.
- CUDA GPU accelerated full-graph forward passes by `5.34x` for `LayerNorm GraphSAGE` (`146.94 ms -> 27.52 ms`) and `1.66x` for `HGT` (`369.26 ms -> 222.81 ms`).

## 2. Memory Profiling (`sprint45_large_30k`, `30,000` orders)
- **Process RSS at benchmark completion:** `1,317.05 MB`
- **HGT Peak Traced Memory:** `1.72 MB` (`tracemalloc` Python allocations)
- **LayerNorm GraphSAGE Peak Traced Memory:** `1.68 MB` (`tracemalloc` Python allocations)
