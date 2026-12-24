package com.securecommerce.platform.inventory.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BatchStockUpdateRequest {

    @NotEmpty(message = "Batch update items must not be empty")
    @Valid
    private List<BatchStockItem> items;

    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class BatchStockItem {
        @NotNull(message = "Product ID is required")
        private Long productId;

        @NotNull(message = "New stock quantity is required")
        @Min(value = 0, message = "Stock quantity cannot be negative")
        private Integer newQuantity;

        private String reason;
    }
}
