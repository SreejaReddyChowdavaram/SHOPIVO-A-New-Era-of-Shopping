# SHOPIVO — Sprint 42: HGT Model Architecture (`HGTFraudClassifier`)

**File:** `ml/src/models/graph/hgt_fraud_model.py`

## Architecture Details

1. **Typed Input Projections:** `nn.ModuleDict` linear layers projecting each of the 8 node types (`user`, `seller`, `product`, `order`, `payment_method`, `device`, `ip_prefix`, `address_hash`) to `hidden_channels` (`32`), followed by `ReLU`.
2. **Heterogeneous Message Passing:** `num_layers` (`2`) of `torch_geometric.nn.HGTConv(in_channels=32, out_channels=32, metadata=metadata, heads=2)` over all 16 typed edge relations (8 forward + 8 reverse).
3. **Residual + Normalization:** Residual connection + per-node-type `nn.LayerNorm` + `ReLU` + `Dropout(0.2)`.
4. **Order Classification Head:** `nn.Linear(32, 1)` on `h_dict["order"]` outputting raw order fraud logits (`predict_proba` applies `torch.sigmoid`).
