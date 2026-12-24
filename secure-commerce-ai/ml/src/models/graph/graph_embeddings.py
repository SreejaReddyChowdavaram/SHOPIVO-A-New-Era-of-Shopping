"""
SHOPIVO Sprint 44 — Split-Aware Graph Embedding Extraction & Quality Analysis.

Extracts order-level embeddings from trained HGT / HeteroGraphSAGE models using
chronological point-in-time snapshots, with explicit order_id mapping, model hash,
dataset hash, and zero label/ring/scenario leakage.
"""

from __future__ import annotations

import hashlib
import json
import platform
from datetime import datetime, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

import numpy as np
import torch
import torch.nn as nn
from sklearn.decomposition import PCA
from sklearn.metrics import silhouette_score

from src.models.graph.graph_model_utils import extract_order_split_mask


def _model_state_hash(model: nn.Module) -> str:
    h = hashlib.sha256()
    for k in sorted(model.state_dict().keys()):
        v = model.state_dict()[k].detach().cpu().numpy().tobytes()
        h.update(k.encode("utf-8"))
        h.update(v)
    return h.hexdigest()


@torch.no_grad()
def extract_order_embeddings(
    model: nn.Module,
    snapshots: Dict[str, Tuple[Any, Dict[str, Dict[str, int]]]],
    model_name: str,
    dataset_hash: str,
    seed: int,
    model_config: Optional[Dict[str, Any]] = None,
    output_dir: Optional[str | Path] = None,
) -> Dict[str, Any]:
    """
    Extract order-level embeddings for `train`, `val`, and `test` from their respective
    chronological snapshots in deterministic sorted `order_id` order.
    """
    model.eval()
    model_hash = _model_state_hash(model)
    extracted: Dict[str, Dict[str, Any]] = {}

    for split_name in ("train", "val", "test"):
        graph, node_maps = snapshots[split_name]
        mask = extract_order_split_mask(graph, split_name)
        inv_order = {idx: oid for oid, idx in node_maps["order"].items()}
        all_emb = model.encode_order_embeddings(graph.x_dict, graph.edge_index_dict).detach().cpu().numpy()
        split_indices = torch.where(mask)[0].tolist()

        # Sort deterministically by order_id
        paired = sorted(((inv_order[idx], idx) for idx in split_indices), key=lambda x: x[0])
        order_ids = [oid for oid, _ in paired]
        sel_idx = [idx for _, idx in paired]
        emb_mat = all_emb[sel_idx] if sel_idx else np.zeros((0, all_emb.shape[1]), dtype=np.float32)

        extracted[split_name] = {
            "order_ids": order_ids,
            "embeddings": emb_mat,
            "embedding_dim": int(emb_mat.shape[1]),
            "count": len(order_ids),
        }

    manifest = {
        "model_name": model_name,
        "model_hash": model_hash,
        "model_config": model_config or {},
        "dataset_hash": dataset_hash,
        "seed": seed,
        "timestamp": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "environment": {
            "python_version": platform.python_version(),
            "torch_version": torch.__version__,
        },
        "splits": {
            s: {"count": extracted[s]["count"], "embedding_dim": extracted[s]["embedding_dim"]}
            for s in ("train", "val", "test")
        },
    }

    if output_dir is not None:
        out_p = Path(output_dir)
        out_p.mkdir(parents=True, exist_ok=True)
        for s in ("train", "val", "test"):
            np.savez_compressed(
                out_p / f"{model_name}_seed{seed}_{s}_embeddings.npz",
                order_ids=np.array(extracted[s]["order_ids"]),
                embeddings=extracted[s]["embeddings"],
            )
        (out_p / f"{model_name}_seed{seed}_embedding_manifest.json").write_text(
            json.dumps(manifest, indent=2), encoding="utf-8"
        )

    return {"manifest": manifest, "splits": extracted}


def analyze_embedding_quality(
    emb_matrix: np.ndarray,
    y_labels: np.ndarray,
    split_name: str = "val",
    plot_path: Optional[str | Path] = None,
) -> Dict[str, Any]:
    """
    Analyze learned order embeddings for collapse, norm distribution, intra/inter-class
    cosine similarity, silhouette separation, and 2D PCA variance.
    Note: Intended for validation/training diagnostics; never tune on test labels.
    """
    X = np.asarray(emb_matrix, dtype=np.float64)
    y = np.asarray(y_labels, dtype=int)
    if len(X) < 4:
        return {"split": split_name, "status": "INSUFFICIENT_SAMPLES", "count": len(X)}

    norms = np.linalg.norm(X, axis=1)
    dim_std = np.std(X, axis=0)
    dead_dims = int((dim_std < 1e-6).sum())

    # Normalized cosine similarity sample (up to 400 nodes for bounded O(N^2) cost)
    rng = np.random.default_rng(42)
    idx = np.arange(len(X))
    if len(idx) > 400:
        idx = rng.choice(idx, size=400, replace=False)
    Xs = X[idx]
    ys = y[idx]
    row_norms = np.maximum(np.linalg.norm(Xs, axis=1, keepdims=True), 1e-8)
    Xn = Xs / row_norms
    sim = Xn @ Xn.T
    iu = np.triu_indices(len(Xs), k=1)
    same_mask = ys[iu[0]] == ys[iu[1]]
    diff_mask = ~same_mask
    intra_cos = float(sim[iu][same_mask].mean()) if same_mask.any() else None
    inter_cos = float(sim[iu][diff_mask].mean()) if diff_mask.any() else None

    sil = None
    if len(np.unique(ys)) >= 2 and len(Xs) >= 10:
        sil = round(float(silhouette_score(Xs, ys, metric="cosine")), 4)

    n_comp = min(2, X.shape[0], X.shape[1])
    pca = PCA(n_components=n_comp, random_state=42)
    coords = pca.fit_transform(X)
    explained_var = [round(float(v), 4) for v in pca.explained_variance_ratio_]

    if plot_path is not None and n_comp == 2:
        import matplotlib
        matplotlib.use("Agg")
        import matplotlib.pyplot as plt

        fig, ax = plt.subplots(figsize=(6, 5))
        normal_m = y == 0
        fraud_m = y == 1
        ax.scatter(coords[normal_m, 0], coords[normal_m, 1], s=10, alpha=0.5, label="Normal (0)")
        ax.scatter(coords[fraud_m, 0], coords[fraud_m, 1], s=16, alpha=0.8, label="Fraud (1)")
        ax.set_title(f"Order Embedding PCA ({split_name})")
        ax.set_xlabel(f"PC1 ({explained_var[0]*100:.1f}%)")
        ax.set_ylabel(f"PC2 ({explained_var[1]*100:.1f}%)")
        ax.legend(loc="best", fontsize=8)
        out_p = Path(plot_path)
        out_p.parent.mkdir(parents=True, exist_ok=True)
        fig.tight_layout()
        fig.savefig(out_p, dpi=120)
        plt.close(fig)

    return {
        "split": split_name,
        "count": int(len(X)),
        "embedding_dim": int(X.shape[1]),
        "mean_l2_norm": round(float(norms.mean()), 4),
        "std_l2_norm": round(float(norms.std()), 4),
        "mean_dim_std": round(float(dim_std.mean()), 4),
        "dead_dims": dead_dims,
        "collapsed": bool(dead_dims == X.shape[1] or float(dim_std.mean()) < 1e-5),
        "intra_class_cosine_sim": round(intra_cos, 4) if intra_cos is not None else None,
        "inter_class_cosine_sim": round(inter_cos, 4) if inter_cos is not None else None,
        "silhouette_cosine": sil,
        "pca_explained_variance_ratio": explained_var,
    }
