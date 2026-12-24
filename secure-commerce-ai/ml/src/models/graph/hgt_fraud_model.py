"""
SHOPIVO Sprint 42 — Heterogeneous Graph Transformer (HGT) Fraud Detection Model.

Uses `torch_geometric.nn.HGTConv` over typed marketplace HeteroData to learn
order-node embeddings and predict order fraud logits.
"""

from __future__ import annotations

from typing import Dict, List, Tuple

import torch
import torch.nn as nn
from torch_geometric.nn import HGTConv


class HGTFraudClassifier(nn.Module):
    """Configurable Heterogeneous Graph Transformer for order-level fraud classification."""

    def __init__(
        self,
        metadata: Tuple[List[str], List[Tuple[str, str, str]]],
        in_channels_dict: Dict[str, int],
        hidden_channels: int = 32,
        num_heads: int = 2,
        num_layers: int = 2,
        dropout: float = 0.2,
    ) -> None:
        super().__init__()
        if hidden_channels % num_heads != 0:
            raise ValueError("hidden_channels must be divisible by num_heads.")

        self.node_types = metadata[0]
        self.hidden_channels = hidden_channels
        self.dropout_rate = dropout

        self.input_proj = nn.ModuleDict({
            ntype: nn.Linear(in_channels_dict[ntype], hidden_channels)
            for ntype in self.node_types
        })

        self.convs = nn.ModuleList([
            HGTConv(
                in_channels=hidden_channels,
                out_channels=hidden_channels,
                metadata=metadata,
                heads=num_heads,
            )
            for _ in range(num_layers)
        ])

        self.norms = nn.ModuleList([
            nn.ModuleDict({ntype: nn.LayerNorm(hidden_channels) for ntype in self.node_types})
            for _ in range(num_layers)
        ])

        self.act = nn.ReLU()
        self.dropout = nn.Dropout(dropout)
        self.classifier = nn.Linear(hidden_channels, 1)

    def encode_order_embeddings(
        self,
        x_dict: Dict[str, torch.Tensor],
        edge_index_dict: Dict[Tuple[str, str, str], torch.Tensor],
    ) -> torch.Tensor:
        h_dict = {
            ntype: self.act(self.input_proj[ntype](x))
            for ntype, x in x_dict.items()
            if ntype in self.input_proj
        }

        for conv, norm_dict in zip(self.convs, self.norms):
            out_dict = conv(h_dict, edge_index_dict)
            next_h: Dict[str, torch.Tensor] = {}
            for ntype, h_prev in h_dict.items():
                h_msg = out_dict.get(ntype)
                if h_msg is None:
                    h_msg = h_prev
                else:
                    h_msg = h_msg + h_prev
                h_msg = norm_dict[ntype](h_msg)
                h_msg = self.dropout(self.act(h_msg))
                next_h[ntype] = h_msg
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
