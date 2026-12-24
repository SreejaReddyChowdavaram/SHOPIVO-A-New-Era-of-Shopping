# SHOPIVO — Sprint 42: HeteroGraphSAGE Baseline (`HeteroGraphSAGEClassifier`)

**File:** `ml/src/models/graph/hetero_graphsage_model.py`

## Implementation & FX Note

- Initial `to_hetero(base_encoder, metadata)` hit a `torch.fx` `type_repr` `AssertionError` under `torch 2.5.1` + `torch_geometric 2.8.1`.
- Resolved cleanly using PyG's native `torch_geometric.nn.HeteroConv({etype: SAGEConv((-1, -1), hidden_channels) for etype in edge_types}, aggr="mean")` across `num_layers=2` with residual connections, `ReLU`, `Dropout(0.2)`, and `nn.Linear(hidden_channels, 1)` order classification head.
- Filters active non-empty edge types per forward pass and performs true heterogeneous neighbor aggregation across all 16 forward/reverse relations.
