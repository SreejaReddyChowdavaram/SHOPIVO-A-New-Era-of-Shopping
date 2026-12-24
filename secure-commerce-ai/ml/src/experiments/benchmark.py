"""
SHOPIVO Sprint 7 — Offline Operational Inference Benchmark.
Measures single-record latency (avg, p50, p95, p99), throughput,
batch inference performance, artifact size, and peak Python memory delta.
"""

import time
import tracemalloc
from pathlib import Path
from typing import Any, Dict, List

import numpy as np


def benchmark_model_inference(
    model: Any,
    X_sample: np.ndarray,
    artifact_path: Path,
    single_iterations: int = 50,
    batch_size: int = 50,
) -> Dict[str, Any]:
    if len(X_sample) == 0:
        return {"status": "UNAVAILABLE", "reason": "Empty sample for benchmarking."}

    n_iter = max(1, min(single_iterations, 200))
    single_latencies: List[float] = []

    tracemalloc.start()
    for i in range(n_iter):
        row = X_sample[i % len(X_sample) : (i % len(X_sample)) + 1]
        t0 = time.perf_counter()
        _ = model.predict_proba(row)
        single_latencies.append((time.perf_counter() - t0) * 1000.0)

    # Batch workload
    reps = max(1, batch_size // len(X_sample) + 1)
    X_batch = np.vstack([X_sample] * reps)[:batch_size]
    tb0 = time.perf_counter()
    _ = model.predict_proba(X_batch)
    batch_ms = (time.perf_counter() - tb0) * 1000.0
    _, peak_bytes = tracemalloc.get_traced_memory()
    tracemalloc.stop()

    arr = np.array(single_latencies)
    avg_ms = float(np.mean(arr))
    throughput = (1000.0 / avg_ms) if avg_ms > 0 else 0.0
    artifact_bytes = artifact_path.stat().st_size if artifact_path.exists() else 0

    return {
        "status": "COMPLETED",
        "single_iterations": n_iter,
        "avg_latency_ms": round(avg_ms, 4),
        "p50_latency_ms": round(float(np.percentile(arr, 50)), 4),
        "p95_latency_ms": round(float(np.percentile(arr, 95)), 4),
        "p99_latency_ms": round(float(np.percentile(arr, 99)), 4),
        "throughput_req_per_sec": round(throughput, 2),
        "batch_size": len(X_batch),
        "batch_latency_ms": round(batch_ms, 4),
        "artifact_size_bytes": int(artifact_bytes),
        "peak_traced_memory_kb": round(peak_bytes / 1024.0, 2),
    }
