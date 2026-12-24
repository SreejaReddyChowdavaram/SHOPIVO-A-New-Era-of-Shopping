"""
SHOPIVO Sprint 42 — Graph Model Utilities, Reproducibility & Order Target Mapping.
"""

from __future__ import annotations

import random
from typing import Any, Dict, Tuple

import numpy as np
import torch


def set_graph_seed(seed: int = 42) -> None:
    """Set deterministic seeds for Python, NumPy, and PyTorch CPU execution."""
    random.seed(seed)
    np.random.seed(seed)
    torch.manual_seed(seed)
    if torch.cuda.is_available():
        torch.cuda.manual_seed_all(seed)


def get_input_dims(graph: Any) -> Dict[str, int]:
    """Extract per-node-type input feature dimensions from HeteroData."""
    return {ntype: int(graph[ntype].x.shape[1]) for ntype in graph.node_types}


def extract_order_split_mask(graph: Any, split_name: str) -> torch.Tensor:
    """Return boolean mask over graph['order'] nodes belonging to `split_name`."""
    splits = np.asarray(graph["order"].split, dtype=str)
    mask = splits == split_name
    return torch.from_numpy(mask)


def extract_order_features_for_tabular(
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
) -> Dict[str, Tuple[np.ndarray, np.ndarray]]:
    """
    Extract strictly point-in-time tabular features for `order` nodes from each
    temporal snapshot (`train`, `val`, `test`) without target or fraud-ring leakage.
    """
    result: Dict[str, Tuple[np.ndarray, np.ndarray]] = {}
    for split_name in ("train", "val", "test"):
        graph, _ = snapshots[split_name]
        mask = extract_order_split_mask(graph, split_name).numpy()
        X_ord = graph["order"].x.detach().cpu().numpy()[mask]
        y_ord = graph["order"].y.detach().cpu().numpy()[mask]
        result[split_name] = (X_ord, y_ord)
    return result
