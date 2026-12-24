"""
SHOPIVO Sprint 42/45 — Heterogeneous GraphSAGE Fraud Detection Model.

Uses `torch_geometric.nn.HeteroConv` with `SAGEConv((-1, -1), hidden_channels)`
across all typed edges in `metadata`. Sprint 45 adds permanent per-node-type
`LayerNorm` (`use_layer_norm=True` by default) to prevent norm explosion and
configurable `feature_dropout` for inductive cold-start regularization.
"""

from typing import Dict, List, Tuple

import torch
import torch.nn as nn
import torch.nn.functional as F
from torch_geometric.nn import HeteroConv, SAGEConv


class HeteroGraphSAGEClassifier(nn.Module):
    """Heterogeneous GraphSAGE model built with PyG `HeteroConv` + `SAGEConv`."""

    def __init__(
        self,
        metadata: Tuple[List[str], List[Tuple[str, str, str]]],
        in_channels_dict: Dict[str, int],
        hidden_channels: int = 32,
        num_layers: int = 2,
        dropout: float = 0.2,
        use_layer_norm: bool = True,
        norm_position: str = "post_residual",
        feature_dropout: float = 0.0,
    ) -> None:
        super().__init__()
        if norm_position not in {"post_residual", "post_agg"}:
            raise ValueError(f"Unsupported norm_position={norm_position!r}; expected 'post_residual' or 'post_agg'.")

        self.node_types = metadata[0]
        self.edge_types = metadata[1]
        self.hidden_channels = hidden_channels
        self.use_layer_norm = use_layer_norm
        self.norm_position = norm_position
        self.feature_dropout = float(feature_dropout)

        self.input_proj = nn.ModuleDict({
            ntype: nn.Linear(in_channels_dict[ntype], hidden_channels)
            for ntype in self.node_types
        })

        self.convs = nn.ModuleList([
            HeteroConv(
                {
                    etype: SAGEConv((-1, -1), hidden_channels)
                    for etype in self.edge_types
                },
                aggr="mean",
            )
            for _ in range(num_layers)
        ])

        self.norms = (
            nn.ModuleList([
                nn.ModuleDict({ntype: nn.LayerNorm(hidden_channels) for ntype in self.node_types})
                for _ in range(num_layers)
            ])
            if use_layer_norm
            else None
        )

        self.act = nn.ReLU()
        self.dropout = nn.Dropout(dropout)
        self.classifier = nn.Linear(hidden_channels, 1)

    def encode_order_embeddings(
        self,
        x_dict: Dict[str, torch.Tensor],
        edge_index_dict: Dict[Tuple[str, str, str], torch.Tensor],
    ) -> torch.Tensor:
        h_dict: Dict[str, torch.Tensor] = {}
        for ntype, x in x_dict.items():
            if ntype not in self.input_proj:
                continue
            x_in = F.dropout(x, p=self.feature_dropout, training=self.training) if self.feature_dropout > 0.0 else x
            h_dict[ntype] = self.act(self.input_proj[ntype](x_in))

        active_edges = {
            etype: eidx
            for etype, eidx in edge_index_dict.items()
            if eidx.shape[1] > 0
        }

        for layer_idx, conv in enumerate(self.convs):
            out_dict = conv(h_dict, active_edges) if active_edges else {}
            norm_dict = self.norms[layer_idx] if self.norms is not None else None
            next_h: Dict[str, torch.Tensor] = {}
            for ntype, h_prev in h_dict.items():
                h_msg = out_dict.get(ntype)
                if h_msg is None:
                    next_h[ntype] = h_prev
                    continue
                if norm_dict is not None and self.norm_position == "post_agg":
                    h_msg = norm_dict[ntype](h_msg)
                    h_comb = h_msg + h_prev
                elif norm_dict is not None and self.norm_position == "post_residual":
                    h_comb = norm_dict[ntype](h_msg + h_prev)
                else:
                    h_comb = h_msg + h_prev
                next_h[ntype] = self.dropout(self.act(h_comb))
            h_dict = next_h

        return h_dict["order"]

    def forward(
        self,
        x_dict: Dict[str, torch.Tensor],
        edge_index_dict: Dict[Tuple[str, str, str], torch.Tensor],
    ) -> torch.Tensor:
        order_emb = self.encode_order_embeddings(x_dict, edge_index_dict)
        return self.classifier(order_emb).squeeze(-1)

    @torch.no_grad()
    def predict_proba(
        self,
        x_dict: Dict[str, torch.Tensor],
        edge_index_dict: Dict[Tuple[str, str, str], torch.Tensor],
    ) -> torch.Tensor:
        self.eval()
        logits = self.forward(x_dict, edge_index_dict)
        return torch.sigmoid(logits)
