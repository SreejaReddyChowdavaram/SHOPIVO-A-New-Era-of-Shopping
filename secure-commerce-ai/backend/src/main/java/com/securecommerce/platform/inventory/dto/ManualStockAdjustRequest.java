package com.securecommerce.platform.inventory.dto;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ManualStockAdjustRequest {

    @NotNull(message = "New stock quantity is required")
    @Min(value = 0, message = "Stock quantity cannot be negative")
    private Integer newQuantity;

    private String reason;
}
