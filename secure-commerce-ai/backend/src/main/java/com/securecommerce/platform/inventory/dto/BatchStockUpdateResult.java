package com.securecommerce.platform.inventory.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchStockUpdateResult {
    private int totalRequested;
    private int updatedCount;
    private List<BatchItemResult> results;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BatchItemResult {
        private Long productId;
        private String productName;
        private int previousStock;
        private int newStock;
        private boolean success;
        private String message;
    }
}
